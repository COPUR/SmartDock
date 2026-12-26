@UC-SMD-03 @SMD-F12
Feature: Task VO response boundaries and read-only query transactions
  As a security administrator and platform operator
  I want task endpoints to return dedicated TaskVo DTOs and query services to execute inside read-only transactions
  So that internal persistence columns never leak over HTTP APIs and read workloads avoid unnecessary write locks

  @planned
  Scenario: Task detail and paginated list endpoints serialize typed TaskVo payloads without internal persistence fields
    Given persisted task records contain both documented public attributes and internal persistence-only entity columns
    When an authorized client requests a single task detail and a paginated task list from "TaskController"
    Then both endpoints return typed "TaskVo" JSON responses containing all documented public task fields
    And internal persistence-only entity attributes are absent from the serialized JSON payload

  @planned
  Scenario: Task, assistant, and system query methods execute inside read-only database transactions
    Given read operations across task, assistant, and system query services are annotated with "@Transactional(readOnly = true)"
    When a client executes a read-only task or assistant query
    Then Spring binds a read-only transaction context for the duration of the query without dirty-checking flush overhead

  @planned
  Scenario: Architectural contract test fails if a controller exposes a persistence entity or a query method omits readOnly
    Given architectural reflection rules guard controller response types and query service transaction metadata
    When a controller endpoint returns a "@TableName" persistence entity directly or a query method drops "readOnly = true"
    Then the architectural contract test suite fails with a non-zero status naming the violating method
