package org.dromara.common.oss.migration;

import lombok.extern.slf4j.Slf4j;
import org.dromara.common.oss.enums.AccessPolicyType;
import org.dromara.common.oss.exception.OssException;
import org.dromara.common.oss.exception.OssObjectNotFoundException;
import org.dromara.common.oss.port.HealthStatus;
import org.dromara.common.oss.port.ListableObjectStoragePort;
import org.dromara.common.oss.port.ObjectRef;
import org.dromara.common.oss.port.ObjectStoragePort;
import org.dromara.common.oss.port.ObjectStream;
import org.dromara.common.oss.port.PresignedUrl;
import org.dromara.common.oss.port.PutObjectCommand;
import org.dromara.common.oss.port.StorageCapabilities;
import org.dromara.common.oss.port.StorageCapability;
import org.dromara.common.oss.port.StoredObject;
import org.dromara.common.oss.port.UnsupportedCapabilityException;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * Per-bucket temporary migration decorator implementing {@link ObjectStoragePort} over two named profiles
 * ({@code oldPort} and {@code newPort}) while keeping domain and service callers oblivious to migration
 * (v_sketch §12.2, Exceptions E16–E22, §10 CoE metrics &amp; thresholds / SMD-52).
 */
@Slf4j
public class MigratingObjectStorage implements ObjectStoragePort {

    public static final String HEADER_OPERATION_ID = "x-smartdock-operation-id";
    public static final String HEADER_GENERATION = "x-smartdock-generation";
    public static final String SIDE_OLD = "old";
    public static final String SIDE_NEW = "new";

    private final ObjectStoragePort oldPort;
    private final ObjectStoragePort newPort;
    private final StorageMigrationJournal journal;
    private final StorageMigrationTelemetry telemetry;
    private final RcloneBackfillBridge rcloneBridge;
    private final Clock clock;

    private volatile BucketMigrationConfig config;
    private volatile boolean writePaused = false;

    public MigratingObjectStorage(
        BucketMigrationConfig config,
        ObjectStoragePort oldPort,
        ObjectStoragePort newPort,
        StorageMigrationJournal journal,
        StorageMigrationTelemetry telemetry
    ) {
        this(config, oldPort, newPort, journal, telemetry, RcloneBackfillBridge.defaultBridge(), Clock.systemUTC());
    }

    public MigratingObjectStorage(
        BucketMigrationConfig config,
        ObjectStoragePort oldPort,
        ObjectStoragePort newPort,
        StorageMigrationJournal journal,
        StorageMigrationTelemetry telemetry,
        RcloneBackfillBridge rcloneBridge,
        Clock clock
    ) {
        this.config = Objects.requireNonNull(config, "config must not be null");
        this.oldPort = Objects.requireNonNull(oldPort, "oldPort must not be null");
        this.newPort = Objects.requireNonNull(newPort, "newPort must not be null");
        this.journal = Objects.requireNonNull(journal, "journal must not be null");
        this.telemetry = Objects.requireNonNull(telemetry, "telemetry must not be null");
        this.rcloneBridge = Objects.requireNonNull(rcloneBridge, "rcloneBridge must not be null");
        this.clock = Objects.requireNonNull(clock, "clock must not be null");

        initializeOrResumeRuntime();
        registerTelemetryGauges();
    }

    private void initializeOrResumeRuntime() {
        Instant now = clock.instant();
        Optional<StorageMigrationJournal.BucketRuntimeRecord> existing =
            journal.findBucketRuntime(config.tenantId(), config.logicalBucket());
        if (existing.isEmpty()) {
            // Transition PREPARING -> DUAL_WRITE before backfill begins (v_sketch §12.2.1)
            StorageMigrationJournal.BucketRuntimeRecord preparing = new StorageMigrationJournal.BucketRuntimeRecord(
                config.tenantId(),
                config.logicalBucket(),
                config.oldProfileName(),
                config.newProfileName(),
                MigrationState.PREPARING,
                config.direction(),
                1L,
                null,
                null,
                null,
                now
            );
            journal.saveBucketRuntime(preparing);
            MigrationState activeState = config.direction() == MigrationDirection.ROLLBACK
                ? MigrationState.ROLLED_BACK
                : MigrationState.DUAL_WRITE;
            journal.saveBucketRuntime(new StorageMigrationJournal.BucketRuntimeRecord(
                config.tenantId(),
                config.logicalBucket(),
                config.oldProfileName(),
                config.newProfileName(),
                activeState,
                config.direction(),
                1L,
                null,
                null,
                null,
                now
            ));
        } else {
            StorageMigrationJournal.BucketRuntimeRecord cur = existing.get();
            if (cur.state() == MigrationState.COMPLETED && config.direction() == MigrationDirection.ROLLBACK) {
                throw new OssException(
                    "E22: Migration for bucket '" + config.logicalBucket()
                        + "' is already COMPLETED and its decorator was retired after the observation window; "
                        + "start a new verified reverse migration instead of single-setting rollback"
                );
            }
            if (cur.direction() != config.direction()) {
                applyDirectionSetting(config.direction());
            }
        }
    }

    private void registerTelemetryGauges() {
        telemetry.registerBucketGauges(
            config.logicalBucket(),
            () -> journal.listPendingRepairs(config.tenantId(), config.logicalBucket()).size(),
            this::oldestPendingRepairAgeSeconds,
            () -> journal.listGenerations(config.tenantId(), config.logicalBucket()).stream()
                .filter(StorageMigrationJournal.ObjectGenerationRecord::tombstone)
                .count()
        );
    }

    private double oldestPendingRepairAgeSeconds() {
        List<StorageMigrationJournal.RepairRecord> pending =
            journal.listPendingRepairs(config.tenantId(), config.logicalBucket());
        if (pending.isEmpty()) {
            return 0.0;
        }
        Instant now = clock.instant();
        return pending.stream()
            .mapToLong(r -> Math.max(0L, Duration.between(r.createdAt(), now).getSeconds()))
            .max()
            .orElse(0L);
    }

    public BucketMigrationConfig config() {
        return config;
    }

    public MigrationState currentState() {
        return journal.findBucketRuntime(config.tenantId(), config.logicalBucket())
            .map(StorageMigrationJournal.BucketRuntimeRecord::state)
            .orElse(MigrationState.DUAL_WRITE);
    }

    public long currentEpoch() {
        return journal.findBucketRuntime(config.tenantId(), config.logicalBucket())
            .map(StorageMigrationJournal.BucketRuntimeRecord::epoch)
            .orElse(1L);
    }

    public ObjectStoragePort oldPort() {
        return oldPort;
    }

    public ObjectStoragePort newPort() {
        return newPort;
    }

    public void setWritePaused(boolean paused) {
        this.writePaused = paused;
    }

    public boolean isWritePaused() {
        return writePaused;
    }

    /**
     * Single-setting runtime direction switch ({@code forward | rollback}) without service restart (v_sketch §12.2.8).
     */
    public synchronized StorageMigrationJournal.BucketRuntimeRecord updateConfig(BucketMigrationConfig nextConfig) {
        Objects.requireNonNull(nextConfig, "nextConfig must not be null");
        if (!nextConfig.oldProfileName().equals(config.oldProfileName())
            || !nextConfig.newProfileName().equals(config.newProfileName())) {
            throw new OssException(
                "E20: Cannot open a second or conflicting migration decorator on logical bucket '"
                    + config.logicalBucket() + "' while migration " + config.oldProfileName()
                    + " -> " + config.newProfileName() + " is still active"
            );
        }
        this.config = nextConfig;
        return applyDirectionSetting(nextConfig.direction());
    }

    public synchronized StorageMigrationJournal.BucketRuntimeRecord setDirection(MigrationDirection nextDirection) {
        this.config = this.config.withDirection(nextDirection);
        return applyDirectionSetting(nextDirection);
    }

    private StorageMigrationJournal.BucketRuntimeRecord applyDirectionSetting(MigrationDirection nextDirection) {
        StorageMigrationJournal.BucketRuntimeRecord cur = requireRuntime();
        if (cur.state() == MigrationState.COMPLETED) {
            if (nextDirection == MigrationDirection.ROLLBACK) {
                throw new OssException(
                    "E22: Migration for bucket '" + config.logicalBucket()
                        + "' is COMPLETED and decorator was removed after the observation window; "
                        + "single-setting rollback is unavailable — run a new verified reverse migration"
                );
            }
            return cur;
        }

        Instant now = clock.instant();
        if (nextDirection == MigrationDirection.ROLLBACK) {
            // Drain any pending repairs destined for the old profile before switching primary back (v_sketch §12.2.8)
            drainPendingRepairsForSide(SIDE_OLD, true);
            StorageMigrationJournal.BucketRuntimeRecord rolledBack = new StorageMigrationJournal.BucketRuntimeRecord(
                cur.tenantId(),
                cur.logicalBucket(),
                cur.oldProfileName(),
                cur.newProfileName(),
                MigrationState.ROLLED_BACK,
                MigrationDirection.ROLLBACK,
                cur.epoch() + 1L,
                cur.backfillCheckpointKey(),
                cur.cutoverAt(),
                cur.observationEndsAt(),
                now
            );
            return journal.saveBucketRuntime(rolledBack);
        }

        MigrationState resumedState = cur.cutoverAt() != null ? MigrationState.CUTOVER : MigrationState.DUAL_WRITE;
        StorageMigrationJournal.BucketRuntimeRecord forward = new StorageMigrationJournal.BucketRuntimeRecord(
            cur.tenantId(),
            cur.logicalBucket(),
            cur.oldProfileName(),
            cur.newProfileName(),
            resumedState,
            MigrationDirection.FORWARD,
            cur.epoch() + 1L,
            cur.backfillCheckpointKey(),
            cur.cutoverAt(),
            cur.observationEndsAt(),
            now
        );
        return journal.saveBucketRuntime(forward);
    }

    @Override
    public StoredObject put(PutObjectCommand cmd) {
        Objects.requireNonNull(cmd, "PutObjectCommand must not be null");
        assertWritesOpen();
        Instant started = clock.instant();
        String key = normalizeKey(cmd.ref().key());
        Map<String, String> cleanMeta = stripInternalMetadata(cmd.metadata());
        String opId = extractOperationId(cmd.metadata());
        Long explicitGen = extractExplicitGeneration(cmd.metadata());

        try (RepeatableContentSpool spool = cmd.isFileUpload()
            ? RepeatableContentSpool.fromFile(cmd.sourceFile())
            : RepeatableContentSpool.fromStream(cmd.content())) {

            return journal.withKeyLock(config.tenantId(), config.logicalBucket(), key, () -> {
                Instant now = clock.instant();

                // 1. Operation-ID idempotency check (v_sketch §12.2.5)
                if (opId != null) {
                    Optional<StorageMigrationJournal.OperationRecord> prevOpt =
                        journal.findOperation(config.tenantId(), config.logicalBucket(), opId);
                    if (prevOpt.isPresent()) {
                        StorageMigrationJournal.OperationRecord prev = prevOpt.get();
                        if (prev.operationType() != StorageMigrationJournal.OperationType.PUT
                            || !prev.objectKey().equals(key)
                            || !Objects.equals(prev.sha256Hex(), spool.sha256Hex())) {
                            throw new OssException(
                                "OperationId conflict for '" + opId + "' on key '" + key
                                    + "': payload or operation differs from initial request"
                            );
                        }
                        if (prev.status() == StorageMigrationJournal.OperationStatus.APPLIED
                            || prev.status() == StorageMigrationJournal.OperationStatus.REPAIR_QUEUED) {
                            return prev.storedResult();
                        }
                    }
                }

                // 2. Stale generation check
                Optional<StorageMigrationJournal.ObjectGenerationRecord> currentGenOpt =
                    journal.findGeneration(config.tenantId(), config.logicalBucket(), key);
                if (explicitGen != null && currentGenOpt.isPresent()
                    && explicitGen < currentGenOpt.get().generation()) {
                    return synthesizeStoredObjectForCurrent(key);
                }

                long gen = (explicitGen != null)
                    ? Math.max(explicitGen, journal.nextGeneration(config.tenantId(), config.logicalBucket(), key))
                    : journal.nextGeneration(config.tenantId(), config.logicalBucket(), key);

                String effectiveOpId = (opId != null) ? opId : ("put-" + UUID.randomUUID());

                // 3. Persist journal entry BEFORE writing to storage ports (v_sketch §12.2.1);
                //    if journal write fails, operation fails closed without touching backends.
                journal.saveOperation(new StorageMigrationJournal.OperationRecord(
                    config.tenantId(),
                    config.logicalBucket(),
                    effectiveOpId,
                    key,
                    StorageMigrationJournal.OperationType.PUT,
                    gen,
                    spool.sha256Hex(),
                    spool.byteLength(),
                    cmd.contentType(),
                    cleanMeta,
                    StorageMigrationJournal.OperationStatus.PENDING,
                    null,
                    null,
                    now
                ));

                SideRouting routing = currentRouting();

                // 4. Apply to primary first from repeatable spool
                StoredObject primaryStored;
                try {
                    primaryStored = writeFromSpool(routing.primaryPort(), routing.primaryProfile(), key, spool, cmd.contentType(), cmd.contentMd5(), cleanMeta);
                    telemetry.recordDualWrite(config.logicalBucket(), "primary", "put", "ok");
                } catch (RuntimeException primaryErr) {
                    telemetry.recordDualWrite(config.logicalBucket(), "primary", "put", "error");
                    journal.saveOperation(new StorageMigrationJournal.OperationRecord(
                        config.tenantId(),
                        config.logicalBucket(),
                        effectiveOpId,
                        key,
                        StorageMigrationJournal.OperationType.PUT,
                        gen,
                        spool.sha256Hex(),
                        spool.byteLength(),
                        cmd.contentType(),
                        cleanMeta,
                        StorageMigrationJournal.OperationStatus.FAILED,
                        null,
                        primaryErr.getMessage(),
                        now
                    ));
                    throw primaryErr;
                }

                // 5. Apply to secondary from repeatable spool (never re-reading caller's original stream)
                boolean presentOld = routing.primarySide().equals(SIDE_OLD);
                boolean presentNew = routing.primarySide().equals(SIDE_NEW);
                try {
                    writeFromSpool(routing.secondaryPort(), routing.secondaryProfile(), key, spool, cmd.contentType(), cmd.contentMd5(), cleanMeta);
                    telemetry.recordDualWrite(config.logicalBucket(), "secondary", "put", "ok");
                    presentOld = true;
                    presentNew = true;
                } catch (RuntimeException secondaryErr) {
                    telemetry.recordDualWrite(config.logicalBucket(), "secondary", "put", "error");
                    telemetry.recordSecondaryError(config.logicalBucket());
                    journal.saveGenerationIfNotStale(new StorageMigrationJournal.ObjectGenerationRecord(
                        config.tenantId(),
                        config.logicalBucket(),
                        key,
                        gen,
                        false,
                        spool.sha256Hex(),
                        spool.byteLength(),
                        cmd.contentType(),
                        cleanMeta,
                        presentOld,
                        presentNew,
                        now
                    ));
                    journal.enqueueRepair(
                        config.tenantId(),
                        config.logicalBucket(),
                        key,
                        StorageMigrationJournal.OperationType.PUT,
                        gen,
                        routing.secondarySide(),
                        spool.sha256Hex(),
                        now,
                        secondaryErr.getMessage()
                    );

                    if (config.secondaryFailurePolicy() == SecondaryFailurePolicy.STRICT) {
                        journal.saveOperation(new StorageMigrationJournal.OperationRecord(
                            config.tenantId(),
                            config.logicalBucket(),
                            effectiveOpId,
                            key,
                            StorageMigrationJournal.OperationType.PUT,
                            gen,
                            spool.sha256Hex(),
                            spool.byteLength(),
                            cmd.contentType(),
                            cleanMeta,
                            StorageMigrationJournal.OperationStatus.INCOMPLETE,
                            primaryStored,
                            secondaryErr.getMessage(),
                            now
                        ));
                        throw new OssException(
                            "E16 strict dual-write secondary failure on bucket '" + config.logicalBucket()
                                + "' (" + routing.secondaryProfile() + "): " + secondaryErr.getMessage()
                        );
                    }

                    // ASYNC_REPAIR: caller receives primary success; repair journal blocks cutover until drained
                    journal.saveOperation(new StorageMigrationJournal.OperationRecord(
                        config.tenantId(),
                        config.logicalBucket(),
                        effectiveOpId,
                        key,
                        StorageMigrationJournal.OperationType.PUT,
                        gen,
                        spool.sha256Hex(),
                        spool.byteLength(),
                        cmd.contentType(),
                        cleanMeta,
                        StorageMigrationJournal.OperationStatus.REPAIR_QUEUED,
                        primaryStored,
                        secondaryErr.getMessage(),
                        now
                    ));
                    return primaryStored;
                }

                // Both sides succeeded
                journal.saveGenerationIfNotStale(new StorageMigrationJournal.ObjectGenerationRecord(
                    config.tenantId(),
                    config.logicalBucket(),
                    key,
                    gen,
                    false,
                    spool.sha256Hex(),
                    spool.byteLength(),
                    cmd.contentType(),
                    cleanMeta,
                    true,
                    true,
                    now
                ));
                journal.saveOperation(new StorageMigrationJournal.OperationRecord(
                    config.tenantId(),
                    config.logicalBucket(),
                    effectiveOpId,
                    key,
                    StorageMigrationJournal.OperationType.PUT,
                    gen,
                    spool.sha256Hex(),
                    spool.byteLength(),
                    cmd.contentType(),
                    cleanMeta,
                    StorageMigrationJournal.OperationStatus.APPLIED,
                    primaryStored,
                    null,
                    now
                ));
                return primaryStored;
            });
        } finally {
            telemetry.recordWriteLatency(config.logicalBucket(), Duration.between(started, clock.instant()));
        }
    }

    /**
     * Convenience idempotent put entry point accepting explicit {@code operationId} and optional generation.
     */
    public StoredObject putWithOperationId(PutObjectCommand cmd, String operationId, Long explicitGeneration) {
        Map<String, String> merged = new LinkedHashMap<>(cmd.metadata());
        if (operationId != null && !operationId.isBlank()) {
            merged.put(HEADER_OPERATION_ID, operationId.trim());
        }
        if (explicitGeneration != null) {
            merged.put(HEADER_GENERATION, Long.toString(explicitGeneration));
        }
        PutObjectCommand wrapped = cmd.isFileUpload()
            ? PutObjectCommand.fromFile(cmd.ref(), cmd.sourceFile(), cmd.contentType(), cmd.contentMd5(), merged)
            : PutObjectCommand.fromStream(
                cmd.ref(),
                cmd.content(),
                cmd.contentLength(),
                cmd.contentType(),
                cmd.contentMd5(),
                merged
            );
        return put(wrapped);
    }

    @Override
    public ObjectStream get(ObjectRef ref) {
        Objects.requireNonNull(ref, "ObjectRef must not be null");
        String key = normalizeKey(ref.key());

        Optional<StorageMigrationJournal.ObjectGenerationRecord> genOpt =
            journal.findGeneration(config.tenantId(), config.logicalBucket(), key);
        if (genOpt.isPresent() && genOpt.get().tombstone()) {
            telemetry.recordRead(config.logicalBucket(), "tombstone");
            throw new OssObjectNotFoundException(
                "Object '" + key + "' in bucket '" + config.logicalBucket() + "' was deleted (tombstone)"
            );
        }

        StorageMigrationJournal.BucketRuntimeRecord runtime = requireRuntime();
        if (runtime.direction() == MigrationDirection.ROLLBACK) {
            return readInRollbackMode(key, genOpt.orElse(null));
        }

        // Forward mode (both pre-cutover DUAL_WRITE and post-cutover CUTOVER): try NEW profile first (v_sketch §12.2.3)
        try {
            ObjectStream stream = newPort.get(ObjectRef.of(config.newProfileName(), key, ref.versionId()));
            telemetry.recordRead(config.logicalBucket(), "new");
            return stream;
        } catch (OssObjectNotFoundException notFoundOnNew) {
            // Fall back ONLY on not-found; access denied / timeout / integrity errors propagate immediately
        }

        // Re-check tombstone before falling back to old profile
        Optional<StorageMigrationJournal.ObjectGenerationRecord> refreshedGen =
            journal.findGeneration(config.tenantId(), config.logicalBucket(), key);
        if (refreshedGen.isPresent() && refreshedGen.get().tombstone()) {
            telemetry.recordRead(config.logicalBucket(), "tombstone");
            throw new OssObjectNotFoundException(
                "Object '" + key + "' in bucket '" + config.logicalBucket() + "' was deleted (tombstone)"
            );
        }

        ObjectStream oldStream;
        try {
            oldStream = oldPort.get(ObjectRef.of(config.oldProfileName(), key, ref.versionId()));
        } catch (OssObjectNotFoundException missingEverywhere) {
            telemetry.recordRead(config.logicalBucket(), "not_found");
            throw missingEverywhere;
        }

        telemetry.recordRead(config.logicalBucket(), "fallback");
        if (!config.copyOnRead()) {
            return oldStream;
        }

        // Copy-on-read with SHA-256 verification and generation/tombstone guard (v_sketch §12.2.3 & E17)
        return copyOnReadToNew(key, oldStream);
    }

    private ObjectStream readInRollbackMode(
        String key,
        StorageMigrationJournal.ObjectGenerationRecord generationRecord
    ) {
        // If journal proves the latest generation only exists on NEW (written post-cutover and repair to OLD not yet drained),
        // read from NEW so post-cutover writes are never lost or shadowed by stale OLD bytes (v_sketch §12.2.8).
        if (generationRecord != null && !generationRecord.presentOnOld() && generationRecord.presentOnNew()) {
            ObjectStream fromNew = newPort.get(ObjectRef.of(config.newProfileName(), key));
            telemetry.recordRead(config.logicalBucket(), "fallback");
            return fromNew;
        }
        try {
            ObjectStream fromOld = oldPort.get(ObjectRef.of(config.oldProfileName(), key));
            telemetry.recordRead(config.logicalBucket(), "new");
            return fromOld;
        } catch (OssObjectNotFoundException missingOnOld) {
            if (generationRecord != null && !generationRecord.tombstone() && generationRecord.presentOnNew()) {
                ObjectStream fromNew = newPort.get(ObjectRef.of(config.newProfileName(), key));
                telemetry.recordRead(config.logicalBucket(), "fallback");
                return fromNew;
            }
            telemetry.recordRead(config.logicalBucket(), "not_found");
            throw missingOnOld;
        }
    }

    private ObjectStream copyOnReadToNew(String key, ObjectStream oldStream) {
        Map<String, String> oldMeta = MetadataAwareObjectStream.extractMetadata(oldStream);
        byte[] payload;
        try (ObjectStream autoClose = oldStream) {
            payload = autoClose.readAllBytes();
        } catch (IOException e) {
            throw new OssException("Failed reading fallback object '" + key + "': " + e.getMessage());
        }
        String expectedSha = RepeatableContentSpool.sha256Hex(payload);

        journal.withKeyLock(config.tenantId(), config.logicalBucket(), key, () -> {
            Optional<StorageMigrationJournal.ObjectGenerationRecord> genBefore =
                journal.findGeneration(config.tenantId(), config.logicalBucket(), key);
            if (genBefore.isPresent() && genBefore.get().tombstone()) {
                return null;
            }
            long observedGen = genBefore.map(StorageMigrationJournal.ObjectGenerationRecord::generation).orElse(0L);
            try {
                newPort.put(PutObjectCommand.fromBytes(
                    ObjectRef.of(config.newProfileName(), key),
                    payload,
                    oldStream.contentType(),
                    oldMeta
                ));
                // Verify SHA-256 on target after copy
                try (ObjectStream verifyStream = newPort.get(ObjectRef.of(config.newProfileName(), key))) {
                    String actualSha = RepeatableContentSpool.sha256Hex(verifyStream.readAllBytes());
                    if (!expectedSha.equals(actualSha)) {
                        telemetry.recordChecksumMismatch(config.logicalBucket());
                        throw new OssException("Copy-on-read SHA-256 mismatch for key '" + key + "'");
                    }
                }
                // Post-write tombstone & newer-generation race check (E17)
                Optional<StorageMigrationJournal.ObjectGenerationRecord> genAfter =
                    journal.findGeneration(config.tenantId(), config.logicalBucket(), key);
                if (genAfter.isPresent() && (genAfter.get().tombstone() || genAfter.get().generation() > observedGen && observedGen > 0)) {
                    if (genAfter.get().tombstone()) {
                        newPort.delete(ObjectRef.of(config.newProfileName(), key));
                    }
                    return null;
                }
                long effectiveGen = observedGen > 0
                    ? observedGen
                    : journal.nextGeneration(config.tenantId(), config.logicalBucket(), key);
                journal.saveGenerationIfNotStale(new StorageMigrationJournal.ObjectGenerationRecord(
                    config.tenantId(),
                    config.logicalBucket(),
                    key,
                    effectiveGen,
                    false,
                    expectedSha,
                    payload.length,
                    oldStream.contentType(),
                    oldMeta,
                    true,
                    true,
                    clock.instant()
                ));
                telemetry.recordCopyOnRead(config.logicalBucket(), "ok");
            } catch (Exception copyErr) {
                // Copy-on-read error MUST NOT break the user's read; log WARN and enqueue repair (v_sketch §12.2.3)
                log.warn("Copy-on-read failed for bucket='{}' key='{}': {}", config.logicalBucket(), key, copyErr.getMessage());
                telemetry.recordCopyOnRead(config.logicalBucket(), "error");
                long repairGen = observedGen > 0
                    ? observedGen
                    : journal.nextGeneration(config.tenantId(), config.logicalBucket(), key);
                journal.enqueueRepair(
                    config.tenantId(),
                    config.logicalBucket(),
                    key,
                    StorageMigrationJournal.OperationType.PUT,
                    repairGen,
                    SIDE_NEW,
                    expectedSha,
                    clock.instant(),
                    copyErr.getMessage()
                );
            }
            return null;
        });

        return new MetadataAwareObjectStream(
            ObjectRef.of(profileName(), key),
            new ByteArrayInputStream(payload),
            payload.length,
            oldStream.contentType(),
            oldStream.eTag(),
            oldMeta
        );
    }

    @Override
    public void delete(ObjectRef ref) {
        deleteWithOperationId(ref, null);
    }

    public void deleteWithOperationId(ObjectRef ref, String operationId) {
        Objects.requireNonNull(ref, "ObjectRef must not be null");
        assertWritesOpen();
        Instant started = clock.instant();
        String key = normalizeKey(ref.key());

        try {
            journal.withKeyLock(config.tenantId(), config.logicalBucket(), key, () -> {
                Instant now = clock.instant();
                if (operationId != null && !operationId.isBlank()) {
                    Optional<StorageMigrationJournal.OperationRecord> prevOpt =
                        journal.findOperation(config.tenantId(), config.logicalBucket(), operationId.trim());
                    if (prevOpt.isPresent()) {
                        StorageMigrationJournal.OperationRecord prev = prevOpt.get();
                        if (prev.operationType() != StorageMigrationJournal.OperationType.DELETE
                            || !prev.objectKey().equals(key)) {
                            throw new OssException(
                                "OperationId conflict for '" + operationId + "' on delete of key '" + key + "'"
                            );
                        }
                        if (prev.status() == StorageMigrationJournal.OperationStatus.APPLIED
                            || prev.status() == StorageMigrationJournal.OperationStatus.REPAIR_QUEUED) {
                            return null;
                        }
                    }
                }

                long gen = journal.nextGeneration(config.tenantId(), config.logicalBucket(), key);
                String effectiveOpId = (operationId != null && !operationId.isBlank())
                    ? operationId.trim()
                    : ("del-" + UUID.randomUUID());

                // 1. Record tombstone FIRST so concurrent reads/backfills immediately treat key as deleted (v_sketch §12.2.5 / E17)
                journal.saveOperation(new StorageMigrationJournal.OperationRecord(
                    config.tenantId(),
                    config.logicalBucket(),
                    effectiveOpId,
                    key,
                    StorageMigrationJournal.OperationType.DELETE,
                    gen,
                    null,
                    0L,
                    null,
                    Map.of(),
                    StorageMigrationJournal.OperationStatus.PENDING,
                    null,
                    null,
                    now
                ));
                journal.saveGenerationIfNotStale(new StorageMigrationJournal.ObjectGenerationRecord(
                    config.tenantId(),
                    config.logicalBucket(),
                    key,
                    gen,
                    true,
                    null,
                    0L,
                    null,
                    Map.of(),
                    false,
                    false,
                    now
                ));

                SideRouting routing = currentRouting();
                try {
                    routing.primaryPort().delete(ObjectRef.of(routing.primaryProfile(), key));
                    telemetry.recordDualWrite(config.logicalBucket(), "primary", "delete", "ok");
                } catch (OssObjectNotFoundException ignored) {
                    // Deleting a non-existent object counts as success (v_sketch §12.2.5)
                    telemetry.recordDualWrite(config.logicalBucket(), "primary", "delete", "ok");
                } catch (RuntimeException primaryErr) {
                    telemetry.recordDualWrite(config.logicalBucket(), "primary", "delete", "error");
                    journal.enqueueRepair(
                        config.tenantId(),
                        config.logicalBucket(),
                        key,
                        StorageMigrationJournal.OperationType.DELETE,
                        gen,
                        routing.primarySide(),
                        null,
                        now,
                        primaryErr.getMessage()
                    );
                    throw primaryErr;
                }

                try {
                    routing.secondaryPort().delete(ObjectRef.of(routing.secondaryProfile(), key));
                    telemetry.recordDualWrite(config.logicalBucket(), "secondary", "delete", "ok");
                } catch (OssObjectNotFoundException ignored) {
                    telemetry.recordDualWrite(config.logicalBucket(), "secondary", "delete", "ok");
                } catch (RuntimeException secondaryErr) {
                    telemetry.recordDualWrite(config.logicalBucket(), "secondary", "delete", "error");
                    telemetry.recordSecondaryError(config.logicalBucket());
                    journal.enqueueRepair(
                        config.tenantId(),
                        config.logicalBucket(),
                        key,
                        StorageMigrationJournal.OperationType.DELETE,
                        gen,
                        routing.secondarySide(),
                        null,
                        now,
                        secondaryErr.getMessage()
                    );
                    if (config.secondaryFailurePolicy() == SecondaryFailurePolicy.STRICT) {
                        journal.saveOperation(new StorageMigrationJournal.OperationRecord(
                            config.tenantId(),
                            config.logicalBucket(),
                            effectiveOpId,
                            key,
                            StorageMigrationJournal.OperationType.DELETE,
                            gen,
                            null,
                            0L,
                            null,
                            Map.of(),
                            StorageMigrationJournal.OperationStatus.INCOMPLETE,
                            null,
                            secondaryErr.getMessage(),
                            now
                        ));
                        throw new OssException(
                            "E16 strict dual-delete secondary failure on bucket '" + config.logicalBucket()
                                + "': " + secondaryErr.getMessage()
                        );
                    }
                    journal.saveOperation(new StorageMigrationJournal.OperationRecord(
                        config.tenantId(),
                        config.logicalBucket(),
                        effectiveOpId,
                        key,
                        StorageMigrationJournal.OperationType.DELETE,
                        gen,
                        null,
                        0L,
                        null,
                        Map.of(),
                        StorageMigrationJournal.OperationStatus.REPAIR_QUEUED,
                        null,
                        secondaryErr.getMessage(),
                        now
                    ));
                    return null;
                }

                journal.saveOperation(new StorageMigrationJournal.OperationRecord(
                    config.tenantId(),
                    config.logicalBucket(),
                    effectiveOpId,
                    key,
                    StorageMigrationJournal.OperationType.DELETE,
                    gen,
                    null,
                    0L,
                    null,
                    Map.of(),
                    StorageMigrationJournal.OperationStatus.APPLIED,
                    null,
                    null,
                    now
                ));
                return null;
            });
        } finally {
            telemetry.recordWriteLatency(config.logicalBucket(), Duration.between(started, clock.instant()));
        }
    }

    @Override
    public boolean exists(ObjectRef ref) {
        Objects.requireNonNull(ref, "ObjectRef must not be null");
        String key = normalizeKey(ref.key());
        Optional<StorageMigrationJournal.ObjectGenerationRecord> genOpt =
            journal.findGeneration(config.tenantId(), config.logicalBucket(), key);
        if (genOpt.isPresent() && genOpt.get().tombstone()) {
            return false;
        }
        StorageMigrationJournal.BucketRuntimeRecord runtime = requireRuntime();
        if (runtime.direction() == MigrationDirection.ROLLBACK) {
            if (oldPort.exists(ObjectRef.of(config.oldProfileName(), key))) {
                return true;
            }
            return genOpt.isPresent() && genOpt.get().presentOnNew();
        }
        return newPort.exists(ObjectRef.of(config.newProfileName(), key))
            || oldPort.exists(ObjectRef.of(config.oldProfileName(), key));
    }

    @Override
    public PresignedUrl presignGet(ObjectRef ref, Duration ttl) {
        Objects.requireNonNull(ref, "ObjectRef must not be null");
        String key = normalizeKey(ref.key());
        Optional<StorageMigrationJournal.ObjectGenerationRecord> genOpt =
            journal.findGeneration(config.tenantId(), config.logicalBucket(), key);
        if (genOpt.isPresent() && genOpt.get().tombstone()) {
            throw new OssObjectNotFoundException(
                "Cannot presign GET for tombstoned key '" + key + "' in bucket '" + config.logicalBucket() + "'"
            );
        }
        StorageMigrationJournal.BucketRuntimeRecord runtime = requireRuntime();
        if (runtime.direction() == MigrationDirection.ROLLBACK) {
            if (oldPort.exists(ObjectRef.of(config.oldProfileName(), key))) {
                return oldPort.presignGet(ObjectRef.of(config.oldProfileName(), key), ttl);
            }
            if (genOpt.isPresent() && genOpt.get().presentOnNew()
                && newPort.exists(ObjectRef.of(config.newProfileName(), key))) {
                return newPort.presignGet(ObjectRef.of(config.newProfileName(), key), ttl);
            }
        } else {
            if (newPort.exists(ObjectRef.of(config.newProfileName(), key))) {
                return newPort.presignGet(ObjectRef.of(config.newProfileName(), key), ttl);
            }
            if (oldPort.exists(ObjectRef.of(config.oldProfileName(), key))) {
                return oldPort.presignGet(ObjectRef.of(config.oldProfileName(), key), ttl);
            }
        }
        throw new OssObjectNotFoundException(
            "Cannot presign GET for non-existent key '" + key + "' in bucket '" + config.logicalBucket() + "'"
        );
    }

    @Override
    public PresignedUrl presignPut(ObjectRef ref, Duration ttl, Map<String, String> metadata) {
        // Exception E18: presigned PUT bypasses the dual-write decorator and is disabled while migration is active
        throw new UnsupportedCapabilityException(
            "E18: presignPut is disabled on bucket '" + config.logicalBucket()
                + "' while temporary storage migration is active; upload through backend API instead",
            Set.of(StorageCapability.PRESIGN_PUT)
        );
    }

    @Override
    public String publicUrl(ObjectRef ref) {
        SideRouting routing = currentRouting();
        return routing.primaryPort().publicUrl(ObjectRef.of(routing.primaryProfile(), normalizeKey(ref.key())));
    }

    @Override
    public StorageCapabilities capabilities() {
        StorageCapabilities p = oldPort.capabilities();
        StorageCapabilities n = newPort.capabilities();
        // Intersection of both profiles, with presignPut explicitly disabled during active migration (E18)
        return new StorageCapabilities(
            p.objectLock() && n.objectLock(),
            p.versioning() && n.versioning(),
            p.presignGet() && n.presignGet(),
            false,
            p.multipart() && n.multipart(),
            p.bucketNotifications() && n.bucketNotifications(),
            p.bucketPolicy() && n.bucketPolicy(),
            p.anonymousRead() && n.anonymousRead()
        );
    }

    @Override
    public HealthStatus health() {
        SideRouting routing = currentRouting();
        HealthStatus primaryHealth = routing.primaryPort().health();
        HealthStatus secondaryHealth = routing.secondaryPort().health();
        if (primaryHealth.status() == HealthStatus.Status.DOWN) {
            return primaryHealth;
        }
        if (secondaryHealth.status() != HealthStatus.Status.UP) {
            return HealthStatus.degraded(
                routing.primaryProfile(),
                primaryHealth.checkMethod(),
                "Migration secondary '" + routing.secondaryProfile() + "' degraded/unreachable: " + secondaryHealth.detail(),
                capabilities()
            );
        }
        return primaryHealth;
    }

    @Override
    public String profileName() {
        return currentRouting().primaryProfile();
    }

    @Override
    public AccessPolicyType accessPolicy() {
        return currentRouting().primaryPort().accessPolicy();
    }

    @Override
    public String generateKey(String suffix) {
        return currentRouting().primaryPort().generateKey(suffix);
    }

    @Override
    public String resolveKey(String pathOrUrl) {
        String resolvedPrimary = currentRouting().primaryPort().resolveKey(pathOrUrl);
        if (!Objects.equals(resolvedPrimary, pathOrUrl)) {
            return resolvedPrimary;
        }
        return currentRouting().secondaryPort().resolveKey(pathOrUrl);
    }

    /**
     * Drains due (or all, when {@code ignoreSchedule == true}) pending repairs with SHA-256 verification
     * and generation/tombstone safety checks.
     */
    public int runRepairPass(boolean ignoreSchedule) {
        List<StorageMigrationJournal.RepairRecord> candidates = ignoreSchedule
            ? journal.listPendingRepairs(config.tenantId(), config.logicalBucket())
            : journal.listDueRepairs(config.tenantId(), config.logicalBucket(), clock.instant());
        int repaired = 0;
        for (StorageMigrationJournal.RepairRecord repair : candidates) {
            if (executeSingleRepair(repair)) {
                repaired++;
            }
        }
        return repaired;
    }

    private int drainPendingRepairsForSide(String targetSide, boolean ignoreSchedule) {
        List<StorageMigrationJournal.RepairRecord> candidates = (ignoreSchedule
            ? journal.listPendingRepairs(config.tenantId(), config.logicalBucket())
            : journal.listDueRepairs(config.tenantId(), config.logicalBucket(), clock.instant()))
            .stream()
            .filter(r -> r.targetSide().equals(targetSide))
            .toList();
        int repaired = 0;
        for (StorageMigrationJournal.RepairRecord repair : candidates) {
            if (executeSingleRepair(repair)) {
                repaired++;
            }
        }
        return repaired;
    }

    private boolean executeSingleRepair(StorageMigrationJournal.RepairRecord repair) {
        return journal.withKeyLock(config.tenantId(), config.logicalBucket(), repair.objectKey(), () -> {
            Optional<StorageMigrationJournal.ObjectGenerationRecord> latestOpt =
                journal.findGeneration(config.tenantId(), config.logicalBucket(), repair.objectKey());
            if (latestOpt.isPresent() && latestOpt.get().generation() > repair.generation()) {
                // Superseded by a newer generation; mark stale repair completed without clobbering newer state
                journal.markRepairCompleted(repair.repairId());
                return true;
            }

            ObjectStoragePort targetPort = SIDE_NEW.equals(repair.targetSide()) ? newPort : oldPort;
            String targetProfile = SIDE_NEW.equals(repair.targetSide()) ? config.newProfileName() : config.oldProfileName();
            ObjectStoragePort sourcePort = SIDE_NEW.equals(repair.targetSide()) ? oldPort : newPort;
            String sourceProfile = SIDE_NEW.equals(repair.targetSide()) ? config.oldProfileName() : config.newProfileName();

            try {
                if (repair.operationType() == StorageMigrationJournal.OperationType.DELETE
                    || (latestOpt.isPresent() && latestOpt.get().tombstone())) {
                    try {
                        targetPort.delete(ObjectRef.of(targetProfile, repair.objectKey()));
                    } catch (OssObjectNotFoundException ignored) {
                        // Already absent
                    }
                    journal.markRepairCompleted(repair.repairId());
                    return true;
                }

                byte[] bytes;
                String contentType;
                Map<String, String> meta;
                try (ObjectStream src = sourcePort.get(ObjectRef.of(sourceProfile, repair.objectKey()))) {
                    bytes = src.readAllBytes();
                    contentType = src.contentType();
                    meta = MetadataAwareObjectStream.extractMetadata(src);
                }
                String sha = RepeatableContentSpool.sha256Hex(bytes);
                if (repair.sha256Hex() != null && !repair.sha256Hex().equals(sha)) {
                    telemetry.recordChecksumMismatch(config.logicalBucket());
                    throw new OssException("Repair source SHA-256 mismatch for key '" + repair.objectKey() + "'");
                }
                targetPort.put(PutObjectCommand.fromBytes(
                    ObjectRef.of(targetProfile, repair.objectKey()),
                    bytes,
                    contentType,
                    meta
                ));
                if (latestOpt.isPresent()) {
                    StorageMigrationJournal.ObjectGenerationRecord latest = latestOpt.get();
                    journal.saveGenerationIfNotStale(new StorageMigrationJournal.ObjectGenerationRecord(
                        latest.tenantId(),
                        latest.logicalBucket(),
                        latest.objectKey(),
                        latest.generation(),
                        false,
                        sha,
                        bytes.length,
                        contentType,
                        meta,
                        true,
                        true,
                        clock.instant()
                    ));
                }
                journal.markRepairCompleted(repair.repairId());
                return true;
            } catch (Exception err) {
                journal.recordRepairFailure(repair.repairId(), clock.instant(), err.getMessage());
                return false;
            }
        });
    }

    /**
     * Runs keyset-checkpointed background backfill using either the internal copier or the non-destructive
     * {@code rclone copy --ignore-existing --checksum} bridge (never {@code rclone sync}), followed by
     * journal &amp; tombstone reconciliation and SHA-256 + Content-Type + metadata verification
     * (v_sketch §12.2.4, Exception E21 / SMD-52).
     */
    public BackfillReport runBackfillBatch(int maxKeysToProcess) {
        if (maxKeysToProcess < 1) {
            throw new IllegalArgumentException("maxKeysToProcess must be >= 1");
        }
        List<String> sourceListing = requireListableKeys(oldPort, "oldProfile=" + config.oldProfileName());
        StorageMigrationJournal.BucketRuntimeRecord runtime = requireRuntime();
        String checkpoint = runtime.backfillCheckpointKey();

        List<String> pendingKeys = sourceListing.stream()
            .filter(k -> checkpoint == null || k.compareTo(checkpoint) > 0)
            .sorted()
            .limit(maxKeysToProcess)
            .toList();

        List<String> rcloneCommandPlan = List.of();
        if (config.backfillCopier() == BackfillCopierMode.RCLONE) {
            rcloneCommandPlan = rcloneBridge.buildCopyIgnoreExistingCommandPlan(
                "old:" + config.physicalBucket(),
                "new:" + config.physicalBucket(),
                8
            );
            // Execute external/simulated rclone copy --ignore-existing for the batch window, then reconcile & verify below
            rcloneBridge.copyMissingKeys(oldPort, config.oldProfileName(), newPort, config.newProfileName(), pendingKeys);
        }

        List<String> copied = new ArrayList<>();
        List<String> skipped = new ArrayList<>();
        List<String> verified = new ArrayList<>();
        String lastCheckpoint = checkpoint;

        for (String key : pendingKeys) {
            journal.withKeyLock(config.tenantId(), config.logicalBucket(), key, () -> {
                Optional<StorageMigrationJournal.ObjectGenerationRecord> genBefore =
                    journal.findGeneration(config.tenantId(), config.logicalBucket(), key);

                // Tombstone guard BEFORE copy (E17 / E21: clean up if external rclone copied a deleted key)
                if (genBefore.isPresent() && genBefore.get().tombstone()) {
                    if (newPort.exists(ObjectRef.of(config.newProfileName(), key))) {
                        newPort.delete(ObjectRef.of(config.newProfileName(), key));
                    }
                    skipped.add(key);
                    telemetry.incrementBackfillObjects(config.logicalBucket(), "skipped", 1L);
                    return null;
                }

                long observedGen = genBefore.map(StorageMigrationJournal.ObjectGenerationRecord::generation).orElse(0L);
                byte[] oldBytes;
                String oldContentType;
                Map<String, String> oldMeta;
                try (ObjectStream oldObj = oldPort.get(ObjectRef.of(config.oldProfileName(), key))) {
                    oldBytes = oldObj.readAllBytes();
                    oldContentType = oldObj.contentType();
                    oldMeta = MetadataAwareObjectStream.extractMetadata(oldObj);
                } catch (OssObjectNotFoundException vanished) {
                    skipped.add(key);
                    telemetry.incrementBackfillObjects(config.logicalBucket(), "skipped", 1L);
                    return null;
                } catch (IOException ioe) {
                    telemetry.incrementBackfillObjects(config.logicalBucket(), "failed", 1L);
                    throw new OssException("Backfill failed reading source key '" + key + "': " + ioe.getMessage());
                }
                String oldSha = RepeatableContentSpool.sha256Hex(oldBytes);

                boolean targetExists = newPort.exists(ObjectRef.of(config.newProfileName(), key));
                boolean needCopy = !targetExists;
                if (targetExists && genBefore.isPresent() && genBefore.get().sha256Hex() != null) {
                    // Journal reconciliation after rclone --ignore-existing (E21): ensure target matches latest journal SHA
                    try (ObjectStream newObj = newPort.get(ObjectRef.of(config.newProfileName(), key))) {
                        String currentNewSha = RepeatableContentSpool.sha256Hex(newObj.readAllBytes());
                        if (!genBefore.get().sha256Hex().equals(currentNewSha)) {
                            needCopy = true;
                        }
                    } catch (IOException ioe) {
                        needCopy = true;
                    }
                }

                if (needCopy) {
                    newPort.put(PutObjectCommand.fromBytes(
                        ObjectRef.of(config.newProfileName(), key),
                        oldBytes,
                        oldContentType,
                        oldMeta
                    ));
                    copied.add(key);
                    telemetry.incrementBackfillObjects(config.logicalBucket(), "copied", 1L);
                } else {
                    skipped.add(key);
                    telemetry.incrementBackfillObjects(config.logicalBucket(), "skipped", 1L);
                }

                // Mandatory SHA-256 + Content-Type + metadata verification (never trusting ETag alone, v_sketch §12.2.4)
                verifyTargetObjectParity(key, oldSha, oldBytes.length, oldContentType, oldMeta, genBefore.orElse(null));
                verified.add(key);
                telemetry.incrementBackfillObjects(config.logicalBucket(), "verified", 1L);

                // Tombstone / newer-generation race check AFTER copy (E17)
                Optional<StorageMigrationJournal.ObjectGenerationRecord> genAfter =
                    journal.findGeneration(config.tenantId(), config.logicalBucket(), key);
                if (genAfter.isPresent() && genAfter.get().tombstone()) {
                    newPort.delete(ObjectRef.of(config.newProfileName(), key));
                    return null;
                }
                if (genAfter.isEmpty()) {
                    long seededGen = journal.nextGeneration(config.tenantId(), config.logicalBucket(), key);
                    journal.saveGenerationIfNotStale(new StorageMigrationJournal.ObjectGenerationRecord(
                        config.tenantId(),
                        config.logicalBucket(),
                        key,
                        seededGen,
                        false,
                        oldSha,
                        oldBytes.length,
                        oldContentType,
                        oldMeta,
                        true,
                        true,
                        clock.instant()
                    ));
                } else if (observedGen == genAfter.get().generation()) {
                    StorageMigrationJournal.ObjectGenerationRecord g = genAfter.get();
                    journal.saveGenerationIfNotStale(new StorageMigrationJournal.ObjectGenerationRecord(
                        g.tenantId(),
                        g.logicalBucket(),
                        g.objectKey(),
                        g.generation(),
                        false,
                        g.sha256Hex() != null ? g.sha256Hex() : oldSha,
                        g.contentLength() > 0 ? g.contentLength() : oldBytes.length,
                        g.contentType() != null ? g.contentType() : oldContentType,
                        g.metadata().isEmpty() ? oldMeta : g.metadata(),
                        true,
                        true,
                        clock.instant()
                    ));
                }
                return null;
            });

            lastCheckpoint = key;
            journal.updateBackfillCheckpoint(config.tenantId(), config.logicalBucket(), lastCheckpoint, clock.instant());
        }

        boolean completedAll = pendingKeys.size() < maxKeysToProcess
            && sourceListing.stream().noneMatch(k -> lastCheckpointSafe(checkpoint, pendingKeys) == null
                || k.compareTo(lastCheckpointSafe(checkpoint, pendingKeys)) > 0);

        // Report extra keys present on target that do not exist on source (without deleting them via rclone sync)
        Set<String> extraOnNew = new LinkedHashSet<>(requireListableKeys(newPort, "newProfile=" + config.newProfileName()));
        extraOnNew.removeAll(sourceListing);

        return new BackfillReport(
            config.logicalBucket(),
            config.backfillCopier(),
            List.copyOf(copied),
            List.copyOf(skipped),
            List.copyOf(verified),
            List.copyOf(extraOnNew),
            lastCheckpoint,
            completedAll,
            rcloneCommandPlan
        );
    }

    /**
     * Runs full bucket verification before cutover: SHA-256 content + Content-Type + metadata parity,
     * DB {@code sys_oss} referenced key reconciliation, pending repair count = 0, and tombstone violation count = 0
     * under a brief per-bucket write pause (v_sketch §12.2.4, §12.2.6, §10 CoE thresholds).
     */
    public synchronized BucketVerificationReport verifyForCutover(Collection<String> dbReferencedKeys) {
        StorageMigrationJournal.BucketRuntimeRecord before = requireRuntime();
        Instant now = clock.instant();
        if (!before.state().isPostCutoverForward() && before.state() != MigrationState.COMPLETED) {
            journal.saveBucketRuntime(withState(before, MigrationState.VERIFYING, now));
        }

        boolean previousPause = this.writePaused;
        this.writePaused = true;
        try {
            List<String> oldKeys = requireListableKeys(oldPort, "oldProfile=" + config.oldProfileName());
            List<String> newKeys = requireListableKeys(newPort, "newProfile=" + config.newProfileName());
            Set<String> newKeySet = new LinkedHashSet<>(newKeys);

            Set<String> tombstonedKeys = new LinkedHashSet<>();
            for (StorageMigrationJournal.ObjectGenerationRecord rec :
                journal.listGenerations(config.tenantId(), config.logicalBucket())) {
                if (rec.tombstone()) {
                    tombstonedKeys.add(rec.objectKey());
                }
            }

            List<String> tombstoneViolations = new ArrayList<>();
            for (String tombKey : tombstonedKeys) {
                if (newPort.exists(ObjectRef.of(config.newProfileName(), tombKey))
                    || oldPort.exists(ObjectRef.of(config.oldProfileName(), tombKey))) {
                    tombstoneViolations.add(tombKey);
                }
            }

            List<String> missingOnNew = new ArrayList<>();
            List<String> checksumMismatches = new ArrayList<>();
            List<String> metadataMismatches = new ArrayList<>();

            for (String key : oldKeys) {
                if (tombstonedKeys.contains(key)) {
                    continue;
                }
                if (!newKeySet.contains(key) && !newPort.exists(ObjectRef.of(config.newProfileName(), key))) {
                    missingOnNew.add(key);
                    continue;
                }
                try (ObjectStream oldObj = oldPort.get(ObjectRef.of(config.oldProfileName(), key));
                     ObjectStream newObj = newPort.get(ObjectRef.of(config.newProfileName(), key))) {
                    String oldSha = RepeatableContentSpool.sha256Hex(oldObj.readAllBytes());
                    String newSha = RepeatableContentSpool.sha256Hex(newObj.readAllBytes());
                    if (!oldSha.equals(newSha)) {
                        checksumMismatches.add(key);
                        telemetry.recordChecksumMismatch(config.logicalBucket());
                    }
                    if (!Objects.equals(normalizeContentType(oldObj.contentType()), normalizeContentType(newObj.contentType()))
                        || !MetadataAwareObjectStream.extractMetadata(oldObj)
                            .equals(MetadataAwareObjectStream.extractMetadata(newObj))) {
                        metadataMismatches.add(key);
                    }
                } catch (IOException ioe) {
                    checksumMismatches.add(key);
                    telemetry.recordChecksumMismatch(config.logicalBucket());
                }
            }

            List<String> missingDbKeys = new ArrayList<>();
            if (dbReferencedKeys != null) {
                for (String rawKey : dbReferencedKeys) {
                    if (rawKey == null || rawKey.isBlank()) {
                        continue;
                    }
                    String norm = normalizeKey(rawKey);
                    if (!tombstonedKeys.contains(norm)
                        && !newPort.exists(ObjectRef.of(config.newProfileName(), norm))) {
                        missingDbKeys.add(norm);
                    }
                }
            }

            Set<String> extraOnNew = new LinkedHashSet<>(newKeys);
            oldKeys.forEach(extraOnNew::remove);
            tombstonedKeys.forEach(extraOnNew::remove);

            int pendingRepairs = journal.listPendingRepairs(config.tenantId(), config.logicalBucket()).size();
            long oldestRepairSec = (long) oldestPendingRepairAgeSeconds();

            StorageMigrationTelemetry.CoeEvaluation coe = telemetry.evaluateCoeThresholds(
                config.logicalBucket(),
                pendingRepairs,
                oldestRepairSec,
                tombstoneViolations.size(),
                checksumMismatches.size(),
                missingDbKeys.size()
            );

            boolean passed = missingOnNew.isEmpty()
                && checksumMismatches.isEmpty()
                && metadataMismatches.isEmpty()
                && missingDbKeys.isEmpty()
                && tombstoneViolations.isEmpty()
                && pendingRepairs == 0
                && coe.cutoverEligible();

            StorageMigrationJournal.BucketRuntimeRecord after = requireRuntime();
            if (!after.state().isPostCutoverForward() && after.state() != MigrationState.COMPLETED) {
                journal.saveBucketRuntime(withState(
                    after,
                    passed ? MigrationState.VERIFIED : MigrationState.DUAL_WRITE,
                    clock.instant()
                ));
            }

            return new BucketVerificationReport(
                passed,
                config.logicalBucket(),
                List.copyOf(missingOnNew),
                List.copyOf(checksumMismatches),
                List.copyOf(metadataMismatches),
                List.copyOf(missingDbKeys),
                List.copyOf(tombstoneViolations),
                List.copyOf(extraOnNew),
                pendingRepairs,
                coe
            );
        } finally {
            this.writePaused = previousPause;
        }
    }

    /**
     * Per-bucket cutover: promotes {@code newProfile} to primary and retains {@code oldProfile} as reverse-mirror
     * secondary for the observation window ({@code >= 7 days}), bumping the bucket epoch only after green verification
     * (v_sketch §12.2.6 &amp; §12.2.7).
     */
    public synchronized CutoverOutcome cutover(Collection<String> dbReferencedKeys) {
        StorageMigrationJournal.BucketRuntimeRecord cur = requireRuntime();
        if (cur.direction() == MigrationDirection.ROLLBACK) {
            throw new OssException(
                "Cutover blocked on bucket '" + config.logicalBucket() + "': direction is currently set to 'rollback'"
            );
        }
        BucketVerificationReport verification = verifyForCutover(dbReferencedKeys);
        if (!verification.passed()) {
            throw new OssException(
                "Cutover blocked on bucket '" + config.logicalBucket()
                    + "': verification failed (checksumMismatches=" + verification.checksumMismatches().size()
                    + ", metadataMismatches=" + verification.metadataMismatches().size()
                    + ", missingOnNew=" + verification.missingOnNew().size()
                    + ", missingDbKeys=" + verification.missingDbKeys().size()
                    + ", pendingRepairs=" + verification.pendingRepairs()
                    + ", tombstoneViolations=" + verification.tombstoneViolations().size() + ")"
            );
        }

        Instant cutoverTime = clock.instant();
        Instant obsEnds = cutoverTime.plus(Duration.ofDays(config.observationDays()));
        StorageMigrationJournal.BucketRuntimeRecord updated = journal.saveBucketRuntime(
            new StorageMigrationJournal.BucketRuntimeRecord(
                cur.tenantId(),
                cur.logicalBucket(),
                cur.oldProfileName(),
                cur.newProfileName(),
                MigrationState.CUTOVER,
                MigrationDirection.FORWARD,
                cur.epoch() + 1L,
                cur.backfillCheckpointKey(),
                cutoverTime,
                obsEnds,
                cutoverTime
            )
        );
        return new CutoverOutcome(
            config.logicalBucket(),
            config.newProfileName(),
            config.oldProfileName(),
            updated.epoch(),
            cutoverTime,
            obsEnds
        );
    }

    /**
     * Completes the observation window ({@code CUTOVER -> FINALIZING -> COMPLETED}) once {@code now >= observationEndsAt},
     * zero pending repairs remain, and zero DB records still reference {@code oldProfileName} (v_sketch §12.2.7).
     * Does NOT delete data from {@code oldPort}.
     */
    public synchronized StorageMigrationJournal.BucketRuntimeRecord completeAfterObservation(
        long remainingOldProfileDbReferences
    ) {
        StorageMigrationJournal.BucketRuntimeRecord cur = requireRuntime();
        if (cur.state() != MigrationState.CUTOVER && cur.state() != MigrationState.FINALIZING) {
            throw new OssException(
                "Cannot finalize migration for bucket '" + config.logicalBucket()
                    + "' from state " + cur.state() + " (must be CUTOVER)"
            );
        }
        Instant now = clock.instant();
        if (cur.observationEndsAt() != null && now.isBefore(cur.observationEndsAt())) {
            throw new OssException(
                "Observation window for bucket '" + config.logicalBucket()
                    + "' has not elapsed yet (ends at " + cur.observationEndsAt() + ", now=" + now + ")"
            );
        }
        int pending = journal.listPendingRepairs(config.tenantId(), config.logicalBucket()).size();
        if (pending > 0) {
            throw new OssException(
                "Cannot retire migration decorator for bucket '" + config.logicalBucket()
                    + "': " + pending + " pending repair(s) remain"
            );
        }
        if (remainingOldProfileDbReferences > 0) {
            throw new OssException(
                "Cannot retire migration decorator for bucket '" + config.logicalBucket()
                    + "': " + remainingOldProfileDbReferences + " stored record(s) still reference old profile '"
                    + config.oldProfileName() + "'"
            );
        }

        StorageMigrationJournal.BucketRuntimeRecord finalizing =
            journal.saveBucketRuntime(withState(cur, MigrationState.FINALIZING, now));
        return journal.saveBucketRuntime(new StorageMigrationJournal.BucketRuntimeRecord(
            finalizing.tenantId(),
            finalizing.logicalBucket(),
            finalizing.oldProfileName(),
            finalizing.newProfileName(),
            MigrationState.COMPLETED,
            MigrationDirection.FORWARD,
            finalizing.epoch() + 1L,
            finalizing.backfillCheckpointKey(),
            finalizing.cutoverAt(),
            finalizing.observationEndsAt(),
            now
        ));
    }

    private void verifyTargetObjectParity(
        String key,
        String expectedSha,
        long expectedLength,
        String expectedContentType,
        Map<String, String> expectedMeta,
        StorageMigrationJournal.ObjectGenerationRecord journalGen
    ) {
        String targetExpectedSha = (journalGen != null && journalGen.sha256Hex() != null)
            ? journalGen.sha256Hex()
            : expectedSha;
        long targetExpectedLen = (journalGen != null && journalGen.sha256Hex() != null)
            ? journalGen.contentLength()
            : expectedLength;
        String targetExpectedCt = (journalGen != null && journalGen.sha256Hex() != null)
            ? journalGen.contentType()
            : expectedContentType;
        Map<String, String> targetExpectedMeta = (journalGen != null && journalGen.sha256Hex() != null)
            ? journalGen.metadata()
            : expectedMeta;

        try (ObjectStream targetObj = newPort.get(ObjectRef.of(config.newProfileName(), key))) {
            byte[] targetBytes = targetObj.readAllBytes();
            String actualSha = RepeatableContentSpool.sha256Hex(targetBytes);
            if (!targetExpectedSha.equals(actualSha) || targetBytes.length != targetExpectedLen) {
                telemetry.recordChecksumMismatch(config.logicalBucket());
                throw new OssException("Backfill SHA-256 verification failed for key '" + key + "'");
            }
            if (!Objects.equals(normalizeContentType(targetExpectedCt), normalizeContentType(targetObj.contentType()))) {
                throw new OssException("Backfill Content-Type verification failed for key '" + key + "'");
            }
            Map<String, String> actualMeta = MetadataAwareObjectStream.extractMetadata(targetObj);
            if (!targetExpectedMeta.equals(actualMeta)) {
                throw new OssException("Backfill metadata verification failed for key '" + key + "'");
            }
        } catch (IOException ioe) {
            throw new OssException("Backfill target read verification failed for key '" + key + "': " + ioe.getMessage());
        }
    }

    private StoredObject writeFromSpool(
        ObjectStoragePort port,
        String targetProfileName,
        String key,
        RepeatableContentSpool spool,
        String contentType,
        String contentMd5,
        Map<String, String> metadata
    ) {
        ObjectRef targetRef = ObjectRef.of(targetProfileName, key);
        PutObjectCommand targetCmd = PutObjectCommand.fromStream(
            targetRef,
            spool.openStream(),
            spool.byteLength(),
            contentType,
            contentMd5,
            metadata
        );
        return port.put(targetCmd);
    }

    private StoredObject synthesizeStoredObjectForCurrent(String key) {
        SideRouting routing = currentRouting();
        ObjectRef ref = ObjectRef.of(routing.primaryProfile(), key);
        StorageMigrationJournal.ObjectGenerationRecord cur =
            journal.findGeneration(config.tenantId(), config.logicalBucket(), key).orElse(null);
        long len = cur != null ? cur.contentLength() : 0L;
        String ct = cur != null ? cur.contentType() : "application/octet-stream";
        return new StoredObject(ref, cur != null ? cur.sha256Hex() : null, routing.primaryPort().publicUrl(ref), len, ct);
    }

    private SideRouting currentRouting() {
        StorageMigrationJournal.BucketRuntimeRecord runtime = requireRuntime();
        if (runtime.direction() == MigrationDirection.ROLLBACK) {
            return new SideRouting(SIDE_OLD, config.oldProfileName(), oldPort, SIDE_NEW, config.newProfileName(), newPort);
        }
        if (runtime.state().isPostCutoverForward() || runtime.state() == MigrationState.COMPLETED) {
            return new SideRouting(SIDE_NEW, config.newProfileName(), newPort, SIDE_OLD, config.oldProfileName(), oldPort);
        }
        return new SideRouting(SIDE_OLD, config.oldProfileName(), oldPort, SIDE_NEW, config.newProfileName(), newPort);
    }

    private StorageMigrationJournal.BucketRuntimeRecord requireRuntime() {
        return journal.findBucketRuntime(config.tenantId(), config.logicalBucket())
            .orElseThrow(() -> new OssException(
                "Missing migration runtime state for bucket '" + config.logicalBucket() + "'"
            ));
    }

    private static StorageMigrationJournal.BucketRuntimeRecord withState(
        StorageMigrationJournal.BucketRuntimeRecord cur,
        MigrationState nextState,
        Instant now
    ) {
        return new StorageMigrationJournal.BucketRuntimeRecord(
            cur.tenantId(),
            cur.logicalBucket(),
            cur.oldProfileName(),
            cur.newProfileName(),
            nextState,
            cur.direction(),
            cur.epoch(),
            cur.backfillCheckpointKey(),
            cur.cutoverAt(),
            cur.observationEndsAt(),
            now
        );
    }

    private void assertWritesOpen() {
        if (writePaused) {
            throw new OssException(
                "Storage writes are momentarily paused on bucket '" + config.logicalBucket()
                    + "' for final migration delta verification"
            );
        }
    }

    private static List<String> requireListableKeys(ObjectStoragePort port, String label) {
        if (port instanceof ListableObjectStoragePort listable) {
            List<String> all = new ArrayList<>();
            String cursor = null;
            while (true) {
                List<String> page = listable.listKeys(cursor, 500);
                if (page == null || page.isEmpty()) {
                    break;
                }
                all.addAll(page);
                String nextCursor = page.get(page.size() - 1);
                if (Objects.equals(cursor, nextCursor) || page.size() < 500) {
                    break;
                }
                cursor = nextCursor;
            }
            return all.stream().distinct().sorted().toList();
        }
        throw new OssException("Port (" + label + ") does not implement ListableObjectStoragePort for backfill/verification");
    }

    private static String lastCheckpointSafe(String previous, List<String> processed) {
        return processed.isEmpty() ? previous : processed.get(processed.size() - 1);
    }

    private static String normalizeKey(String rawKey) {
        if (rawKey == null || rawKey.isBlank()) {
            throw new IllegalArgumentException("Object key must not be blank");
        }
        String trimmed = rawKey.trim();
        return trimmed.startsWith("/") ? trimmed.substring(1) : trimmed;
    }

    private static String normalizeContentType(String ct) {
        return (ct == null || ct.isBlank()) ? "application/octet-stream" : ct.trim();
    }

    private static String extractOperationId(Map<String, String> meta) {
        if (meta == null || meta.isEmpty()) {
            return null;
        }
        String val = meta.get(HEADER_OPERATION_ID);
        return (val == null || val.isBlank()) ? null : val.trim();
    }

    private static Long extractExplicitGeneration(Map<String, String> meta) {
        if (meta == null || meta.isEmpty()) {
            return null;
        }
        String val = meta.get(HEADER_GENERATION);
        if (val == null || val.isBlank()) {
            return null;
        }
        return Long.parseLong(val.trim());
    }

    private static Map<String, String> stripInternalMetadata(Map<String, String> meta) {
        if (meta == null || meta.isEmpty()) {
            return Map.of();
        }
        Map<String, String> cleaned = new LinkedHashMap<>();
        for (Map.Entry<String, String> e : meta.entrySet()) {
            if (!HEADER_OPERATION_ID.equalsIgnoreCase(e.getKey())
                && !HEADER_GENERATION.equalsIgnoreCase(e.getKey())) {
                cleaned.put(e.getKey(), e.getValue());
            }
        }
        return Map.copyOf(cleaned);
    }

    private record SideRouting(
        String primarySide,
        String primaryProfile,
        ObjectStoragePort primaryPort,
        String secondarySide,
        String secondaryProfile,
        ObjectStoragePort secondaryPort
    ) {
    }

    public record BackfillReport(
        String logicalBucket,
        BackfillCopierMode copierMode,
        List<String> copiedKeys,
        List<String> skippedKeys,
        List<String> verifiedKeys,
        List<String> extraTargetKeys,
        String checkpointKey,
        boolean completedAll,
        List<String> rcloneCommandPlan
    ) {
    }

    public record BucketVerificationReport(
        boolean passed,
        String logicalBucket,
        List<String> missingOnNew,
        List<String> checksumMismatches,
        List<String> metadataMismatches,
        List<String> missingDbKeys,
        List<String> tombstoneViolations,
        List<String> extraOnNew,
        int pendingRepairs,
        StorageMigrationTelemetry.CoeEvaluation coeEvaluation
    ) {
    }

    public record CutoverOutcome(
        String logicalBucket,
        String newPrimaryProfile,
        String observationMirrorProfile,
        long epoch,
        Instant cutoverAt,
        Instant observationEndsAt
    ) {
    }
}
