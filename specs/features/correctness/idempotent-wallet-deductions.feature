@UC-SMD-02 @SMD-F15
Feature: Required idempotency key for manual wallet deductions
  As a finance administrator
  I want manual wallet deductions to require an explicit idempotency key enforced atomically with balance and ledger mutations
  So that double clicks or timed-out retries never double-charge a tenant wallet

  @planned
  Scenario: Duplicate manual wallet deduction retries with the same idempotency key deduct the balance once
    Given tenant wallet "tenant-100" holds an available balance of 200.00 credits
    When a finance administrator submits a manual deduction of 50.00 credits with "Idempotency-Key: wallet-deduct-0001" twice in succession
    Then the wallet balance decreases once to 150.00 credits with a single ledger entry persisted in the same transaction
    And the second submission replays the original deduction receipt verbatim

  @planned
  Scenario: Manual wallet deduction without an Idempotency-Key is rejected before touching wallet balances
    Given tenant wallet "tenant-100" holds an available balance of 200.00 credits
    When a client submits a manual wallet deduction of 50.00 credits with a missing or blank "Idempotency-Key"
    Then the endpoint rejects the request with HTTP status 400
    And the tenant wallet balance remains 200.00 credits with zero new ledger rows

  @planned
  Scenario: Reusing an Idempotency-Key with a different deduction payload returns HTTP 409 conflict
    Given "Idempotency-Key: wallet-deduct-0001" for tenant "tenant-100" is already committed for a 50.00 credit deduction
    When a client submits a manual deduction of 75.00 credits reusing "Idempotency-Key: wallet-deduct-0001" for tenant "tenant-100"
    Then the service rejects the conflicting payload with HTTP status 409
    And neither the wallet balance nor the stored ledger entry changes
