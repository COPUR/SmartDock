@UC-SMD-05 @SMD-F19
Feature: Correlated JSON logs, OpenTelemetry traces, and P95/P99 model-call latency
  As a platform operator
  I want structured JSON logs correlated with OpenTelemetry trace identifiers and P95 and P99 latency histograms across HTTP endpoints, sandboxes, and AI model calls
  So that production incidents and tail-latency spikes can be diagnosed without exposing secrets or raw prompts

  @planned
  Scenario: Non-development profile emits newline-delimited JSON logs correlated with active OpenTelemetry spans
    Given the backend runs under a non-development profile with the OpenTelemetry Spring Boot starter enabled
    When an authenticated request invokes an assistant API endpoint propagating W3C trace headers
    Then every emitted log line parses as valid JSON containing "timestamp", "level", "service", "tenantId", "traceId", and "spanId"
    And the logged "traceId" and "spanId" match the exported OpenTelemetry trace spans

  @planned
  Scenario: Metrics endpoint exports P95 and P99 latency histograms for HTTP requests, sandboxes, and AI model invocations
    Given HTTP, sandbox, and AI model invocation observers are wired with percentile histograms
    When an agent workflow executes an HTTP request, a sandbox step, and a role-routed AI model call
    Then the telemetry endpoint exposes P95 and P99 latency metrics for HTTP endpoints, sandbox runs, and per-model calls tagged by logical role, provider, protocol adapter, and outcome

  @planned
  Scenario: Failed AI model call records error telemetry while redacting secrets and omitting raw prompt text
    Given an external AI model endpoint returns an upstream timeout or HTTP 503 failure
    When the model client logs the error and records failure latency metrics
    Then the JSON log entry and metric tags record the error outcome and trace correlation identifiers
    And bearer tokens, API keys, raw user prompts, and high-cardinality prompt substrings are excluded from logs and metric labels
