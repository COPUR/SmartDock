package org.dromara.common.oss.migration;

import org.dromara.common.oss.exception.OssException;
import org.dromara.common.oss.port.ObjectStoragePort;
import org.dromara.common.oss.profile.StorageBindingDefinition;
import org.dromara.common.oss.profile.StorageProfileRegistry;

import java.time.Clock;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Per-bucket registry managing at most one active {@link MigratingObjectStorage} decorator per
 * {@code (tenantId, logicalBucket)} while leaving non-migrating buckets untouched (v_sketch §12.2,
 * Exceptions E20 &amp; E22 / SMD-52).
 */
public class BucketMigrationPortManager {

    private final StorageProfileRegistry profileRegistry;
    private final StorageMigrationJournal journal;
    private final StorageMigrationTelemetry telemetry;
    private final RcloneBackfillBridge rcloneBridge;
    private final Clock clock;
    private final Map<String, MigratingObjectStorage> decorators = new ConcurrentHashMap<>();

    public BucketMigrationPortManager(
        StorageProfileRegistry profileRegistry,
        StorageMigrationJournal journal,
        StorageMigrationTelemetry telemetry
    ) {
        this(profileRegistry, journal, telemetry, RcloneBackfillBridge.defaultBridge(), Clock.systemUTC());
    }

    public BucketMigrationPortManager(
        StorageProfileRegistry profileRegistry,
        StorageMigrationJournal journal,
        StorageMigrationTelemetry telemetry,
        RcloneBackfillBridge rcloneBridge,
        Clock clock
    ) {
        this.profileRegistry = Objects.requireNonNull(profileRegistry, "profileRegistry must not be null");
        this.journal = Objects.requireNonNull(journal, "journal must not be null");
        this.telemetry = Objects.requireNonNull(telemetry, "telemetry must not be null");
        this.rcloneBridge = Objects.requireNonNull(rcloneBridge, "rcloneBridge must not be null");
        this.clock = Objects.requireNonNull(clock, "clock must not be null");
    }

    public StorageMigrationJournal journal() {
        return journal;
    }

    public StorageMigrationTelemetry telemetry() {
        return telemetry;
    }

    /**
     * Resolves or creates the single {@link MigratingObjectStorage} decorator for {@code binding} when a migration
     * is configured and not yet {@code COMPLETED}. Once {@code COMPLETED}, returns the plain {@code newProfile}
     * port directly (decorator removed after the observation window, v_sketch §12.2.7).
     */
    public synchronized ObjectStoragePort resolvePortForBinding(StorageBindingDefinition binding) {
        Objects.requireNonNull(binding, "binding must not be null");
        BucketMigrationConfig migCfg = binding.migrationConfig();
        String key = compositeKey(binding.tenantId(), binding.logicalBucket());

        if (migCfg == null) {
            MigratingObjectStorage existing = decorators.get(key);
            if (existing != null && existing.currentState().isDecoratorActive()) {
                return existing;
            }
            return profileRegistry.portForProfileAndBucket(
                binding.tenantId(),
                binding.profileName(),
                binding.physicalBucket()
            );
        }

        Optional<StorageMigrationJournal.BucketRuntimeRecord> runtimeOpt =
            journal.findBucketRuntime(binding.tenantId(), binding.logicalBucket());
        if (runtimeOpt.isPresent() && runtimeOpt.get().state() == MigrationState.COMPLETED) {
            if (migCfg.direction() == MigrationDirection.ROLLBACK) {
                throw new OssException(
                    "E22: Migration for bucket '" + binding.logicalBucket()
                        + "' in tenant '" + binding.tenantId()
                        + "' is already COMPLETED and its decorator was removed after the observation window; "
                        + "start a new verified reverse migration instead of single-setting rollback"
                );
            }
            decorators.remove(key);
            return profileRegistry.portForProfileAndBucket(
                binding.tenantId(),
                migCfg.newProfileName(),
                binding.physicalBucket()
            );
        }

        MigratingObjectStorage existing = decorators.get(key);
        if (existing != null) {
            if (existing.currentState().isDecoratorActive()) {
                // E20: updateconfig rejects a conflicting second migration while allowing direction/copyOnRead updates
                existing.updateConfig(migCfg);
                return existing;
            }
            decorators.remove(key);
        }

        ObjectStoragePort oldPort = profileRegistry.portForProfileAndBucket(
            binding.tenantId(),
            migCfg.oldProfileName(),
            binding.physicalBucket()
        );
        ObjectStoragePort newPort = profileRegistry.portForProfileAndBucket(
            binding.tenantId(),
            migCfg.newProfileName(),
            binding.physicalBucket()
        );
        MigratingObjectStorage created = new MigratingObjectStorage(
            migCfg,
            oldPort,
            newPort,
            journal,
            telemetry,
            rcloneBridge,
            clock
        );
        decorators.put(key, created);
        return created;
    }

    /**
     * Explicitly registers or rejects a new per-bucket migration (enforcing E20: no second concurrent decorator).
     */
    public synchronized MigratingObjectStorage openMigration(BucketMigrationConfig config) {
        Objects.requireNonNull(config, "config must not be null");
        String key = compositeKey(config.tenantId(), config.logicalBucket());
        MigratingObjectStorage existing = decorators.get(key);
        if (existing != null && existing.currentState().isDecoratorActive()) {
            throw new OssException(
                "E20: Logical bucket '" + config.logicalBucket() + "' in tenant '" + config.tenantId()
                    + "' already has an active migration decorator (" + existing.config().oldProfileName()
                    + " -> " + existing.config().newProfileName()
                    + "); retire the current decorator before opening another migration"
            );
        }
        ObjectStoragePort oldPort = profileRegistry.portForProfileAndBucket(
            config.tenantId(),
            config.oldProfileName(),
            config.physicalBucket()
        );
        ObjectStoragePort newPort = profileRegistry.portForProfileAndBucket(
            config.tenantId(),
            config.newProfileName(),
            config.physicalBucket()
        );
        MigratingObjectStorage decorator = new MigratingObjectStorage(
            config,
            oldPort,
            newPort,
            journal,
            telemetry,
            rcloneBridge,
            clock
        );
        decorators.put(key, decorator);
        return decorator;
    }

    public Optional<MigratingObjectStorage> findActiveDecorator(String tenantId, String logicalBucket) {
        if (tenantId == null || logicalBucket == null) {
            return Optional.empty();
        }
        MigratingObjectStorage dec = decorators.get(compositeKey(tenantId, logicalBucket));
        if (dec != null && dec.currentState().isDecoratorActive()) {
            return Optional.of(dec);
        }
        return Optional.empty();
    }

    /**
     * Updates the single {@code direction = forward | rollback} setting on an existing migration (or raises E22 if
     * the decorator was already retired after the observation window).
     */
    public synchronized StorageMigrationJournal.BucketRuntimeRecord setDirection(
        String tenantId,
        String logicalBucket,
        MigrationDirection direction
    ) {
        String key = compositeKey(tenantId, logicalBucket);
        Optional<StorageMigrationJournal.BucketRuntimeRecord> runtimeOpt =
            journal.findBucketRuntime(tenantId.trim(), logicalBucket.trim().toLowerCase(Locale.ROOT));
        if (runtimeOpt.isPresent() && runtimeOpt.get().state() == MigrationState.COMPLETED) {
            if (direction == MigrationDirection.ROLLBACK) {
                throw new OssException(
                    "E22: Migration for bucket '" + logicalBucket
                        + "' is already COMPLETED and its decorator was removed after the observation window; "
                        + "start a new verified reverse migration instead of single-setting rollback"
                );
            }
            return runtimeOpt.get();
        }
        MigratingObjectStorage dec = decorators.get(key);
        if (dec == null) {
            throw new OssException(
                "No active migration decorator found for bucket '" + logicalBucket + "' in tenant '" + tenantId + "'"
            );
        }
        return dec.setDirection(direction);
    }

    /**
     * Completes the observation window and removes the decorator so subsequent calls to {@code StorageBindingRegistry}
     * return the {@code newProfile} adapter directly (v_sketch §12.2.7).
     */
    public synchronized StorageMigrationJournal.BucketRuntimeRecord retireDecoratorAfterObservation(
        String tenantId,
        String logicalBucket,
        long remainingOldProfileDbReferences
    ) {
        String key = compositeKey(tenantId, logicalBucket);
        MigratingObjectStorage dec = decorators.get(key);
        if (dec == null) {
            throw new OssException(
                "No active migration decorator found for bucket '" + logicalBucket + "' in tenant '" + tenantId + "'"
            );
        }
        StorageMigrationJournal.BucketRuntimeRecord completed =
            dec.completeAfterObservation(remainingOldProfileDbReferences);
        decorators.remove(key);
        return completed;
    }

    private static String compositeKey(String tenantId, String logicalBucket) {
        return tenantId.trim() + ":" + logicalBucket.trim().toLowerCase(Locale.ROOT);
    }
}
