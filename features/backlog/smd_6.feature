@SMD-6 @UC-SMD-BACKLOG @SMD-FS-BACKLOG @SMD-F-6 @SMD-33 @kaneo-backlog
Feature: Structured Observability and AI Model Call Telemetry
  As a SmartDock platform operator
  I want structured JSON logs correlated with trace and span identifiers, OpenTelemetry Spring Boot starter wiring,
  and P95/P99 latency histograms across HTTP endpoints and per AI model call
  So that I have end-to-end distributed trace correlation and tail-latency visibility across APIs and model invocations

  @happy @logging
  Scenario: Structured JSON log output correlates traceId and spanId across HTTP requests
    Given "backend/ruoyi-admin/src/main/resources/logback-plus.xml" configures Logback "JsonEncoder"
    And "TraceIdFilter" populates and cleans both "traceId" and "spanId" in SLF4J MDC and response headers
    When an HTTP request enters the backend without upstream trace headers
    Then the filter generates a 32-char hex "traceId" and a 16-char hex "spanId", sets "X-Trace-Id" and "X-Span-Id" headers,
    And structured JSON log records include both "traceId" and "spanId" in the MDC payload

  @happy @opentelemetry
  Scenario: OpenTelemetry Spring Boot starter is wired with Twelve-Factor configuration
    Given "backend/pom.xml" manages "opentelemetry-instrumentation-bom" and "backend/ruoyi-admin/pom.xml" includes "opentelemetry-spring-boot-starter"
    When the observability telemetry gate inspects "backend/ruoyi-admin/src/main/resources/application.yml"
    Then Twelve-Factor "otel.*" properties bind "OTEL_SDK_DISABLED", "OTEL_SERVICE_NAME", "OTEL_EXPORTER_OTLP_ENDPOINT", "OTEL_TRACES_EXPORTER", and "OTEL_METRICS_EXPORTER"
    And local defaults remain safe and non-blocking when no collector is running

  @happy @metrics
  Scenario: P95 and P99 latency histograms are exposed for HTTP endpoints and per AI model call
    Given "management.metrics.distribution" enables percentile histograms and 0.95/0.99 percentiles for "http.server.requests" and "smartdock.ai.model.call.duration"
    When "AiModelCallTelemetry" records latency samples per provider, model, caller, and outcome
    Then Micrometer publishes "smartdock.ai.model.call.duration" with P95 and P99 percentiles and "smartdock.ai.model.call.total" counters
    And "AiChatClientFactory" records both successful and failed model invocations

  @negative @fail-closed
  Scenario: Observability telemetry gate rejects missing JSON logging, OpenTelemetry starter, or P95/P99 histogram configuration
    Given the CI observability telemetry gate validates logging, OpenTelemetry starter, trace/span correlation, and latency histograms
    When a candidate change removes "JsonEncoder", drops "opentelemetry-spring-boot-starter", omits "0.95"/"0.99" percentiles, or drops "spanId" correlation
    Then the observability telemetry gate exits non-zero and reports every missing requirement

  @idempotency
  Scenario: Re-running the observability telemetry gate is deterministic and side-effect free
    Given the repository satisfies all structured observability and AI model telemetry requirements
    When the observability telemetry gate runs repeatedly against the same repository tree
    Then every run returns an identical zero-violation report without mutating repository state
