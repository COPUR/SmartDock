@UC-SMD-06 @SMD-F22
Feature: Provider-agnostic role routing and Anthropic Messages / Responses protocol adapters
  As an AI automation user and solution architect
  I want agent roles routed by externalized configuration across interchangeable Anthropic Messages and Responses protocol adapters
  So that customers can switch LLM vendors per role without code changes or hardcoded model names

  @planned
  Scenario: Logical agent role executes multi-turn tool calls and SSE streaming via the Anthropic Messages protocol adapter
    Given logical role "planner" is configured to route through the "anthropic-messages" protocol adapter using an externalized model identifier
    When an automation turn sends system instructions, multi-turn messages, a "tool_use" invocation, and a "tool_result" reply over SSE streaming
    Then the adapter translates canonical requests and streaming chunks cleanly while recording accurate input and output token usage

  @planned
  Scenario: Logical agent role executes function calling and streaming events via the Responses protocol adapter
    Given logical role "executor" is configured to route through the "responses" protocol adapter using an externalized model identifier
    When an automation turn sends structured input items, receives a "function_call" event, submits "function_call_output", and streams completion events
    Then the adapter completes the multi-step response cycle cleanly and reports normalized token usage and completion status

  @planned
  Scenario: Static check and runtime router reject hardcoded vendor model literals or unconfigured agent roles
    Given production source code must resolve models exclusively through role configuration for planner, executor, reviewer, summarizer, and fallback
    When a production class embeds a hardcoded vendor model string or an automation requests an unmapped role with no fallback configured
    Then the CI static provider-agnostic check fails on the hardcoded literal and runtime routing rejects the unconfigured role with a clear configuration error
