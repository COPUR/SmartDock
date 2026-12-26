@UC-SMD-02 @SMD-F16
Feature: Lossless transactional audit log persistence
  As a finance and security administrator
  I want audit records persisted atomically via a transactional outbox for committed actions and REQUIRES_NEW transactions for failed actions
  So that security denials and compliance events are never lost during rollbacks, thread-pool saturation, or worker crashes

  @planned
  Scenario: Committed business mutation writes an atomic audit outbox record that survives worker restart before relay
    Given a user executes a governed workspace mutation within a database transaction
    When the business transaction commits and the background worker restarts before relaying pending outbox rows
    Then the audit outbox entry remains durably persisted in PostgreSQL alongside the committed mutation
    And the restarted outbox relay delivers the audit record to the durable audit log store with zero lost events

  @planned
  Scenario: Unauthorized or rolled-back business operation still commits its failure audit event via REQUIRES_NEW
    Given a caller invokes a protected operation that throws an authorization denial or business exception causing outer transaction rollback
    When the outer business transaction rolls back completely
    Then the failure audit record still commits durably through an independent "REQUIRES_NEW" transaction

  @planned
  Scenario: Repeated audit sink delivery failures preserve the outbox entry with backoff and dead-letter visibility
    Given an uncommitted audit delivery encounters transient failures in the downstream audit log store
    When retry attempts reach the configured backoff limit
    Then the outbox record is retained with its failure count and dead-letter status visible to operators instead of being dropped
