@UC-SMD-04 @SMD-F06
Feature: Single command executing all backend test tags and frontend tests
  As a contributor and maintainer
  I want one deterministic cross-platform command to execute every backend JUnit tag and the full frontend Vitest suite
  So that regressions outside the default local subset are caught before code reaches a pull request

  @planned
  Scenario: Unified verification command executes offline backend test tags and frozen-lockfile frontend tests
    Given PostgreSQL and Redis services are not running in the local verification environment
    When a contributor runs the unified verification command in default mode
    Then frontend dependencies install cleanly using the committed lockfile in frozen-lockfile mode
    And backend JUnit suites tagged "local", "dev", and "p0probe" plus all frontend Vitest test files execute with zero skipped or deleted tests

  @planned
  Scenario: Unified verification command automatically enables realdb and redteam suites when database and cache are reachable
    Given reachable PostgreSQL and Redis instances are available to the test runner
    When a contributor runs the unified verification command
    Then the runner automatically includes the "realdb" and "redteam" backend test tags alongside "local", "dev", "p0probe", and frontend Vitest suites
    And prints an aggregated pass and fail summary across all executed suites

  @planned
  Scenario: Explicit require-db mode aborts immediately when PostgreSQL or Redis is unavailable
    Given PostgreSQL or Redis is unreachable from the test environment
    When the unified verification command is invoked with explicit "require-db" enforcement enabled
    Then the command exits non-zero immediately without silently omitting "realdb" or "redteam" suites
    And emits an actionable diagnostic naming the unreachable data store
