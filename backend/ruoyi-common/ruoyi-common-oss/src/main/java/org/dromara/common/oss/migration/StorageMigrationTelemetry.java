package org.dromara.common.oss.migration;

import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;

import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.DoubleSupplier;

/**
 * Low-cardinality Micrometer metrics and Center-of-Excellence (CoE) threshold evaluator for per-bucket
 * temporary storage migration (v_sketch §10 &amp; §12.2 / SMD-52).
 *
 * <p>Labels are strictly bounded to {@code bucket}, {@code side}, {@code operation}, {@code result},
 * {@code source}, and {@code state} — never {@code tenantId} or {@code objectKey} — preventing cardinality blowup.</p>
 */
public class StorageMigrationTelemetry {

    public static final String METRIC_DUAL_WRITE_TOTAL = "storage_migration_dual_write_total";
    public static final String METRIC_SECONDARY_ERRORS_TOTAL = "storage_migration_secondary_errors_total";
    public static final String METRIC_REPAIR_PENDING = "storage_migration_repair_pending";
    public static final String METRIC_REPAIR_OLDEST_SECONDS = "storage_migration_repair_oldest_seconds";
    public static final String METRIC_READ_TOTAL = "storage_migration_read_total";
    public static final String METRIC_COPY_ON_READ_TOTAL = "storage_migration_copy_on_read_total";
    public static final String METRIC_BACKFILL_OBJECTS = "storage_migration_backfill_objects";
    public static final String METRIC_CHECKSUM_MISMATCH_TOTAL = "storage_migration_checksum_mismatch_total";
    public static final String METRIC_TOMBSTONES = "storage_migration_tombstones";
    public static final String METRIC_WRITE_LATENCY_SECONDS = "storage_migration_write_latency_seconds";

    // CoE thresholds (v_sketch §10)
    public static final double COE_MAX_SECONDARY_ERROR_RATE = 0.01;
    public static final long COE_MAX_PENDING_REPAIRS_AT_CUTOVER = 0L;
    public static final long COE_MAX_OLDEST_REPAIR_SECONDS = 30L * 60L;
    public static final double COE_MAX_DUAL_WRITE_P95_OVERHEAD_RATIO = 1.50;
    public static final long COE_MAX_TOMBSTONE_VIOLATIONS = 0L;
    public static final long COE_MAX_FINAL_SHA256_MISMATCHES = 0L;
    public static final double COE_MAX_POST_CUTOVER_FALLBACK_READ_RATE = 0.001;
    public static final long COE_MAX_SINGLE_SETTING_ROLLBACK_SECONDS = 60L;

    private final MeterRegistry meterRegistry;
    private final Map<String, AtomicLong> backfillCounters = new ConcurrentHashMap<>();
    private final Map<String, Boolean> registeredGauges = new ConcurrentHashMap<>();

    public StorageMigrationTelemetry() {
        this(new SimpleMeterRegistry());
    }

    public StorageMigrationTelemetry(MeterRegistry meterRegistry) {
        this.meterRegistry = Objects.requireNonNull(meterRegistry, "meterRegistry must not be null");
    }

    public MeterRegistry meterRegistry() {
        return meterRegistry;
    }

    public void registerBucketGauges(
        String logicalBucket,
        DoubleSupplier pendingRepairsSupplier,
        DoubleSupplier oldestRepairSecondsSupplier,
        DoubleSupplier tombstonesSupplier
    ) {
        String key = logicalBucket.trim();
        registeredGauges.computeIfAbsent(key, bucket -> {
            Gauge.builder(METRIC_REPAIR_PENDING, pendingRepairsSupplier, DoubleSupplier::getAsDouble)
                .tag("bucket", bucket)
                .register(meterRegistry);
            Gauge.builder(METRIC_REPAIR_OLDEST_SECONDS, oldestRepairSecondsSupplier, DoubleSupplier::getAsDouble)
                .tag("bucket", bucket)
                .register(meterRegistry);
            Gauge.builder(METRIC_TOMBSTONES, tombstonesSupplier, DoubleSupplier::getAsDouble)
                .tag("bucket", bucket)
                .register(meterRegistry);
            for (String state : List.of("copied", "skipped", "verified", "failed")) {
                AtomicLong holder = backfillStateCounter(bucket, state);
                Gauge.builder(METRIC_BACKFILL_OBJECTS, holder, AtomicLong::doubleValue)
                    .tag("bucket", bucket)
                    .tag("state", state)
                    .register(meterRegistry);
            }
            return Boolean.TRUE;
        });
    }

    public void recordDualWrite(String bucket, String side, String operation, String result) {
        Counter.builder(METRIC_DUAL_WRITE_TOTAL)
            .tag("bucket", bucket)
            .tag("side", side)
            .tag("operation", operation)
            .tag("result", result)
            .register(meterRegistry)
            .increment();
    }

    public void recordSecondaryError(String bucket) {
        Counter.builder(METRIC_SECONDARY_ERRORS_TOTAL)
            .tag("bucket", bucket)
            .register(meterRegistry)
            .increment();
    }

    public void recordRead(String bucket, String source) {
        Counter.builder(METRIC_READ_TOTAL)
            .tag("bucket", bucket)
            .tag("source", source)
            .register(meterRegistry)
            .increment();
    }

    public void recordCopyOnRead(String bucket, String result) {
        Counter.builder(METRIC_COPY_ON_READ_TOTAL)
            .tag("bucket", bucket)
            .tag("result", result)
            .register(meterRegistry)
            .increment();
    }

    public void incrementBackfillObjects(String bucket, String state, long delta) {
        backfillStateCounter(bucket, state).addAndGet(delta);
    }

    public void recordChecksumMismatch(String bucket) {
        Counter.builder(METRIC_CHECKSUM_MISMATCH_TOTAL)
            .tag("bucket", bucket)
            .register(meterRegistry)
            .increment();
    }

    public void recordWriteLatency(String bucket, Duration duration) {
        Timer.builder(METRIC_WRITE_LATENCY_SECONDS)
            .tag("bucket", bucket)
            .publishPercentileHistogram()
            .register(meterRegistry)
            .record(duration);
    }

    /**
     * Evaluates v_sketch §10 Center-of-Excellence (CoE) migration thresholds for cutover &amp; operational health.
     */
    public CoeEvaluation evaluateCoeThresholds(
        String bucket,
        long pendingRepairs,
        long oldestRepairAgeSeconds,
        long tombstoneViolations,
        long finalSha256Mismatches,
        long missingDbKeys
    ) {
        double secondaryWrites = counterCount(METRIC_DUAL_WRITE_TOTAL, "bucket", bucket, "side", "secondary");
        double secondaryErrors = counterCount(METRIC_SECONDARY_ERRORS_TOTAL, "bucket", bucket);
        double secondaryErrorRate = secondaryWrites <= 0.0 ? 0.0 : (secondaryErrors / secondaryWrites);

        double newReads = counterCount(METRIC_READ_TOTAL, "bucket", bucket, "source", "new");
        double fallbackReads = counterCount(METRIC_READ_TOTAL, "bucket", bucket, "source", "fallback");
        double totalFoundReads = newReads + fallbackReads;
        double fallbackReadRate = totalFoundReads <= 0.0 ? 0.0 : (fallbackReads / totalFoundReads);

        boolean secondaryRateOk = secondaryErrorRate < COE_MAX_SECONDARY_ERROR_RATE;
        boolean repairsZeroForCutover = pendingRepairs <= COE_MAX_PENDING_REPAIRS_AT_CUTOVER;
        boolean repairAgeOk = oldestRepairAgeSeconds <= COE_MAX_OLDEST_REPAIR_SECONDS;
        boolean tombstoneOk = tombstoneViolations <= COE_MAX_TOMBSTONE_VIOLATIONS;
        boolean checksumOk = finalSha256Mismatches <= COE_MAX_FINAL_SHA256_MISMATCHES;
        boolean dbKeysOk = missingDbKeys == 0L;

        boolean cutoverEligible = secondaryRateOk
            && repairsZeroForCutover
            && tombstoneOk
            && checksumOk
            && dbKeysOk;

        return new CoeEvaluation(
            cutoverEligible,
            secondaryErrorRate,
            pendingRepairs,
            oldestRepairAgeSeconds,
            repairAgeOk,
            tombstoneViolations,
            finalSha256Mismatches,
            missingDbKeys,
            fallbackReadRate,
            fallbackReadRate < COE_MAX_POST_CUTOVER_FALLBACK_READ_RATE
        );
    }

    private double counterCount(String name, String... tags) {
        return meterRegistry.find(name).tags(tags).counters().stream()
            .mapToDouble(Counter::count)
            .sum();
    }

    private AtomicLong backfillStateCounter(String bucket, String state) {
        return backfillCounters.computeIfAbsent(bucket + ":" + state, ignored -> new AtomicLong(0L));
    }

    public record CoeEvaluation(
        boolean cutoverEligible,
        double secondaryErrorRate,
        long pendingRepairs,
        long oldestRepairAgeSeconds,
        boolean repairAgeWithinTarget,
        long tombstoneViolations,
        long finalSha256Mismatches,
        long missingDbKeys,
        double fallbackReadRate,
        boolean postCutoverFallbackWithinTarget
    ) {
    }
}
