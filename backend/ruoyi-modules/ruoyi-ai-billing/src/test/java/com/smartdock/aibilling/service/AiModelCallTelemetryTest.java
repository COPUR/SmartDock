package com.smartdock.aibilling.service;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.LoggerContext;
import ch.qos.logback.classic.encoder.JsonEncoder;
import ch.qos.logback.classic.spi.LoggingEvent;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import jakarta.servlet.FilterChain;
import org.dromara.common.web.filter.TraceIdFilter;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.slf4j.MDC;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import java.nio.charset.StandardCharsets;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * SMD-6 / SMD-33 RED-first unit tests for structured JSON log correlation (traceId + spanId)
 * and per-AI-model-call P95/P99 latency histogram telemetry.
 */
@Tag("local")
class AiModelCallTelemetryTest {

    private static final ObjectMapper MAPPER = new ObjectMapper();

    @Test
    void recordsPerModelLatencyPercentilesAndCountersForSuccessAndError() {
        MeterRegistry registry = new SimpleMeterRegistry();
        AiModelCallTelemetry telemetry = new AiModelCallTelemetry(registry);

        for (long ms : new long[]{40L, 60L, 80L, 120L, 250L, 500L}) {
            telemetry.record("openai", "gpt-4o-mini", "AI_CALL", ms, true);
        }
        telemetry.record("openai", "gpt-4o-mini", "AI_CALL", 900L, false);

        Timer okTimer = registry.find(AiModelCallTelemetry.METRIC_DURATION)
            .tag("provider", "openai")
            .tag("model", "gpt-4o-mini")
            .tag("caller", "AI_CALL")
            .tag("outcome", "success")
            .timer();
        assertNotNull(okTimer, "Expected success timer to be registered");
        assertEquals(6L, okTimer.count());

        AiModelCallTelemetry.LatencySnapshot snap =
            telemetry.snapshotPercentiles("openai", "gpt-4o-mini", "AI_CALL", "success");
        assertEquals(6L, snap.count());
        assertTrue(snap.p50Ms() > 0.0, "Expected positive P50");
        assertTrue(snap.p95Ms() >= snap.p50Ms(), "Expected P95 >= P50");
        assertTrue(snap.p99Ms() >= snap.p95Ms(), "Expected P99 >= P95");

        Counter okCounter = registry.find(AiModelCallTelemetry.METRIC_TOTAL)
            .tag("provider", "openai")
            .tag("model", "gpt-4o-mini")
            .tag("caller", "AI_CALL")
            .tag("outcome", "success")
            .counter();
        assertNotNull(okCounter);
        assertEquals(6.0, okCounter.count());

        Counter errCounter = registry.find(AiModelCallTelemetry.METRIC_TOTAL)
            .tag("provider", "openai")
            .tag("model", "gpt-4o-mini")
            .tag("caller", "AI_CALL")
            .tag("outcome", "error")
            .counter();
        assertNotNull(errCounter);
        assertEquals(1.0, errCounter.count());
    }

    @Test
    void sanitizesNullOrBlankTagsAndClampsNegativeDuration() {
        MeterRegistry registry = new SimpleMeterRegistry();
        AiModelCallTelemetry telemetry = new AiModelCallTelemetry(registry);

        telemetry.record(null, "  ", "", -25L, true);

        AiModelCallTelemetry.LatencySnapshot snap =
            telemetry.snapshotPercentiles("unknown", "unknown", "unknown", "success");
        assertEquals(1L, snap.count());
        assertTrue(snap.p95Ms() >= 0.0);

        AiModelCallTelemetry.LatencySnapshot missing =
            telemetry.snapshotPercentiles("missing", "none", "none", "success");
        assertEquals(0L, missing.count());
        assertEquals(0.0, missing.p95Ms());
        assertEquals(0.0, missing.p99Ms());
    }

    @Test
    void traceIdFilterCorrelatesTraceIdAndSpanIdInMdcHeadersAndJsonLogs() throws Exception {
        TraceIdFilter filter = new TraceIdFilter();
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/test");
        MockHttpServletResponse response = new MockHttpServletResponse();

        AtomicReference<String> observedTraceId = new AtomicReference<>();
        AtomicReference<String> observedSpanId = new AtomicReference<>();
        AtomicReference<String> encodedJsonLine = new AtomicReference<>();

        FilterChain chain = (req, res) -> {
            observedTraceId.set(MDC.get(TraceIdFilter.MDC_KEY));
            observedSpanId.set(MDC.get(TraceIdFilter.SPAN_MDC_KEY));

            LoggerContext ctx = new LoggerContext();
            ctx.setMDCAdapter(MDC.getMDCAdapter());
            JsonEncoder encoder = new JsonEncoder();
            encoder.setContext(ctx);
            encoder.start();
            Logger logger = ctx.getLogger("com.smartdock.observability.test");
            LoggingEvent event = new LoggingEvent("fqcn", logger, Level.INFO, "structured log test", null, null);
            encodedJsonLine.set(new String(encoder.encode(event), StandardCharsets.UTF_8));
            encoder.stop();
        };

        filter.doFilter(request, response, chain);

        assertNotNull(observedTraceId.get());
        assertEquals(32, observedTraceId.get().length());
        assertNotNull(observedSpanId.get());
        assertEquals(16, observedSpanId.get().length());
        assertEquals(observedTraceId.get(), response.getHeader(TraceIdFilter.TRACE_ID_HEADER));
        assertEquals(observedSpanId.get(), response.getHeader(TraceIdFilter.SPAN_ID_HEADER));
        assertNull(MDC.get(TraceIdFilter.MDC_KEY), "traceId must be cleared after request");
        assertNull(MDC.get(TraceIdFilter.SPAN_MDC_KEY), "spanId must be cleared after request");

        JsonNode root = MAPPER.readTree(encodedJsonLine.get());
        assertEquals("INFO", root.path("level").asText());
        assertEquals("structured log test", root.path("message").asText());
        assertEquals(observedTraceId.get(), root.path("mdc").path("traceId").asText());
        assertEquals(observedSpanId.get(), root.path("mdc").path("spanId").asText());
        assertFalse(root.path("timestamp").asText().isBlank());
    }
}
