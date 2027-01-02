package org.dromara.common.oss.migration;

import java.util.Locale;
import java.util.Objects;

/**
 * Declarative per-bucket migration settings under {@code smartdock.storage.bindings.<bucket>.migration}
 * (v_sketch §12.2 / SMD-52).
 */
public record BucketMigrationConfig(
    String tenantId,
    String logicalBucket,
    String oldProfileName,
    String newProfileName,
    String physicalBucket,
    MigrationDirection direction,
    SecondaryFailurePolicy secondaryFailurePolicy,
    boolean copyOnRead,
    BackfillCopierMode backfillCopier,
    int observationDays
) {

    public static final int MIN_OBSERVATION_DAYS = 7;

    public BucketMigrationConfig {
        if (tenantId == null || tenantId.isBlank()) {
            throw new IllegalArgumentException("BucketMigrationConfig tenantId must not be blank");
        }
        if (logicalBucket == null || logicalBucket.isBlank()) {
            throw new IllegalArgumentException("BucketMigrationConfig logicalBucket must not be blank");
        }
        if (oldProfileName == null || oldProfileName.isBlank()) {
            throw new IllegalArgumentException("BucketMigrationConfig oldProfileName must not be blank");
        }
        if (newProfileName == null || newProfileName.isBlank()) {
            throw new IllegalArgumentException("BucketMigrationConfig newProfileName must not be blank");
        }
        if (oldProfileName.trim().equals(newProfileName.trim())) {
            throw new IllegalArgumentException(
                "BucketMigrationConfig oldProfileName and newProfileName must be distinct ('" + oldProfileName + "')"
            );
        }
        if (physicalBucket == null || physicalBucket.isBlank()) {
            throw new IllegalArgumentException("BucketMigrationConfig physicalBucket must not be blank");
        }
        if (observationDays < MIN_OBSERVATION_DAYS) {
            throw new IllegalArgumentException(
                "Observation window must be at least " + MIN_OBSERVATION_DAYS + " days (got " + observationDays + ")"
            );
        }
        tenantId = tenantId.trim();
        logicalBucket = logicalBucket.trim().toLowerCase(Locale.ROOT);
        oldProfileName = oldProfileName.trim();
        newProfileName = newProfileName.trim();
        physicalBucket = physicalBucket.trim();
        direction = Objects.requireNonNullElse(direction, MigrationDirection.FORWARD);
        secondaryFailurePolicy = Objects.requireNonNullElse(
            secondaryFailurePolicy,
            SecondaryFailurePolicy.fromConfigValue(null, logicalBucket)
        );
        backfillCopier = Objects.requireNonNullElse(backfillCopier, BackfillCopierMode.INTERNAL);
    }

    public BucketMigrationConfig withDirection(MigrationDirection nextDirection) {
        return new BucketMigrationConfig(
            tenantId,
            logicalBucket,
            oldProfileName,
            newProfileName,
            physicalBucket,
            Objects.requireNonNull(nextDirection, "nextDirection must not be null"),
            secondaryFailurePolicy,
            copyOnRead,
            backfillCopier,
            observationDays
        );
    }
}
