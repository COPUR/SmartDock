package org.dromara.common.oss.migration;

import java.time.Duration;
import java.time.Instant;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.locks.ReentrantLock;
import java.util.function.Supplier;

/**
 * Thread-safe journal store enforcing monotonic per-key generations, delete tombstones, operation-id
 * idempotency, exponential-backoff repair scheduling, and keyset checkpoints (v_sketch §12.2 / SMD-52).
 */
public class InMemoryStorageMigrationJournal implements StorageMigrationJournal {

    public static final Duration BASE_REPAIR_BACKOFF = Duration.ofSeconds(5);
    public static final Duration MAX_REPAIR_BACKOFF = Duration.ofMinutes(15);

    private final Map<String, BucketRuntimeRecord> bucketRuntimes = new ConcurrentHashMap<>();
    private final Map<String, OperationRecord> operations = new ConcurrentHashMap<>();
    private final Map<String, AtomicLong> generationCounters = new ConcurrentHashMap<>();
    private final Map<String, ObjectGenerationRecord> generations = new ConcurrentHashMap<>();
    private final Map<Long, RepairRecord> repairs = new ConcurrentHashMap<>();
    private final Map<String, ReentrantLock> keyLocks = new ConcurrentHashMap<>();
    private final AtomicLong repairIdSeq = new AtomicLong(1L);

    @Override
    public <T> T withKeyLock(String tenantId, String logicalBucket, String objectKey, Supplier<T> action) {
        ReentrantLock lock = keyLocks.computeIfAbsent(
            objectCompositeKey(tenantId, logicalBucket, objectKey),
            ignored -> new ReentrantLock()
        );
        lock.lock();
        try {
            return action.get();
        } finally {
            lock.unlock();
        }
    }

    @Override
    public BucketRuntimeRecord saveBucketRuntime(BucketRuntimeRecord record) {
        Objects.requireNonNull(record, "BucketRuntimeRecord must not be null");
        bucketRuntimes.put(bucketCompositeKey(record.tenantId(), record.logicalBucket()), record);
        return record;
    }

    @Override
    public Optional<BucketRuntimeRecord> findBucketRuntime(String tenantId, String logicalBucket) {
        return Optional.ofNullable(bucketRuntimes.get(bucketCompositeKey(tenantId, logicalBucket)));
    }

    @Override
    public Optional<OperationRecord> findOperation(String tenantId, String logicalBucket, String operationId) {
        if (operationId == null || operationId.isBlank()) {
            return Optional.empty();
        }
        return Optional.ofNullable(operations.get(operationCompositeKey(tenantId, logicalBucket, operationId)));
    }

    @Override
    public void saveOperation(OperationRecord record) {
        Objects.requireNonNull(record, "OperationRecord must not be null");
        operations.put(operationCompositeKey(record.tenantId(), record.logicalBucket(), record.operationId()), record);
    }

    @Override
    public long nextGeneration(String tenantId, String logicalBucket, String objectKey) {
        String key = objectCompositeKey(tenantId, logicalBucket, objectKey);
        return generationCounters.computeIfAbsent(key, ignored -> new AtomicLong(0L)).incrementAndGet();
    }

    @Override
    public Optional<ObjectGenerationRecord> findGeneration(String tenantId, String logicalBucket, String objectKey) {
        return Optional.ofNullable(generations.get(objectCompositeKey(tenantId, logicalBucket, objectKey)));
    }

    @Override
    public synchronized boolean saveGenerationIfNotStale(ObjectGenerationRecord record) {
        Objects.requireNonNull(record, "ObjectGenerationRecord must not be null");
        String key = objectCompositeKey(record.tenantId(), record.logicalBucket(), record.objectKey());
        ObjectGenerationRecord existing = generations.get(key);
        if (existing != null && record.generation() < existing.generation()) {
            return false;
        }
        generations.put(key, record);
        generationCounters.computeIfAbsent(key, ignored -> new AtomicLong(0L))
            .updateAndGet(cur -> Math.max(cur, record.generation()));
        return true;
    }

    @Override
    public List<ObjectGenerationRecord> listGenerations(String tenantId, String logicalBucket) {
        String prefix = bucketCompositeKey(tenantId, logicalBucket) + ":";
        return generations.entrySet().stream()
            .filter(e -> e.getKey().startsWith(prefix))
            .map(Map.Entry::getValue)
            .sorted(Comparator.comparing(ObjectGenerationRecord::objectKey))
            .toList();
    }

    @Override
    public synchronized RepairRecord enqueueRepair(
        String tenantId,
        String logicalBucket,
        String objectKey,
        OperationType operationType,
        long generation,
        String targetSide,
        String sha256Hex,
        Instant now,
        String errorDetail
    ) {
        // Coalesce pending repair for the same (tenant, bucket, key, targetSide) if older or equal generation
        for (RepairRecord existing : repairs.values()) {
            if (existing.status() == RepairStatus.PENDING
                && existing.tenantId().equals(tenantId)
                && existing.logicalBucket().equals(logicalBucket)
                && existing.objectKey().equals(objectKey)
                && existing.targetSide().equals(targetSide)) {
                if (generation < existing.generation()) {
                    return existing;
                }
                RepairRecord updated = new RepairRecord(
                    existing.repairId(),
                    tenantId,
                    logicalBucket,
                    objectKey,
                    operationType,
                    generation,
                    targetSide,
                    sha256Hex,
                    existing.attempts(),
                    now,
                    existing.createdAt(),
                    errorDetail,
                    RepairStatus.PENDING
                );
                repairs.put(existing.repairId(), updated);
                return updated;
            }
        }
        long id = repairIdSeq.getAndIncrement();
        RepairRecord created = new RepairRecord(
            id,
            tenantId,
            logicalBucket,
            objectKey,
            operationType,
            generation,
            targetSide,
            sha256Hex,
            1,
            now.plus(BASE_REPAIR_BACKOFF),
            now,
            errorDetail,
            RepairStatus.PENDING
        );
        repairs.put(id, created);
        return created;
    }

    @Override
    public List<RepairRecord> listPendingRepairs(String tenantId, String logicalBucket) {
        return repairs.values().stream()
            .filter(r -> r.status() == RepairStatus.PENDING
                && r.tenantId().equals(tenantId)
                && r.logicalBucket().equals(logicalBucket))
            .sorted(Comparator.comparingLong(RepairRecord::repairId))
            .toList();
    }

    @Override
    public List<RepairRecord> listDueRepairs(String tenantId, String logicalBucket, Instant now) {
        return listPendingRepairs(tenantId, logicalBucket).stream()
            .filter(r -> !r.nextAttemptAt().isAfter(now))
            .toList();
    }

    @Override
    public synchronized void markRepairCompleted(long repairId) {
        RepairRecord existing = repairs.get(repairId);
        if (existing != null) {
            repairs.put(repairId, new RepairRecord(
                existing.repairId(),
                existing.tenantId(),
                existing.logicalBucket(),
                existing.objectKey(),
                existing.operationType(),
                existing.generation(),
                existing.targetSide(),
                existing.sha256Hex(),
                existing.attempts(),
                existing.nextAttemptAt(),
                existing.createdAt(),
                existing.lastError(),
                RepairStatus.COMPLETED
            ));
        }
    }

    @Override
    public synchronized RepairRecord recordRepairFailure(long repairId, Instant now, String errorDetail) {
        RepairRecord existing = repairs.get(repairId);
        if (existing == null) {
            throw new IllegalArgumentException("Unknown repairId: " + repairId);
        }
        int nextAttempts = existing.attempts() + 1;
        Duration backoff = computeBackoff(nextAttempts);
        RepairRecord updated = new RepairRecord(
            existing.repairId(),
            existing.tenantId(),
            existing.logicalBucket(),
            existing.objectKey(),
            existing.operationType(),
            existing.generation(),
            existing.targetSide(),
            existing.sha256Hex(),
            nextAttempts,
            now.plus(backoff),
            existing.createdAt(),
            errorDetail,
            RepairStatus.PENDING
        );
        repairs.put(repairId, updated);
        return updated;
    }

    @Override
    public synchronized void updateBackfillCheckpoint(
        String tenantId,
        String logicalBucket,
        String checkpointKey,
        Instant now
    ) {
        String key = bucketCompositeKey(tenantId, logicalBucket);
        BucketRuntimeRecord cur = bucketRuntimes.get(key);
        if (cur != null) {
            bucketRuntimes.put(key, new BucketRuntimeRecord(
                cur.tenantId(),
                cur.logicalBucket(),
                cur.oldProfileName(),
                cur.newProfileName(),
                cur.state(),
                cur.direction(),
                cur.epoch(),
                checkpointKey,
                cur.cutoverAt(),
                cur.observationEndsAt(),
                now
            ));
        }
    }

    public static Duration computeBackoff(int attempts) {
        int shift = Math.max(0, Math.min(attempts - 1, 10));
        long seconds = BASE_REPAIR_BACKOFF.toSeconds() * (1L << shift);
        Duration candidate = Duration.ofSeconds(seconds);
        return candidate.compareTo(MAX_REPAIR_BACKOFF) > 0 ? MAX_REPAIR_BACKOFF : candidate;
    }

    private static String bucketCompositeKey(String tenantId, String logicalBucket) {
        return tenantId.trim() + ":" + logicalBucket.trim();
    }

    private static String objectCompositeKey(String tenantId, String logicalBucket, String objectKey) {
        return bucketCompositeKey(tenantId, logicalBucket) + ":" + objectKey;
    }

    private static String operationCompositeKey(String tenantId, String logicalBucket, String operationId) {
        return bucketCompositeKey(tenantId, logicalBucket) + "#" + operationId.trim();
    }
}
