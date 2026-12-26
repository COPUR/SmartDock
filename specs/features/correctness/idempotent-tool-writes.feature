@UC-SMD-02 @SMD-F14
Feature: Transactional idempotency for approved tool writes
  As a workspace user and finance administrator
  I want approved AI tool writes recorded with a deterministic idempotency key inside the same database transaction
  So that network retries, worker restarts, or duplicate callbacks execute the write side effect at most once

  @planned
  Scenario: Sequential and concurrent replays of an approved tool write execute once and return the original result
    Given approval "appr-2026-0201" authorizes a write tool invocation whose normalized payload hashes to deterministic key "idem-tool-0201"
    When the approved tool write executes and three duplicate replay callbacks arrive sequentially and concurrently
    Then the domain write side effect and idempotency record commit together in a single PostgreSQL transaction exactly once
    And every duplicate replay returns the stored original serialized tool result verbatim

  @planned
  Scenario: Mid-write transaction failure rolls back both domain mutation and idempotency completion marker
    Given approval "appr-2026-0202" starts executing an approved write tool with key "idem-tool-0202"
    When a database error occurs mid-execution before transaction commit
    Then both the partial domain write and the idempotency completion record roll back atomically
    And a subsequent clean retry is able to execute the approved write cleanly once

  @planned
  Scenario: Replay sharing an idempotency key with a modified normalized tool payload is rejected
    Given completed idempotency key "idem-tool-0201" is already bound to its original normalized payload hash
    When a request replays key "idem-tool-0201" carrying an altered tool argument payload
    Then the execution service rejects the request with HTTP status 409
    And performs zero additional tool side effects
