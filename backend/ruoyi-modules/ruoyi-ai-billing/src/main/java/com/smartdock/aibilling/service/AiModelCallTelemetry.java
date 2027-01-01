package com.smartdock.aibilling.service;

import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import io.micrometer.core.instrument.distribution.HistogramSnapshot;
import io.micrometer.core.instrument.distribution.ValueAtPercentile;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.util.concurrent.TimeUnit;

/**
 * AI 模型调用延迟与结果遥测（SMD-6 / SMD-33）。
 *
 * <p>按 {@code provider} / {@code model} / {@code caller} / {@code outcome} 维度记录 Micrometer
 * 直方图与 P50/P95/P99 分位指标，供 Actuator {@code /actuator/metrics} 与 Prometheus/OTLP 采集。</p>
 */
@Service
@RequiredArgsConstructor
public class AiModelCallTelemetry {

    public static final String METRIC_DURATION = "smartdock.ai.model.call.duration";
    public static final String METRIC_TOTAL = "smartdock.ai.model.call.total";
    private static final double[] PUBLISHED_PERCENTILES = {0.5, 0.95, 0.99};

    private final MeterRegistry meterRegistry;

    /**
     * 记录一次外部 AI 模型调用的耗时与成功/失败计数。
     */
    public void record(String provider, String model, String caller, long durationMs, boolean success) {
        String safeProvider = sanitizeTag(provider);
        String safeModel = sanitizeTag(model);
        String safeCaller = sanitizeTag(caller);
        String outcome = success ? "success" : "error";
        long safeDurationMs = Math.max(0L, durationMs);

        Timer timer = Timer.builder(METRIC_DURATION)
            .description("Latency distribution of external AI model calls")
            .publishPercentileHistogram(true)
            .publishPercentiles(PUBLISHED_PERCENTILES)
            .tag("provider", safeProvider)
            .tag("model", safeModel)
            .tag("caller", safeCaller)
            .tag("outcome", outcome)
            .register(meterRegistry);
        timer.record(Duration.ofMillis(safeDurationMs));

        Counter.builder(METRIC_TOTAL)
            .description("Total count of external AI model calls")
            .tag("provider", safeProvider)
            .tag("model", safeModel)
            .tag("caller", safeCaller)
            .tag("outcome", outcome)
            .register(meterRegistry)
            .increment();
    }

    /**
     * 读取指定模型维度的 P50/P95/P99 延迟快照（单位：毫秒）。
     */
    public LatencySnapshot snapshotPercentiles(String provider, String model, String caller, String outcome) {
        Timer timer = meterRegistry.find(METRIC_DURATION)
            .tag("provider", sanitizeTag(provider))
            .tag("model", sanitizeTag(model))
            .tag("caller", sanitizeTag(caller))
            .tag("outcome", sanitizeTag(outcome))
            .timer();
        if (timer == null) {
            return new LatencySnapshot(0L, 0.0, 0.0, 0.0);
        }
        HistogramSnapshot snapshot = timer.takeSnapshot();
        double p50 = 0.0;
        double p95 = 0.0;
        double p99 = 0.0;
        for (ValueAtPercentile vp : snapshot.percentileValues()) {
            double ms = vp.value(TimeUnit.MILLISECONDS);
            if (Math.abs(vp.percentile() - 0.5) < 0.001) {
                p50 = ms;
            } else if (Math.abs(vp.percentile() - 0.95) < 0.001) {
                p95 = ms;
            } else if (Math.abs(vp.percentile() - 0.99) < 0.001) {
                p99 = ms;
            }
        }
        return new LatencySnapshot(snapshot.count(), p50, p95, p99);
    }

    private static String sanitizeTag(String raw) {
        if (raw == null || raw.isBlank()) {
            return "unknown";
        }
        return raw.trim();
    }

    public record LatencySnapshot(long count, double p50Ms, double p95Ms, double p99Ms) {
    }
}
