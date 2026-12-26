@UC-SMD-06 @SMD-F23
Feature: Core-journey Gherkin specifications, cumulative regression manifest, and scale test plan
  As an AI automation user and maintainer
  I want executable Gherkin specifications, a validated cumulative regression manifest, anonymous Apache-2.0 attribution, and enforceable scale budgets
  So that SmartDock's core customer journeys are verified end to end at functional and production-like volume levels

  @planned
  Scenario: Specification tree, cumulative regression manifest, and anonymous Apache-2.0 NOTICE validate cleanly
    Given all 24 Gherkin feature files trace to use cases "UC-SMD-01" through "UC-SMD-07" under "specs/features/"
    When the specification parser, regression manifest validator, and Apache-2.0 attribution check run
    Then every feature file parses cleanly and "specs/regression-manifest.yaml" contains zero broken repository path references
    And root "NOTICE" contains compliant Apache-2.0 modification attribution referring strictly to "owner" with zero personal names or local identifiers

  @planned
  Scenario: Executable core-journey BDD suite verifies approval before write, wallet deduction, automation run, and locale switching
    Given non-stubbed BDD step definitions wire against the upgraded Java 25, Spring Boot 4.2, Spring AI 2.1.1, PostgreSQL 18, Redis 8, and Vite 8 stack
    When the cumulative regression runner executes the core journeys for HITL approval before write, idempotent wallet deduction, provider-agnostic automation run, and "zh-CN", "en-US", and "tr-TR" locale switching
    Then every core-journey scenario exercises real application paths and passes 100 percent

  @planned
  Scenario: Smoke-load scale harness enforces per-endpoint query budgets and P95 and P99 latency thresholds
    Given the production-shaped dataset generator and load harness define SQL query-count and P95 and P99 latency budgets for core journeys
    When the smoke-load verification suite executes against the seeded stack
    Then every measured core endpoint stays within its maximum SQL query budget and P95 and P99 latency thresholds

  @planned
  Scenario: Verification gate fails on broken manifest links, pending no-op step definitions, or breached latency budgets
    Given strict completeness and scale budget enforcement are active in the verification gate
    When a feature file is missing from "specs/regression-manifest.yaml", binds to a no-op stub step, or exceeds its P99 latency budget
    Then the regression and scale verification gate exits non-zero and blocks release sign-off
