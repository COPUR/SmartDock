package org.dromara.common.oss.migration;

import org.dromara.common.oss.port.StoredObject;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Supplier;

/**
 * Persistence contract for per-bucket migration state, monotonic object generations, delete tombstones,
 * idempotent operation records, repair queue with exponential backoff, and backfill keyset checkpoints
 * (v_sketch §12.2 / SMD-52; PostgreSQL DDL in {@code 20270102_storage_migration_port.sql}).
 */
public interface StorageMigrationJournal {

    enum OperationType {
        PUT,
        DELETE
    }

    enum OperationStatus {
        PENDING,
        APPLIED,
        REPAIR_QUEUED,
        INCOMPLETE,
        FAILED
    }

    enum RepairStatus {
        PENDING,
        COMPLETED
    }

    record BucketRuntimeRecord(
        String tenantId,
        String logicalBucket,
        String oldProfileName,
        String newProfileName,
        MigrationState state,
        MigrationDirection direction,
        long epoch,
        String backfillCheckpointKey,
        Instant cutoverAt,
        Instant observationEndsAt,
        Instant updatedAt
    ) {
    }

    record ObjectGenerationRecord(
        String tenantId,
        String logicalBucket,
        String objectKey,
        long generation,
        boolean tombstone,
        String sha256Hex,
        long contentLength,
        String contentType,
        Map<String, String> metadata,
        boolean presentOnOld,
        boolean presentOnNew,
        Instant updatedAt
    ) {
    }

    record OperationRecord(
        String tenantId,
        String logicalBucket,
        String operationId,
        String objectKey,
        OperationType operationType,
        long generation,
        String sha256Hex,
        long contentLength,
        String contentType,
        Map<String, String> metadata,
        OperationStatus status,
        StoredObject storedResult,
        String errorDetail,
        Instant createdAt
    ) {
    }

    record RepairRecord(
        long repairId,
        String tenantId,
        String logicalBucket,
        String objectKey,
        OperationType operationType,
        long generation,
        String targetSide,
        String sha256Hex,
        int attempts,
        Instant nextAttemptAt,
        Instant createdAt,
        String lastError,
        RepairStatus status
    ) {
    }

    /**
     * Executes {@code action} under a per-{@code (tenantId, logicalBucket, objectKey)} concurrency lock
     * (PostgreSQL advisory lock in DB-backed deployments; per-key mutex in memory).
     */
    <T> T withKeyLock(String tenantId, String logicalBucket, String objectKey, Supplier<T> action);

    BucketRuntimeRecord saveBucketRuntime(BucketRuntimeRecord record);

    Optional<BucketRuntimeRecord> findBucketRuntime(String tenantId, String logicalBucket);

    Optional<OperationRecord> findOperation(String tenantId, String logicalBucket, String operationId);

    void saveOperation(OperationRecord record);

    /**
     * Atomically allocates the next monotonic generation {@code >= 1} for {@code (tenantId, logicalBucket, objectKey)}.
     */
    long nextGeneration(String tenantId, String logicalBucket, String objectKey);

    Optional<ObjectGenerationRecord> findGeneration(String tenantId, String logicalBucket, String objectKey);

    /**
     * Saves {@code record} only when its {@code generation} is greater than or equal to the current persisted
     * generation (preventing stale retries/backfills from overwriting newer writes). Returns {@code true} if applied.
     */
    boolean saveGenerationIfNotStale(ObjectGenerationRecord record);

    List<ObjectGenerationRecord> listGenerations(String tenantId, String logicalBucket);

    RepairRecord enqueueRepair(
        String tenantId,
        String logicalBucket,
        String objectKey,
        OperationType operationType,
        long generation,
        String targetSide,
        String sha256Hex,
        Instant now,
        String errorDetail
    );

    List<RepairRecord> listPendingRepairs(String tenantId, String logicalBucket);

    List<RepairRecord> listDueRepairs(String tenantId, String logicalBucket, Instant now);

    void markRepairCompleted(long repairId);

    RepairRecord recordRepairFailure(long repairId, Instant now, String errorDetail);

    void updateBackfillCheckpoint(String tenantId, String logicalBucket, String checkpointKey, Instant now);
}
