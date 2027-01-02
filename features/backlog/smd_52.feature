@SMD-52 @kaneo-backlog @storage-migration-h
Feature: Storage migration H: temporary migration port per bucket
  As a SmartDock platform operator and storage architect
  I want a tenant-scoped, per-bucket temporary migration decorator over two storage profiles
  So that each logical bucket can dual-write, read-through with optional copy-on-read, backfill with SHA-256 verification, cut over only after green checks, roll back with a single direction setting, and remove its decorator cleanly after the observation window without affecting other buckets

  Background:
    Given the "attachments" bucket has a migration port from the old profile "legacy-minio" to the new profile "main-seaweed"
    And the "avatars" bucket uses its own profile "media-rustfs" without migration

  @happy @dual-write
  Scenario: Dual-write reaches both profiles while leaving unmigrated buckets untouched
    When a user uploads an object to "attachments"
    Then the object is written to the old profile and the new profile from a repeatable spool without consuming the input stream twice
    And the "avatars" bucket is unchanged and resolves directly to its standalone profile adapter

  @happy @async-repair @E16
  Scenario: Secondary write failure under async-repair succeeds on primary, records repair, and blocks cutover
    Given the secondary failure policy for "attachments" is "async-repair"
    And the new profile rejects writes
    When a user uploads an object to "attachments"
    Then the upload succeeds on the old profile
    And a pending repair entry is recorded in the migration journal with exponential backoff
    And cutover of "attachments" is blocked until the pending repair succeeds

  @negative @strict @E16
  Scenario: Strict secondary write failure fails closed and records incomplete operation for reconciliation
    Given the secondary failure policy for "attachments" is "strict"
    And the new profile rejects writes
    When a user uploads an object to "attachments"
    Then the caller receives an explicit failure
    And the journal records the incomplete operation for idempotent reconciliation

  @happy @read-fallback @copy-on-read @E19
  Scenario: Read-through fallback tries new first, falls back only on not-found, and optionally copies on read with SHA-256 verification
    Given an object exists only in the old profile
    And copy on read is enabled for "attachments"
    When the object is read through the bucket binding or "/oss/attachments/<key>" public router
    Then the new profile is tried first
    And the object is returned from the old profile
    And the object is copied to the new profile after SHA-256 checksum and generation verification
    And access-denied or timeout errors on the new profile are propagated instead of silently falling back

  @happy @tombstone @E17
  Scenario: Deleted objects record tombstones and do not reappear via backfill, retry, or copy-on-read
    Given an object exists in the old profile and the new profile
    When the object is deleted during dual-write
    Then a tombstone generation is recorded and the object is deleted from both profiles
    And a later backfill, retry, or copy-on-read does not recreate the deleted object
    And reading the object returns not found with zero tombstone violations

  @idempotency @generations
  Scenario: Repeated operation IDs are idempotent, payload conflicts fail closed, and stale generations never overwrite newer writes
    Given a put operation with operation id "op-attach-001" has been applied at generation 1
    When the same operation id "op-attach-001" is retried with identical content
    Then the original stored result is returned and both profiles contain exactly one current object
    When operation id "op-attach-001" is retried with different content
    Then a conflict error is raised without mutating either profile
    And an older generation write or backfill cannot overwrite a newer generation

  @happy @backfill @E21
  Scenario Outline: Background backfill copies missing objects, verifies SHA-256 and metadata, and resumes from keyset checkpoint
    Given historical objects exist only in the old profile
    When the background backfill runs with "<copier>"
    Then missing objects are copied to the new profile without running destructive rclone sync while the decorator is active
    And every copied object is verified with SHA-256, Content-Type, and metadata parity
    And the backfill resumes from its keyset checkpoint after an interruption

    Examples:
      | copier          |
      | rclone          |
      | internal copier |

  @happy @cutover @observation @E22
  Scenario: Per-bucket cutover runs only after green verification, reverse-mirrors during observation, and retires cleanly
    Given verification for "attachments" reports zero SHA-256 differences, zero missing DB keys, zero pending repairs, and zero tombstone violations
    When the operator cuts over "attachments"
    Then new writes for "attachments" use the new profile as primary and the old profile as reverse-mirror secondary during the 7-day observation window
    And after the observation window completes and storage_profile references are finalized, the migration decorator is removed
    And any rollback request after decorator removal is rejected under E22 in favor of a new verified reverse migration

  @negative @cutover-blocked @E18 @E20
  Scenario: Cutover is blocked on checksum mismatch, presigned PUT is disabled during active migration, and nested migrations are rejected
    Given "attachments" has an active migration decorator
    Then presigned PUT on "attachments" is rejected under E18 so writes cannot bypass the decorator
    And opening a second concurrent migration decorator on "attachments" is rejected under E20
    When verification for "attachments" finds a SHA-256 checksum mismatch
    And the operator requests cutover
    Then cutover is rejected and the old profile remains primary

  @happy @rollback
  Scenario: Single direction=rollback setting reverses primary to old profile while preserving post-cutover writes and tombstones
    Given "attachments" has been cut over and new objects were written and others deleted
    When the operator sets "smartdock.storage.bindings.attachments.migration.direction" to "rollback"
    Then reads and writes for "attachments" use the old profile as primary without requiring a service restart
    And objects written after cutover remain readable via drained repairs or journal-guided read fallback
    And deleted objects remain hidden behind their tombstones
