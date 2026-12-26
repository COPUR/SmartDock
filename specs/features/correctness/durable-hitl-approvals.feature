@UC-SMD-02 @SMD-F13
Feature: Durable human-in-the-loop pending approvals with explicit lifecycle states
  As a workspace user and finance administrator
  I want human-in-the-loop approval requests persisted durably in PostgreSQL across explicit lifecycle states
  So that pending sensitive tool approvals survive restarts, prevent conflicting decisions, and expire deterministically

  @planned
  Scenario: Pending human-in-the-loop approval survives a backend restart and resumes cleanly upon user approval
    Given an AI agent write tool has created a PostgreSQL-persisted approval record in state "PENDING"
    And the AgentScope 2.1 durable-execution evaluation ADR is recorded under "docs/decisions/"
    When the backend service restarts completely and the authorized user approves the pending card
    Then the approval record transitions deterministically through "APPROVED" to "EXECUTED"
    And the governed write workflow resumes without losing context or repeating approval prompts

  @planned
  Scenario: Stale pending approval transitions automatically to EXPIRED past its deadline
    Given a durable approval record has remained in state "PENDING" past its configured expiration timestamp
    When the scheduled expiry job runs and a client subsequently attempts to approve that card
    Then the approval record state is "EXPIRED"
    And the late approval attempt is rejected without invoking the underlying write tool

  @planned
  Scenario: Concurrent approve and reject decisions enforce optimistic locking and reject the conflicting transition
    Given durable approval record "appr-2026-0101" is currently in state "PENDING" at version 1
    When one session submits "APPROVED" and a concurrent session submits "REJECTED" against version 1
    Then exactly one state transition commits atomically in PostgreSQL
    And the losing concurrent request receives HTTP status 409 without mutating the committed state
