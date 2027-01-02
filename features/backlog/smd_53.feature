@SMD-53 @kaneo-backlog @storage-migration-i
Feature: Storage migration I: profile and key addressing and one-time URL normalization
  As a SmartDock platform operator and storage architect
  I want stored objects addressed canonically by profile + key instead of baked full URLs, with dynamic read-time URL generation and an idempotent expand/migrate/contract one-time URL normalizer
  So that changing public domains, switching storage backends, or rotating presigned URLs never breaks reads or deletions, quarantined/conflicting legacy rows fail closed, and external URLs remain intact

  @happy @profile-and-key
  Scenario: New objects are stored as profile and key and generate dynamic API URLs at read time
    When a user uploads a file through SysOssService
    Then the sys_oss record stores canonical storage_profile and object_key alongside legacy compatibility columns
    And API responses generate the URL dynamically from the active profile (public URL for public profiles, 120s presigned GET for private profiles)
    And filtering or searching by a public or presigned URL resolves the query to storage_profile + object_key

  @happy @domain-change-deletion @E9
  Scenario: Changing the public base URL does not break deletion because removeBaseUrl is removed from deletion
    Given an object is stored canonically as storage_profile "main" and object_key "2027/01/02/report.pdf"
    And the public base URL of profile "main" changes from "https://old.example.org/oss" to "https://cdn.example.org/oss"
    When the user deletes the object
    Then the object is deleted from storage strictly by ObjectRef("main", "2027/01/02/report.pdf") without calling removeBaseUrl on sys_oss.url

  @happy @idempotency @one-time-migration @E26
  Scenario: One-time keyset migration converts full URLs idempotently, strips presigned query secrets, and resumes after interruption
    Given sys_oss contains legacy records with full URLs under current and historical public base URLs, "/oss/<bucket>/", path-style, virtual-host, and expired presigned query strings
    When the one-time address migration runs in dry-run mode first and then executes in keyset batches
    Then dry-run mutates zero records while reporting exact converted, external, and quarantined counts plus rich-text URL inventory
    And executing the migration populates storage_profile and object_key (percent-decoded once) and records sanitized rollback mappings without presigned query secrets
    And interrupting mid-batch and re-running processes only remaining unmigrated rows (object_key IS NULL) and changes zero already-migrated rows

  @negative @quarantine @E23 @E24
  Scenario: Unrecognized, ambiguous, or file_name-conflicting URLs are quarantined and deletion is refused until resolved
    Given sys_oss contains a record whose stored URL conflicts with its file_name and a record with an unrecognized ambiguous URL
    When the one-time address migration runs
    Then both records are marked QUARANTINED with their original url, file_name, and service values untouched
    And deleting a quarantined or unmigrated record in strict profile+key mode is refused without guessing from legacy sys_oss.url
    And the contract step is blocked while any quarantined or unmigrated managed record remains

  @happy @external-urls @E25
  Scenario: External URLs that do not belong to SmartDock storage are preserved unchanged
    Given sys_oss contains a record referencing an external third-party URL outside SmartDock storage prefixes
    When the one-time address migration runs
    Then the external URL is preserved verbatim, marked EXTERNAL, and returned unchanged by API read endpoints
