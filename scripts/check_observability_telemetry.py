"""SmartDock structured observability and AI model telemetry gate (SMD-6 / SMD-33).

Verifies:
1. Structured JSON logging (Logback JsonEncoder) correlated with traceId and spanId.
2. OpenTelemetry Spring Boot starter BOM and dependency wiring.
3. Twelve-Factor OTel properties and Micrometer P95/P99 latency histograms across
   HTTP endpoints (http.server.requests) and per AI model call (smartdock.ai.model.call.duration).
4. TraceIdFilter traceId + spanId MDC/header correlation.
5. AiModelCallTelemetry service and AiChatClientFactory wiring.
"""

from __future__ import annotations

import argparse
import pathlib
import sys

REQUIRED_FILE_TOKENS: dict[str, tuple[str, ...]] = {
    "backend/pom.xml": (
        "opentelemetry-instrumentation-bom",
        "opentelemetry-instrumentation.version",
    ),
    "backend/ruoyi-admin/pom.xml": (
        "opentelemetry-spring-boot-starter",
        "micrometer-registry-prometheus",
    ),
    "backend/ruoyi-admin/src/main/resources/application.yml": (
        "http.server.requests",
        "smartdock.ai.model.call.duration",
        "0.95",
        "0.99",
        "OTEL_SDK_DISABLED",
        "OTEL_SERVICE_NAME",
        "OTEL_EXPORTER_OTLP_ENDPOINT",
        "OTEL_TRACES_EXPORTER",
        "OTEL_METRICS_EXPORTER",
    ),
    "backend/ruoyi-admin/src/main/resources/logback-plus.xml": (
        "ch.qos.logback.classic.encoder.JsonEncoder",
        "traceId",
        "spanId",
        "sys-structured.jsonl",
    ),
    "backend/ruoyi-common/ruoyi-common-web/src/main/java/org/dromara/common/web/filter/TraceIdFilter.java": (
        "X-Trace-Id",
        "X-Span-Id",
        "SPAN_MDC_KEY",
        "spanId",
    ),
    "backend/ruoyi-modules/ruoyi-ai-billing/src/main/java/com/smartdock/aibilling/service/AiModelCallTelemetry.java": (
        "smartdock.ai.model.call.duration",
        "smartdock.ai.model.call.total",
        "publishPercentileHistogram",
        "0.95",
        "0.99",
    ),
    "backend/ruoyi-modules/ruoyi-ai-billing/src/main/java/com/smartdock/service/support/AiChatClientFactory.java": (
        "AiModelCallTelemetry",
        "modelCallTelemetry.record",
    ),
    "features/backlog/smd_6.feature": (
        "@SMD-6",
        "@SMD-33",
        "JsonEncoder",
        "opentelemetry-spring-boot-starter",
    ),
}


def run_observability_checks(repo_root: pathlib.Path) -> list[str]:
    """Validate structured logging, OpenTelemetry starter, and P95/P99 latency metrics."""
    violations: list[str] = []
    for rel_path, tokens in REQUIRED_FILE_TOKENS.items():
        target = repo_root / rel_path
        if not target.is_file():
            violations.append(f"missing required file: {rel_path}")
            continue
        content = target.read_text(encoding="utf-8")
        for token in tokens:
            if token not in content:
                violations.append(f"{rel_path}: missing required token {token!r}")
    return violations


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(description="SmartDock observability & AI telemetry gate (SMD-6)")
    parser.add_argument("--repo-root", default=str(pathlib.Path(__file__).resolve().parents[1]))
    args = parser.parse_args(argv)
    violations = run_observability_checks(pathlib.Path(args.repo_root).resolve())
    if violations:
        for item in violations:
            print(f"OBSERVABILITY_TELEMETRY_FAIL: {item}", file=sys.stderr)
        return 1
    print(f"OBSERVABILITY_TELEMETRY_OK checked_files={len(REQUIRED_FILE_TOKENS)}")
    return 0


if __name__ == "__main__":  # pragma: no cover
    raise SystemExit(main())
