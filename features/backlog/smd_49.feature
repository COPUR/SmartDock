@SMD-49 @UC-SMD-BACKLOG @SMD-FS-BACKLOG @SMD-F-49 @kaneo-backlog
Feature: Storage migration E — data migration tooling (rclone sync, verification, cutover, observation window, rollback)
  As a SmartDock platform operator
  I want auditable, fail-closed data migration tooling and a runbook covering initial and incremental rclone sync,
  short write freeze and final sync, five-fold verification, cutover of sys_oss_config and nginx /oss/ upstream with Redis cache clear,
  a read-only observation window on the source backend, and post-cutover rollback copying new target writes back to the source
  So that live object storage buckets can migrate from MinIO to SeaweedFS or any S3-compatible target with zero data loss and <= 15 minute rollback

  @happy @sync-and-verify
  Scenario: Initial sync, incremental sync, write freeze, final sync, and five-fold verification pass cleanly
    Given a SmartDock deployment with source object storage holding referenced "sys_oss" keys and a provisioned target bucket
    When the operator runs "initial-sync" and "incremental-sync" while writes remain open, enables the short write freeze ("smartdock.storage.write-freeze"), and runs "final-sync"
    And the operator executes "verify" checking "rclone check --checksum", object count and total byte parity, "sys_oss" database-to-bucket key reconciliation, sample SHA-256 comparison, and the six-step application smoke checklist
    Then every verification gate reports zero differences, zero missing "sys_oss" keys, matching SHA-256 digests, and a passing JSON verification evidence artifact

  @happy @cutover-and-observation
  Scenario: Cutover switches sys_oss_config endpoint and nginx /oss/ upstream, clears Redis OSS caches, and locks source read-only for the observation window
    Given a verified migration manifest with zero checksum differences and zero missing "sys_oss" keys
    When the operator runs "cutover" and "observation" for the target endpoint and upstream
    Then "sys_oss_config.endpoint" is updated to the target while preserving the public "/oss" URL prefix, Redis keys "global:sys_oss:default_config" and "global:sys_oss_config*" are cleared, and nginx "/oss/" proxies to the target upstream
    And the write freeze is released while the source bucket remains read-only throughout the observation window (>= 7 days)

  @happy @rollback-post-cutover-writes
  Scenario: Rollback within the observation window copies post-cutover target writes back to source, verifies checksums, and restores source routing
    Given cutover to the target backend completed and new objects were uploaded to the target during the observation window
    When the operator executes "rollback" under a short write freeze
    Then post-cutover objects on the target are copied back to the source via non-destructive "rclone copy --checksum" and verified via "rclone check --checksum"
    And "sys_oss_config.endpoint" and nginx "/oss/" upstream revert to the source backend, Redis OSS caches are cleared, and source data remains intact

  @negative @fail-closed
  Scenario: Checksum drift, missing sys_oss keys, unverified cutover, active write freeze on upload, or secret leakage fails closed
    Given a migration run with checksum mismatches, missing "sys_oss" target keys, missing verification manifest, invalid endpoint parameters, or an upload attempted while "smartdock.storage.write-freeze=true"
    When the migration engine, backend write-freeze guard, or "scripts/check_storage_e_migration.py" evaluates the operation
    Then the operation is rejected fail-closed with an explicit error, zero partial cutover state, and zero credentials written to logs or artifacts

  @idempotency
  Scenario: Re-running sync, verification, rollback delta copy, and the Card E CI verifier is idempotent
    Given a migration phase or repository verification check has already completed cleanly
    When the operator or CI re-runs the same command with identical inputs
    Then no duplicate objects, corrupted state, or errors are produced and "scripts/check_storage_e_migration.py" emits an identical zero-error report
