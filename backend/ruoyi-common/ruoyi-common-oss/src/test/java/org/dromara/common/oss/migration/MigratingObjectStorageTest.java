package org.dromara.common.oss.migration;

import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.dromara.common.oss.capability.StorageBackendType;
import org.dromara.common.oss.capability.StorageCapabilityRegistry;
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
import org.dromara.common.oss.profile.CredentialRefResolver;
import org.dromara.common.oss.profile.PublicOssReadRouter;
import org.dromara.common.oss.profile.StorageBindingDefinition;
import org.dromara.common.oss.profile.StorageBindingRegistry;
import org.dromara.common.oss.profile.StorageCredentials;
import org.dromara.common.oss.profile.StorageProfileDefinition;
import org.dromara.common.oss.profile.StorageProfileProperties;
import org.dromara.common.oss.profile.StorageProfileRegistry;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.NavigableMap;
import java.util.Set;
import java.util.concurrent.ConcurrentSkipListMap;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Comprehensive unit &amp; acceptance tests for Card H temporary migration port per bucket
 * ({@code v_sketch.md} §12.2, Exceptions E16–E22, §10 migration metrics &amp; CoE thresholds / SMD-52).
 */
@Tag("local")
class MigratingObjectStorageTest {

    private static final String TENANT = "000000";

    @Test
    void dualWriteReachesBothProfilesFromSingleReadStreamWhileLeavingOtherBucketsUntouched(@TempDir Path tmp) throws Exception {
        Fixture fx = new Fixture(SecondaryFailurePolicy.ASYNC_REPAIR, false, BackfillCopierMode.INTERNAL);
        StorageBindingRegistry.ResolvedStorageBinding attachBinding = fx.bindingRegistry.resolve(TENANT, "attachments");
        StorageBindingRegistry.ResolvedStorageBinding avatarBinding = fx.bindingRegistry.resolve(TENANT, "avatars");

        assertThat(attachBinding.port()).isInstanceOf(MigratingObjectStorage.class);
        assertThat(avatarBinding.port()).isNotInstanceOf(MigratingObjectStorage.class);

        byte[] payload = "dual-write-attachment-v1".getBytes(StandardCharsets.UTF_8);
        SingleConsumptionStream singleUseStream = new SingleConsumptionStream(payload);
        StoredObject stored = attachBinding.port().put(PutObjectCommand.fromStream(
            ObjectRef.of("legacy-minio", "docs/report.txt"),
            singleUseStream,
            payload.length,
            "text/plain"
        ));

        assertThat(stored.ref().profile()).isEqualTo("legacy-minio");
        assertThat(fx.oldPort.hasKey("docs/report.txt")).isTrue();
        assertThat(fx.newPort.hasKey("docs/report.txt")).isTrue();
        assertThat(fx.oldPort.bytes("docs/report.txt")).isEqualTo(payload);
        assertThat(fx.newPort.bytes("docs/report.txt")).isEqualTo(payload);
        assertThat(fx.avatarPort.keyCount()).isZero();

        // Also exercise file-based PutObjectCommand dual-write
        Path filePayload = tmp.resolve("upload.bin");
        byte[] fileBytes = "file-upload-dual-write".getBytes(StandardCharsets.UTF_8);
        Files.write(filePayload, fileBytes);
        attachBinding.port().put(PutObjectCommand.fromFile(
            ObjectRef.of("legacy-minio", "docs/file.bin"),
            filePayload,
            "application/octet-stream",
            null
        ));
        assertThat(fx.oldPort.bytes("docs/file.bin")).isEqualTo(fileBytes);
        assertThat(fx.newPort.bytes("docs/file.bin")).isEqualTo(fileBytes);
    }

    @Test
    void asyncRepairSecondaryFailureSucceedsOnPrimaryBlocksCutoverUntilRepairedAndRecordsMetrics() {
        Fixture fx = new Fixture(SecondaryFailurePolicy.ASYNC_REPAIR, false, BackfillCopierMode.INTERNAL);
        MigratingObjectStorage decorator = fx.attachmentsDecorator();
        fx.newPort.setFailWrites(true);

        byte[] payload = "async-repair-payload".getBytes(StandardCharsets.UTF_8);
        StoredObject stored = decorator.put(PutObjectCommand.fromBytes(
            ObjectRef.of("legacy-minio", "2027/01/item.txt"),
            payload,
            "text/plain"
        ));

        assertThat(stored).isNotNull();
        assertThat(fx.oldPort.hasKey("2027/01/item.txt")).isTrue();
        assertThat(fx.newPort.hasKey("2027/01/item.txt")).isFalse();
        assertThat(fx.journal.listPendingRepairs(TENANT, "attachments")).hasSize(1);

        // Cutover MUST be blocked while pending repairs > 0 (E16 / CoE threshold)
        assertThatThrownBy(() -> decorator.cutover(List.of("2027/01/item.txt")))
            .isInstanceOf(OssException.class)
            .hasMessageContaining("Cutover blocked");

        // Failing repair attempt increments backoff without losing repair entry
        assertThat(decorator.runRepairPass(true)).isZero();
        assertThat(fx.journal.listPendingRepairs(TENANT, "attachments")).hasSize(1);
        assertThat(fx.journal.listPendingRepairs(TENANT, "attachments").get(0).attempts()).isEqualTo(2);

        // Re-enable secondary and drain repair
        fx.newPort.setFailWrites(false);
        assertThat(decorator.runRepairPass(true)).isEqualTo(1);
        assertThat(fx.journal.listPendingRepairs(TENANT, "attachments")).isEmpty();
        assertThat(fx.newPort.bytes("2027/01/item.txt")).isEqualTo(payload);

        // Verify metrics registered with low-cardinality labels (no tenantId / objectKey tag)
        assertThat(fx.meterRegistry.find(StorageMigrationTelemetry.METRIC_SECONDARY_ERRORS_TOTAL)
            .tag("bucket", "attachments").counter().count()).isEqualTo(1.0);
        fx.meterRegistry.getMeters().forEach(meter -> {
            assertThat(meter.getId().getTag("tenantId")).isNull();
            assertThat(meter.getId().getTag("key")).isNull();
        });
    }

    @Test
    void strictSecondaryFailureThrowsToCallerAndMarksJournalOperationIncomplete() {
        Fixture fx = new Fixture(SecondaryFailurePolicy.STRICT, false, BackfillCopierMode.INTERNAL);
        MigratingObjectStorage decorator = fx.attachmentsDecorator();
        fx.newPort.setFailWrites(true);

        byte[] payload = "strict-backup-payload".getBytes(StandardCharsets.UTF_8);
        assertThatThrownBy(() -> decorator.putWithOperationId(
            PutObjectCommand.fromBytes(ObjectRef.of("legacy-minio", "bk/snap1.tar"), payload, "application/x-tar"),
            "op-strict-1",
            null
        ))
            .isInstanceOf(OssException.class)
            .hasMessageContaining("E16 strict dual-write secondary failure");

        StorageMigrationJournal.OperationRecord op = fx.journal.findOperation(TENANT, "attachments", "op-strict-1").orElseThrow();
        assertThat(op.status()).isEqualTo(StorageMigrationJournal.OperationStatus.INCOMPLETE);
        assertThat(fx.journal.listPendingRepairs(TENANT, "attachments")).hasSize(1);

        // Primary failure fails closed without touching secondary
        fx.oldPort.setFailWrites(true);
        fx.newPort.setFailWrites(false);
        assertThatThrownBy(() -> decorator.put(PutObjectCommand.fromBytes(
            ObjectRef.of("legacy-minio", "bk/primary-fail.tar"),
            payload,
            "application/x-tar"
        ))).isInstanceOf(OssException.class);
        assertThat(fx.newPort.hasKey("bk/primary-fail.tar")).isFalse();
    }

    @Test
    void readThroughFallbackTriesNewFirstCopiesOnReadWithSha256AndRoutesPublicOssRequests() throws Exception {
        Fixture fx = new Fixture(SecondaryFailurePolicy.ASYNC_REPAIR, true, BackfillCopierMode.INTERNAL);
        byte[] legacyBytes = "legacy-only-object".getBytes(StandardCharsets.UTF_8);
        fx.oldPort.seed("legacy/doc.txt", legacyBytes, "text/plain", Map.of("author", "ops"));

        // Route via PublicOssReadRouter (/oss/attachments/legacy/doc.txt) -> hits decorator (E19)
        PublicOssReadRouter router = new PublicOssReadRouter(fx.bindingRegistry);
        try (PublicOssReadRouter.RoutedOssObject routed = router.routePublicRead(TENANT, "/oss/attachments/legacy/doc.txt")) {
            assertThat(routed.stream().readAllBytes()).isEqualTo(legacyBytes);
        }

        // Copy-on-read verified SHA-256 and populated newPort
        assertThat(fx.newPort.hasKey("legacy/doc.txt")).isTrue();
        assertThat(fx.newPort.bytes("legacy/doc.txt")).isEqualTo(legacyBytes);
        assertThat(fx.meterRegistry.find(StorageMigrationTelemetry.METRIC_READ_TOTAL)
            .tag("bucket", "attachments").tag("source", "fallback").counter().count()).isEqualTo(1.0);
        assertThat(fx.meterRegistry.find(StorageMigrationTelemetry.METRIC_COPY_ON_READ_TOTAL)
            .tag("bucket", "attachments").tag("result", "ok").counter().count()).isEqualTo(1.0);

        // Next read comes directly from new profile
        try (ObjectStream second = fx.attachmentsDecorator().get(ObjectRef.of("main-seaweed", "legacy/doc.txt"))) {
            assertThat(second.readAllBytes()).isEqualTo(legacyBytes);
        }
        assertThat(fx.meterRegistry.find(StorageMigrationTelemetry.METRIC_READ_TOTAL)
            .tag("bucket", "attachments").tag("source", "new").counter().count()).isEqualTo(1.0);

        // Copy-on-read write error MUST NOT fail the caller's read; logs WARN & enqueues repair
        fx.oldPort.seed("legacy/cor-fail.txt", legacyBytes, "text/plain", Map.of());
        fx.newPort.setFailWrites(true);
        try (ObjectStream stillReadable = fx.attachmentsDecorator().get(ObjectRef.of("main-seaweed", "legacy/cor-fail.txt"))) {
            assertThat(stillReadable.readAllBytes()).isEqualTo(legacyBytes);
        }
        fx.newPort.setFailWrites(false);
        assertThat(fx.journal.listPendingRepairs(TENANT, "attachments"))
            .anyMatch(r -> r.objectKey().equals("legacy/cor-fail.txt"));

        // Non-404 error (e.g. access denied / timeout) on newPort MUST NOT silently fall back to oldPort
        fx.oldPort.seed("legacy/denied.txt", legacyBytes, "text/plain", Map.of());
        fx.newPort.setSimulatedReadError(new OssException("403 AccessDenied on new profile"));
        assertThatThrownBy(() -> fx.attachmentsDecorator().get(ObjectRef.of("main-seaweed", "legacy/denied.txt")))
            .isInstanceOf(OssException.class)
            .hasMessageContaining("403 AccessDenied");
        fx.newPort.setSimulatedReadError(null);
    }

    @Test
    void tombstonesPreventDeletedObjectsFromReappearingAcrossReadsBackfillAndCopyOnRead() {
        Fixture fx = new Fixture(SecondaryFailurePolicy.ASYNC_REPAIR, true, BackfillCopierMode.INTERNAL);
        MigratingObjectStorage decorator = fx.attachmentsDecorator();

        byte[] payload = "ephemeral-secret-doc".getBytes(StandardCharsets.UTF_8);
        decorator.put(PutObjectCommand.fromBytes(ObjectRef.of("legacy-minio", "goners/a.txt"), payload, "text/plain"));
        assertThat(decorator.exists(ObjectRef.of("legacy-minio", "goners/a.txt"))).isTrue();

        // Delete writes tombstone and deletes from both profiles
        decorator.deleteWithOperationId(ObjectRef.of("legacy-minio", "goners/a.txt"), "del-op-1");
        // Idempotent retry of same delete operationId
        decorator.deleteWithOperationId(ObjectRef.of("legacy-minio", "goners/a.txt"), "del-op-1");

        assertThat(decorator.exists(ObjectRef.of("legacy-minio", "goners/a.txt"))).isFalse();
        assertThatThrownBy(() -> decorator.get(ObjectRef.of("legacy-minio", "goners/a.txt")))
            .isInstanceOf(OssObjectNotFoundException.class);
        assertThatThrownBy(() -> decorator.presignGet(ObjectRef.of("legacy-minio", "goners/a.txt"), Duration.ofMinutes(2)))
            .isInstanceOf(OssObjectNotFoundException.class);

        // Even if stale bytes linger on oldPort (or external rclone copies them), tombstone blocks read & backfill cleans up
        fx.oldPort.seed("goners/a.txt", payload, "text/plain", Map.of());
        fx.newPort.seed("goners/a.txt", payload, "text/plain", Map.of());
        assertThatThrownBy(() -> decorator.get(ObjectRef.of("legacy-minio", "goners/a.txt")))
            .isInstanceOf(OssObjectNotFoundException.class);

        MigratingObjectStorage.BackfillReport report = decorator.runBackfillBatch(10);
        assertThat(report.skippedKeys()).contains("goners/a.txt");
        assertThat(fx.newPort.hasKey("goners/a.txt")).isFalse();

        // Re-creating a previously deleted key allocates a higher generation and lifts the tombstone
        byte[] reborn = "recreated-v2".getBytes(StandardCharsets.UTF_8);
        decorator.put(PutObjectCommand.fromBytes(ObjectRef.of("legacy-minio", "goners/a.txt"), reborn, "text/plain"));
        assertThat(decorator.exists(ObjectRef.of("legacy-minio", "goners/a.txt"))).isTrue();
    }

    @Test
    void operationIdIdempotencyConflictDetectionAndMonotonicGenerationProtection() throws Exception {
        Fixture fx = new Fixture(SecondaryFailurePolicy.ASYNC_REPAIR, false, BackfillCopierMode.INTERNAL);
        MigratingObjectStorage decorator = fx.attachmentsDecorator();

        byte[] v2 = "generation-2-newer".getBytes(StandardCharsets.UTF_8);
        StoredObject first = decorator.putWithOperationId(
            PutObjectCommand.fromBytes(ObjectRef.of("legacy-minio", "idem/doc.txt"), v2, "text/plain"),
            "op-idem-100",
            2L
        );

        // Exact retry with same operationId + content is idempotent
        StoredObject retry = decorator.putWithOperationId(
            PutObjectCommand.fromBytes(ObjectRef.of("legacy-minio", "idem/doc.txt"), v2, "text/plain"),
            "op-idem-100",
            2L
        );
        assertThat(retry).isEqualTo(first);

        // Same operationId with different payload fails closed with conflict
        byte[] different = "conflicting-payload".getBytes(StandardCharsets.UTF_8);
        assertThatThrownBy(() -> decorator.putWithOperationId(
            PutObjectCommand.fromBytes(ObjectRef.of("legacy-minio", "idem/doc.txt"), different, "text/plain"),
            "op-idem-100",
            2L
        ))
            .isInstanceOf(OssException.class)
            .hasMessageContaining("OperationId conflict");

        // Older generation (gen 1 < current gen 2) must NOT overwrite newer generation
        byte[] staleV1 = "stale-generation-1".getBytes(StandardCharsets.UTF_8);
        decorator.putWithOperationId(
            PutObjectCommand.fromBytes(ObjectRef.of("legacy-minio", "idem/doc.txt"), staleV1, "text/plain"),
            "op-stale-gen1",
            1L
        );
        try (ObjectStream current = decorator.get(ObjectRef.of("main-seaweed", "idem/doc.txt"))) {
            assertThat(current.readAllBytes()).isEqualTo(v2);
        }
    }

    @ParameterizedTest
    @EnumSource(BackfillCopierMode.class)
    void backgroundBackfillVerifiesSha256MetadataAndResumesFromKeysetCheckpoint(BackfillCopierMode copierMode) {
        Fixture fx = new Fixture(SecondaryFailurePolicy.ASYNC_REPAIR, false, copierMode);
        MigratingObjectStorage decorator = fx.attachmentsDecorator();

        fx.oldPort.seed("k1.txt", "alpha".getBytes(StandardCharsets.UTF_8), "text/plain", Map.of("tier", "warm"));
        fx.oldPort.seed("k2.txt", "bravo".getBytes(StandardCharsets.UTF_8), "text/plain", Map.of("tier", "warm"));
        fx.oldPort.seed("k3.txt", "charlie".getBytes(StandardCharsets.UTF_8), "text/plain", Map.of("tier", "cold"));

        // Interrupt/batch after 2 objects -> checkpoint saved at k2.txt
        MigratingObjectStorage.BackfillReport batch1 = decorator.runBackfillBatch(2);
        assertThat(batch1.copierMode()).isEqualTo(copierMode);
        assertThat(batch1.verifiedKeys()).containsExactly("k1.txt", "k2.txt");
        assertThat(batch1.checkpointKey()).isEqualTo("k2.txt");
        assertThat(batch1.completedAll()).isFalse();
        if (copierMode == BackfillCopierMode.RCLONE) {
            assertThat(batch1.rcloneCommandPlan()).contains("copy", "--ignore-existing", "--checksum");
            assertThat(batch1.rcloneCommandPlan()).doesNotContain("sync");
        }

        // Resume -> processes only k3.txt after checkpoint k2.txt
        MigratingObjectStorage.BackfillReport batch2 = decorator.runBackfillBatch(2);
        assertThat(batch2.verifiedKeys()).containsExactly("k3.txt");
        assertThat(batch2.checkpointKey()).isEqualTo("k3.txt");
        assertThat(batch2.completedAll()).isTrue();
        assertThat(fx.newPort.bytes("k3.txt")).isEqualTo("charlie".getBytes(StandardCharsets.UTF_8));
    }

    @Test
    void cutoverBlocksOnChecksumMismatchSucceedsWhenGreenReverseMirrorsRetiresAndEnforcesE18E20E22() {
        Fixture fx = new Fixture(SecondaryFailurePolicy.ASYNC_REPAIR, false, BackfillCopierMode.INTERNAL);
        MigratingObjectStorage decorator = fx.attachmentsDecorator();

        // E18: presignPut disabled while migration is active
        assertThatThrownBy(() -> decorator.presignPut(ObjectRef.of("legacy-minio", "direct.bin"), Duration.ofMinutes(5), Map.of()))
            .isInstanceOf(UnsupportedCapabilityException.class)
            .hasMessageContaining("E18");
        assertThat(decorator.capabilities().presignPut()).isFalse();

        // E20: second concurrent migration on the same logical bucket is rejected
        BucketMigrationConfig conflicting = new BucketMigrationConfig(
            TENANT, "attachments", "legacy-minio", "media-rustfs", "smartdock",
            MigrationDirection.FORWARD, SecondaryFailurePolicy.ASYNC_REPAIR, false, BackfillCopierMode.INTERNAL, 7
        );
        assertThatThrownBy(() -> fx.migrationManager.openMigration(conflicting))
            .isInstanceOf(OssException.class)
            .hasMessageContaining("E20");

        // Seed data, backfill, then corrupt target bytes to prove checksum mismatch blocks cutover
        byte[] good = "verified-content".getBytes(StandardCharsets.UTF_8);
        decorator.put(PutObjectCommand.fromBytes(ObjectRef.of("legacy-minio", "cut/a.txt"), good, "text/plain"));
        fx.newPort.seed("cut/a.txt", "corrupted-bytes".getBytes(StandardCharsets.UTF_8), "text/plain", Map.of());

        assertThatThrownBy(() -> decorator.cutover(List.of("cut/a.txt")))
            .isInstanceOf(OssException.class)
            .hasMessageContaining("Cutover blocked");
        assertThat(decorator.profileName()).isEqualTo("legacy-minio");

        // Fix target bytes -> verification green -> cutover succeeds
        fx.newPort.seed("cut/a.txt", good, "text/plain", Map.of());
        MigratingObjectStorage.CutoverOutcome outcome = decorator.cutover(List.of("cut/a.txt"));
        assertThat(outcome.newPrimaryProfile()).isEqualTo("main-seaweed");
        assertThat(outcome.observationMirrorProfile()).isEqualTo("legacy-minio");
        assertThat(decorator.currentState()).isEqualTo(MigrationState.CUTOVER);
        assertThat(decorator.profileName()).isEqualTo("main-seaweed");

        // During observation window, writes hit NEW as primary and reverse-mirror to OLD
        byte[] postCutover = "written-during-observation".getBytes(StandardCharsets.UTF_8);
        decorator.put(PutObjectCommand.fromBytes(ObjectRef.of("main-seaweed", "cut/post.txt"), postCutover, "text/plain"));
        assertThat(fx.newPort.bytes("cut/post.txt")).isEqualTo(postCutover);
        assertThat(fx.oldPort.bytes("cut/post.txt")).isEqualTo(postCutover);

        // Cannot retire decorator before 7-day observation window elapses or while DB records reference old profile
        assertThatThrownBy(() -> fx.migrationManager.retireDecoratorAfterObservation(TENANT, "attachments", 0L))
            .isInstanceOf(OssException.class)
            .hasMessageContaining("Observation window");

        fx.advanceClock(Duration.ofDays(8));
        assertThatThrownBy(() -> fx.migrationManager.retireDecoratorAfterObservation(TENANT, "attachments", 3L))
            .isInstanceOf(OssException.class)
            .hasMessageContaining("still reference old profile");

        // Retire decorator cleanly once observation window elapsed and 0 old references remain
        StorageMigrationJournal.BucketRuntimeRecord completed =
            fx.migrationManager.retireDecoratorAfterObservation(TENANT, "attachments", 0L);
        assertThat(completed.state()).isEqualTo(MigrationState.COMPLETED);
        assertThat(fx.oldPort.hasKey("cut/a.txt")).isTrue(); // old data not auto-deleted

        // Subsequent binding resolution returns unwrapped newPort directly
        StorageBindingRegistry.ResolvedStorageBinding afterRetire = fx.bindingRegistry.resolve(TENANT, "attachments");
        assertThat(afterRetire.port()).isSameAs(fx.newPort);

        // E22: rollback after decorator retirement is rejected
        assertThatThrownBy(() -> fx.migrationManager.setDirection(TENANT, "attachments", MigrationDirection.ROLLBACK))
            .isInstanceOf(OssException.class)
            .hasMessageContaining("E22");
    }

    @Test
    void singleSettingRollbackRestoresOldPrimaryPreservesPostCutoverWritesAndHonorsTombstones() throws Exception {
        Fixture fx = new Fixture(SecondaryFailurePolicy.ASYNC_REPAIR, false, BackfillCopierMode.INTERNAL);
        MigratingObjectStorage decorator = fx.attachmentsDecorator();

        byte[] initial = "before-cutover".getBytes(StandardCharsets.UTF_8);
        byte[] toDelete = "delete-after-cutover".getBytes(StandardCharsets.UTF_8);
        decorator.put(PutObjectCommand.fromBytes(ObjectRef.of("legacy-minio", "rb/keep.txt"), initial, "text/plain"));
        decorator.put(PutObjectCommand.fromBytes(ObjectRef.of("legacy-minio", "rb/del.txt"), toDelete, "text/plain"));

        decorator.cutover(List.of("rb/keep.txt", "rb/del.txt"));

        // Post-cutover: simulate oldPort temporarily failing reverse-mirror while a new object is written on NEW,
        // and delete rb/del.txt
        fx.oldPort.setFailWrites(true);
        byte[] postWrite = "created-after-cutover-only-on-new".getBytes(StandardCharsets.UTF_8);
        decorator.put(PutObjectCommand.fromBytes(ObjectRef.of("main-seaweed", "rb/new-only.txt"), postWrite, "text/plain"));
        assertThat(fx.newPort.hasKey("rb/new-only.txt")).isTrue();
        assertThat(fx.oldPort.hasKey("rb/new-only.txt")).isFalse();

        fx.oldPort.setFailWrites(false);
        decorator.delete(ObjectRef.of("main-seaweed", "rb/del.txt"));

        // Even if oldPort still cannot be written during rollback drain, journal-guided fallback reads rb/new-only.txt from NEW!
        fx.oldPort.setFailWrites(true);
        fx.migrationManager.setDirection(TENANT, "attachments", MigrationDirection.ROLLBACK);
        assertThat(decorator.currentState()).isEqualTo(MigrationState.ROLLED_BACK);
        assertThat(decorator.profileName()).isEqualTo("legacy-minio");

        try (ObjectStream readPostWrite = decorator.get(ObjectRef.of("legacy-minio", "rb/new-only.txt"))) {
            assertThat(readPostWrite.readAllBytes()).isEqualTo(postWrite);
        }
        assertThatThrownBy(() -> decorator.get(ObjectRef.of("legacy-minio", "rb/del.txt")))
            .isInstanceOf(OssObjectNotFoundException.class);

        // New writes after rollback go to oldPort as primary
        fx.oldPort.setFailWrites(false);
        byte[] afterRb = "written-after-rollback".getBytes(StandardCharsets.UTF_8);
        decorator.put(PutObjectCommand.fromBytes(ObjectRef.of("legacy-minio", "rb/after.txt"), afterRb, "text/plain"));
        assertThat(fx.oldPort.bytes("rb/after.txt")).isEqualTo(afterRb);
        assertThat(fx.newPort.hasKey("rb/new-only.txt")).isTrue(); // new profile data preserved

        // PresignGet, health, generateKey, resolveKey coverage
        assertThat(decorator.presignGet(ObjectRef.of("legacy-minio", "rb/keep.txt"), Duration.ofMinutes(2)).url())
            .contains("legacy-minio");
        assertThat(decorator.health().isHealthy()).isTrue();
        assertThat(decorator.generateKey(".txt")).endsWith(".txt");
        assertThat(decorator.resolveKey("http://legacy-minio/rb/keep.txt")).isEqualTo("rb/keep.txt");
    }

    @Test
    void storageProfilePropertiesParsesDeclarativeBucketMigrationSettings() {
        StorageProfileProperties props = new StorageProfileProperties();
        StorageProfileProperties.ProfileEntry oldEntry = new StorageProfileProperties.ProfileEntry();
        oldEntry.setBackend("minio");
        oldEntry.setEndpoint("http://minio:9000");
        oldEntry.setCredentialRef("env:TEST_OLD_CRED");
        StorageProfileProperties.ProfileEntry newEntry = new StorageProfileProperties.ProfileEntry();
        newEntry.setBackend("seaweedfs");
        newEntry.setEndpoint("http://objectstore:8333");
        newEntry.setCredentialRef("env:TEST_NEW_CRED");
        props.getProfiles().put("old-minio", oldEntry);
        props.getProfiles().put("new-seaweed", newEntry);

        StorageProfileProperties.BindingEntry bind = new StorageProfileProperties.BindingEntry();
        bind.setProfile("old-minio");
        bind.setBucket("smartdock");
        StorageProfileProperties.MigrationEntry mig = new StorageProfileProperties.MigrationEntry();
        mig.setTargetProfile("new-seaweed");
        mig.setDirection("forward");
        mig.setSecondaryFailurePolicy("strict");
        mig.setCopyOnRead(true);
        mig.setBackfillCopier("rclone");
        mig.setObservationDays(14);
        bind.setMigration(mig);
        props.getBindings().put("attachments", bind);

        List<StorageBindingDefinition> defs = props.toBindingDefinitions();
        assertThat(defs).hasSize(1);
        StorageBindingDefinition def = defs.get(0);
        assertThat(def.migrationTargetProfileName()).isEqualTo("new-seaweed");
        assertThat(def.migrationConfig()).isNotNull();
        assertThat(def.migrationConfig().secondaryFailurePolicy()).isEqualTo(SecondaryFailurePolicy.STRICT);
        assertThat(def.migrationConfig().copyOnRead()).isTrue();
        assertThat(def.migrationConfig().backfillCopier()).isEqualTo(BackfillCopierMode.RCLONE);
        assertThat(def.migrationConfig().observationDays()).isEqualTo(14);
    }

    @Test
    void validationEdgeCasesGaugesDueRepairsWritePauseAndDeleteSecondaryPoliciesAreEnforced() {
        // Config & enum validation guards
        assertThat(MigrationDirection.fromConfigValue(null)).isEqualTo(MigrationDirection.FORWARD);
        assertThat(MigrationDirection.FORWARD.configValue()).isEqualTo("forward");
        assertThatThrownBy(() -> MigrationDirection.fromConfigValue("sideways"))
            .isInstanceOf(IllegalArgumentException.class);

        assertThat(BackfillCopierMode.fromConfigValue(null)).isEqualTo(BackfillCopierMode.INTERNAL);
        assertThat(BackfillCopierMode.fromConfigValue("internal copier")).isEqualTo(BackfillCopierMode.INTERNAL);
        assertThat(BackfillCopierMode.RCLONE.configValue()).isEqualTo("rclone");
        assertThatThrownBy(() -> BackfillCopierMode.fromConfigValue("scp"))
            .isInstanceOf(IllegalArgumentException.class);

        assertThat(SecondaryFailurePolicy.fromConfigValue(null, "backups")).isEqualTo(SecondaryFailurePolicy.STRICT);
        assertThat(SecondaryFailurePolicy.fromConfigValue(null, "attachments")).isEqualTo(SecondaryFailurePolicy.ASYNC_REPAIR);
        assertThat(SecondaryFailurePolicy.STRICT.configValue()).isEqualTo("strict");
        assertThatThrownBy(() -> SecondaryFailurePolicy.fromConfigValue("ignore", "attachments"))
            .isInstanceOf(IllegalArgumentException.class);

        assertThatThrownBy(() -> new BucketMigrationConfig("", "attachments", "a", "b", "s", null, null, false, null, 7))
            .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new BucketMigrationConfig(TENANT, " ", "a", "b", "s", null, null, false, null, 7))
            .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new BucketMigrationConfig(TENANT, "attachments", "", "b", "s", null, null, false, null, 7))
            .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new BucketMigrationConfig(TENANT, "attachments", "a", "", "s", null, null, false, null, 7))
            .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new BucketMigrationConfig(TENANT, "attachments", "same", "same", "s", null, null, false, null, 7))
            .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new BucketMigrationConfig(TENANT, "attachments", "a", "b", "", null, null, false, null, 7))
            .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new BucketMigrationConfig(TENANT, "attachments", "a", "b", "s", null, null, false, null, 3))
            .isInstanceOf(IllegalArgumentException.class);

        // Telemetry default constructor & registry accessor
        StorageMigrationTelemetry standaloneTelemetry = new StorageMigrationTelemetry();
        assertThat(standaloneTelemetry.meterRegistry()).isNotNull();

        // Spool readAllBytes & tempFile coverage
        try (RepeatableContentSpool sp = RepeatableContentSpool.fromStream(
            new ByteArrayInputStream("spool-bytes".getBytes(StandardCharsets.UTF_8))
        )) {
            assertThat(sp.readAllBytes()).isEqualTo("spool-bytes".getBytes(StandardCharsets.UTF_8));
            assertThat(sp.tempFile()).exists();
        }

        // Strict & async-repair secondary failures on DELETE + writePause + due-repairs schedule + gauges + manager methods
        Fixture fx = new Fixture(SecondaryFailurePolicy.STRICT, false, BackfillCopierMode.INTERNAL);
        MigratingObjectStorage decorator = fx.attachmentsDecorator();
        assertThat(fx.migrationManager.journal()).isSameAs(fx.journal);
        assertThat(fx.migrationManager.telemetry()).isSameAs(fx.telemetry);
        assertThat(fx.migrationManager.findActiveDecorator(TENANT, "attachments")).contains(decorator);
        assertThat(fx.migrationManager.findActiveDecorator(null, "attachments")).isEmpty();

        // Open a migration directly via openMigration on a non-migrating bucket ("avatars")
        BucketMigrationConfig avatarMig = new BucketMigrationConfig(
            TENANT, "avatars", "media-rustfs", "main-seaweed", "smartdock-avatars",
            MigrationDirection.FORWARD, SecondaryFailurePolicy.ASYNC_REPAIR, false, BackfillCopierMode.INTERNAL, 7
        );
        MigratingObjectStorage avatarDec = fx.migrationManager.openMigration(avatarMig);
        assertThat(avatarDec.oldPort()).isSameAs(fx.avatarPort);
        assertThat(avatarDec.newPort()).isSameAs(fx.newPort);
        assertThat(avatarDec.currentEpoch()).isEqualTo(1L);

        // Write pause blocks writes and deletes
        decorator.setWritePaused(true);
        assertThat(decorator.isWritePaused()).isTrue();
        assertThatThrownBy(() -> decorator.put(PutObjectCommand.fromBytes(
            ObjectRef.of("legacy-minio", "paused.txt"), "x".getBytes(StandardCharsets.UTF_8), "text/plain"
        ))).isInstanceOf(OssException.class).hasMessageContaining("paused");
        decorator.setWritePaused(false);

        // Seed object and trigger strict secondary delete failure
        decorator.put(PutObjectCommand.fromBytes(
            ObjectRef.of("legacy-minio", "del/strict.txt"), "bye".getBytes(StandardCharsets.UTF_8), "text/plain"
        ));
        fx.newPort.setFailWrites(true);
        assertThatThrownBy(() -> decorator.deleteWithOperationId(ObjectRef.of("legacy-minio", "del/strict.txt"), "del-strict-op"))
            .isInstanceOf(OssException.class)
            .hasMessageContaining("E16 strict dual-delete");

        // Coalesce duplicate repair on same key + targetSide, then advance clock and drain due repairs via scheduled mode
        fx.journal.enqueueRepair(
            TENANT, "attachments", "del/strict.txt",
            StorageMigrationJournal.OperationType.DELETE, 99L, MigratingObjectStorage.SIDE_NEW,
            null, fx.currentInstant.get(), "second-error"
        );
        // Evaluate gauges while a pending repair and tombstone exist
        assertThat(fx.meterRegistry.find(StorageMigrationTelemetry.METRIC_REPAIR_PENDING)
            .tag("bucket", "attachments").gauge().value()).isGreaterThanOrEqualTo(1.0);
        assertThat(fx.meterRegistry.find(StorageMigrationTelemetry.METRIC_REPAIR_OLDEST_SECONDS)
            .tag("bucket", "attachments").gauge().value()).isGreaterThanOrEqualTo(0.0);
        assertThat(fx.meterRegistry.find(StorageMigrationTelemetry.METRIC_TOMBSTONES)
            .tag("bucket", "attachments").gauge().value()).isGreaterThanOrEqualTo(1.0);

        fx.newPort.setFailWrites(false);
        fx.advanceClock(Duration.ofMinutes(1));
        assertThat(decorator.runRepairPass(false)).isGreaterThanOrEqualTo(1);

        // Switch direction back and forth (ROLLBACK -> FORWARD) and test publicUrl / accessPolicy / health degraded
        decorator.setDirection(MigrationDirection.ROLLBACK);
        assertThat(decorator.publicUrl(ObjectRef.of("legacy-minio", "k.txt"))).isEqualTo("http://legacy-minio/k.txt");
        assertThat(decorator.accessPolicy()).isEqualTo(AccessPolicyType.PUBLIC);
        fx.newPort.setFailWrites(true);
        assertThat(decorator.health().status()).isEqualTo(HealthStatus.Status.DEGRADED);
        fx.newPort.setFailWrites(false);
        decorator.setDirection(MigrationDirection.FORWARD);
        assertThat(decorator.currentState()).isEqualTo(MigrationState.DUAL_WRITE);

        // Forwarding presignGet when object exists on new vs old vs missing
        fx.oldPort.seed("only-old-presign.txt", "abc".getBytes(StandardCharsets.UTF_8), "text/plain", Map.of());
        assertThat(decorator.presignGet(ObjectRef.of("main-seaweed", "only-old-presign.txt"), Duration.ofMinutes(2)).url())
            .contains("legacy-minio");
        fx.newPort.seed("only-new-presign.txt", "abc".getBytes(StandardCharsets.UTF_8), "text/plain", Map.of());
        assertThat(decorator.presignGet(ObjectRef.of("main-seaweed", "only-new-presign.txt"), Duration.ofMinutes(2)).url())
            .contains("main-seaweed");
        assertThatThrownBy(() -> decorator.presignGet(ObjectRef.of("main-seaweed", "missing-presign.txt"), Duration.ofMinutes(2)))
            .isInstanceOf(OssObjectNotFoundException.class);
    }

    private static final class SingleConsumptionStream extends InputStream {
        private final ByteArrayInputStream delegate;
        private final AtomicBoolean closedAndDrained = new AtomicBoolean(false);

        SingleConsumptionStream(byte[] bytes) {
            this.delegate = new ByteArrayInputStream(bytes);
        }

        @Override
        public int read() {
            if (closedAndDrained.get()) {
                throw new IllegalStateException("Caller stream must not be consumed a second time!");
            }
            int b = delegate.read();
            if (b == -1) {
                closedAndDrained.set(true);
            }
            return b;
        }

        @Override
        public int read(byte[] b, int off, int len) throws IOException {
            if (closedAndDrained.get()) {
                throw new IllegalStateException("Caller stream must not be consumed a second time!");
            }
            int n = delegate.read(b, off, len);
            if (n == -1) {
                closedAndDrained.set(true);
            }
            return n;
        }
    }

    private static final class Fixture {
        final SimpleMeterRegistry meterRegistry = new SimpleMeterRegistry();
        final StorageMigrationTelemetry telemetry = new StorageMigrationTelemetry(meterRegistry);
        final InMemoryStorageMigrationJournal journal = new InMemoryStorageMigrationJournal();
        final AtomicReference<Instant> currentInstant = new AtomicReference<>(Instant.parse("2027-01-02T03:00:00Z"));
        final Clock mutableClock = new Clock() {
            @Override
            public ZoneOffset getZone() {
                return ZoneOffset.UTC;
            }

            @Override
            public Clock withZone(java.time.ZoneId zone) {
                return this;
            }

            @Override
            public Instant instant() {
                return currentInstant.get();
            }
        };

        final FakeMemoryObjectStoragePort oldPort = new FakeMemoryObjectStoragePort("legacy-minio");
        final FakeMemoryObjectStoragePort newPort = new FakeMemoryObjectStoragePort("main-seaweed");
        final FakeMemoryObjectStoragePort avatarPort = new FakeMemoryObjectStoragePort("media-rustfs");

        final StorageProfileRegistry profileRegistry;
        final BucketMigrationPortManager migrationManager;
        final StorageBindingRegistry bindingRegistry;

        Fixture(SecondaryFailurePolicy policy, boolean copyOnRead, BackfillCopierMode copierMode) {
            StorageCapabilityRegistry capReg = new StorageCapabilityRegistry();
            Map<String, String> env = Map.of(
                "SMD52_OLD_CRED", "oldAk:oldSk",
                "SMD52_NEW_CRED", "newAk:newSk",
                "SMD52_MEDIA_CRED", "medAk:medSk"
            );
            CredentialRefResolver credResolver = new CredentialRefResolver(
                env::get,
                key -> new StorageCredentials("legacy:sys_oss_config:" + key, "legAk", "legSk")
            );
            Map<String, ObjectStoragePort> portsByName = Map.of(
                "legacy-minio", oldPort,
                "main-seaweed", newPort,
                "media-rustfs", avatarPort
            );
            this.profileRegistry = new StorageProfileRegistry(
                capReg,
                credResolver,
                (def, props) -> portsByName.get(def.name())
            );

            List<StorageProfileDefinition> profiles = List.of(
                new StorageProfileDefinition(
                    TENANT, "legacy-minio", StorageBackendType.MINIO, "http://minio:9000",
                    "env:SMD52_OLD_CRED", "us-east-1", true, Set.of(StorageCapability.PRESIGN_GET),
                    "http://legacy-minio", AccessPolicyType.PUBLIC, false
                ),
                new StorageProfileDefinition(
                    TENANT, "main-seaweed", StorageBackendType.SEAWEEDFS, "http://objectstore:8333",
                    "env:SMD52_NEW_CRED", "us-east-1", true, Set.of(StorageCapability.PRESIGN_GET),
                    "http://main-seaweed", AccessPolicyType.PUBLIC, false
                ),
                new StorageProfileDefinition(
                    TENANT, "media-rustfs", StorageBackendType.RUSTFS, "http://rustfs:9000",
                    "env:SMD52_MEDIA_CRED", "us-east-1", true, Set.of(),
                    "http://media-rustfs", AccessPolicyType.PUBLIC, false
                )
            );

            BucketMigrationConfig attachMig = new BucketMigrationConfig(
                TENANT,
                "attachments",
                "legacy-minio",
                "main-seaweed",
                "smartdock",
                MigrationDirection.FORWARD,
                policy,
                copyOnRead,
                copierMode,
                7
            );
            List<StorageBindingDefinition> bindings = List.of(
                new StorageBindingDefinition(TENANT, "attachments", "legacy-minio", "smartdock", "main-seaweed", true, attachMig),
                new StorageBindingDefinition(TENANT, "avatars", "media-rustfs", "smartdock-avatars", null, false, null)
            );
            this.profileRegistry.applySnapshot(profiles, bindings);
            this.migrationManager = new BucketMigrationPortManager(
                this.profileRegistry,
                this.journal,
                this.telemetry,
                RcloneBackfillBridge.defaultBridge(),
                this.mutableClock
            );
            this.bindingRegistry = new StorageBindingRegistry(this.profileRegistry, this.migrationManager);
        }

        MigratingObjectStorage attachmentsDecorator() {
            return (MigratingObjectStorage) bindingRegistry.resolve(TENANT, "attachments").port();
        }

        void advanceClock(Duration delta) {
            currentInstant.updateAndGet(t -> t.plus(delta));
        }
    }

    static final class FakeMemoryObjectStoragePort implements ObjectStoragePort, ListableObjectStoragePort {
        private record Entry(byte[] bytes, String contentType, Map<String, String> metadata) {
        }

        private final String name;
        private final NavigableMap<String, Entry> store = new ConcurrentSkipListMap<>();
        private volatile boolean failWrites = false;
        private volatile RuntimeException simulatedReadError = null;

        FakeMemoryObjectStoragePort(String name) {
            this.name = name;
        }

        void setFailWrites(boolean failWrites) {
            this.failWrites = failWrites;
        }

        void setSimulatedReadError(RuntimeException err) {
            this.simulatedReadError = err;
        }

        void seed(String key, byte[] bytes, String contentType, Map<String, String> metadata) {
            store.put(key, new Entry(bytes.clone(), contentType, Map.copyOf(metadata)));
        }

        boolean hasKey(String key) {
            return store.containsKey(key);
        }

        byte[] bytes(String key) {
            Entry e = store.get(key);
            if (e == null) {
                throw new AssertionError("Missing key " + key + " in " + name);
            }
            return e.bytes().clone();
        }

        int keyCount() {
            return store.size();
        }

        @Override
        public StoredObject put(PutObjectCommand cmd) {
            if (failWrites) {
                throw new OssException("Simulated write failure on " + name);
            }
            try {
                byte[] data = cmd.isFileUpload()
                    ? Files.readAllBytes(cmd.sourceFile())
                    : cmd.content().readAllBytes();
                String ct = cmd.contentType() != null ? cmd.contentType() : "application/octet-stream";
                store.put(cmd.ref().key(), new Entry(data, ct, cmd.metadata()));
                String sha = RepeatableContentSpool.sha256Hex(data);
                return new StoredObject(
                    ObjectRef.of(name, cmd.ref().key()),
                    sha,
                    publicUrl(cmd.ref()),
                    data.length,
                    ct
                );
            } catch (IOException e) {
                throw new OssException("Read failure in FakeMemoryObjectStoragePort: " + e.getMessage());
            }
        }

        @Override
        public ObjectStream get(ObjectRef ref) {
            if (simulatedReadError != null) {
                throw simulatedReadError;
            }
            Entry entry = store.get(ref.key());
            if (entry == null) {
                throw new OssObjectNotFoundException("Not found on " + name + ": " + ref.key());
            }
            return new MetadataAwareObjectStream(
                ObjectRef.of(name, ref.key()),
                new ByteArrayInputStream(entry.bytes().clone()),
                entry.bytes().length,
                entry.contentType(),
                RepeatableContentSpool.sha256Hex(entry.bytes()),
                entry.metadata()
            );
        }

        @Override
        public void delete(ObjectRef ref) {
            if (failWrites) {
                throw new OssException("Simulated delete failure on " + name);
            }
            store.remove(ref.key());
        }

        @Override
        public boolean exists(ObjectRef ref) {
            return store.containsKey(ref.key());
        }

        @Override
        public PresignedUrl presignGet(ObjectRef ref, Duration ttl) {
            if (!store.containsKey(ref.key())) {
                throw new OssObjectNotFoundException("Missing key for presignGet: " + ref.key());
            }
            return new PresignedUrl(
                "http://" + name + "/" + ref.key() + "?X-Amz-Expires=" + ttl.toSeconds(),
                ttl,
                Instant.now().plus(ttl)
            );
        }

        @Override
        public PresignedUrl presignPut(ObjectRef ref, Duration ttl, Map<String, String> metadata) {
            return new PresignedUrl(
                "http://" + name + "/" + ref.key() + "?put=1",
                ttl,
                Instant.now().plus(ttl)
            );
        }

        @Override
        public String publicUrl(ObjectRef ref) {
            return "http://" + name + "/" + ref.key();
        }

        @Override
        public StorageCapabilities capabilities() {
            return StorageCapabilities.allSupported();
        }

        @Override
        public HealthStatus health() {
            return failWrites
                ? HealthStatus.degraded(name, "fake:memory", "writes-disabled", capabilities())
                : HealthStatus.up(name, "fake:memory", "ok", capabilities());
        }

        @Override
        public String profileName() {
            return name;
        }

        @Override
        public AccessPolicyType accessPolicy() {
            return AccessPolicyType.PUBLIC;
        }

        @Override
        public String generateKey(String suffix) {
            return "2027/01/02/generated" + (suffix == null ? "" : suffix);
        }

        @Override
        public String resolveKey(String pathOrUrl) {
            String prefix = "http://" + name + "/";
            return pathOrUrl != null && pathOrUrl.startsWith(prefix)
                ? pathOrUrl.substring(prefix.length())
                : pathOrUrl;
        }

        @Override
        public List<String> listKeys(String startAfterKey, int limit) {
            Map<String, Entry> view = (startAfterKey == null || startAfterKey.isEmpty())
                ? store
                : store.tailMap(startAfterKey, false);
            return view.keySet().stream().limit(limit).toList();
        }
    }
}
