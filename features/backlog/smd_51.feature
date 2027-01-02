@SMD-51 @UC-SMD-BACKLOG @SMD-FS-BACKLOG @SMD-F-51 @kaneo-backlog
Feature: Storage migration G — tenant-scoped storage profile registry, bucket/purpose bindings, startup validation, and /oss/ routing
  As a SmartDock platform architect
  I want a tenant-scoped registry of named storage profiles and per-bucket / per-purpose bindings behind ObjectStoragePort
  So that attachments, avatars, and backups can simultaneously live on different S3 backends while existing sys_oss_config installations and public /oss/ URLs continue working without cross-tenant or secret leaks

  @happy @multi-backend-bindings
  Scenario: Different logical buckets and purposes use different storage backends simultaneously
    Given tenant "000000" defines profile "main" on "seaweedfs", profile "media" on "rustfs", and profile "backup-secure" on "aws-s3" (requiring "objectLock" and "versioning")
    And binding "attachments" maps to profile "main" (bucket "smartdock"), "avatars" maps to profile "media" (bucket "smartdock-avatars"), and "backups" maps to profile "backup-secure" (bucket "smartdock-backups")
    When SmartDock resolves "AVATAR" uploads, standard attachment uploads, and backup writes for tenant "000000"
    Then "AVATAR" resolves to profile "media" ("rustfs"), standard attachments resolve to profile "main" ("seaweedfs"), and backups resolve to profile "backup-secure" ("aws-s3")
    And adapters for the same "(tenantId, profileName)" share a single cached "ObjectStoragePort" instance

  @happy @legacy-fallback @oss-routing
  Scenario: Existing installation without explicit profile registry synthesizes a default profile and routes /oss/ public reads accurately
    Given an existing SmartDock installation with only the "minio" row in "sys_oss_config" and no explicit profile registry
    When "StorageProfileRegistry" initializes and "PublicOssReadRouter" routes "/oss/smartdock/<key>" and "/oss/<logical-bucket>/<key>"
    Then a default profile is synthesized from "sys_oss_config" preserving legacy alias "minio" and existing attachment/avatar URLs
    And "/oss/<logical-bucket>/<key>" routes public reads to the active profile bound to "<logical-bucket>" while refusing anonymous reads on private or review-blocked objects

  @negative @exceptions-E12-E13-E14
  Scenario: Missing required capabilities (E13), unresolvable credentials without secret leakage (E12), unknown profile/migration endpoints, or cross-tenant unbound buckets (E14) fail closed
    Given a "garage" profile or migration target requiring "objectLock" and "versioning", or a profile referencing an unresolvable "env:MISSING_CRED_REF", or a tenant with no matching bucket/purpose/default binding
    When startup validation ("StorageRegistryValidator"), atomic runtime snapshot reload, or tenant binding resolution executes
    Then startup or snapshot reload fails closed naming the offending profile/binding and missing capabilities without printing any secret value, keeping the last valid snapshot intact on runtime reload failure
    And unbound tenant requests are rejected fail-closed without ever falling back to another tenant's profile

  @happy @exception-E15-degraded-startup
  Scenario: Unreachable profile backend at startup degrades only that profile's health without crashing unaffected buckets (E15)
    Given profile "main" and profile "archive" both pass static capability matrix validation, while "archive"'s endpoint is unreachable during startup live probing
    When "StorageProfileRegistry" runs startup validation and live health probing
    Then "archive" reports "DEGRADED" health and schedules probe retry upon reconnection while "main" remains "UP" and operational

  @idempotency
  Scenario: Re-applying identical registry snapshots, deleting in-use profiles, and re-running the Card G CI verifier is idempotent and safe
    Given an active validated registry snapshot and a profile referenced by a binding or stored record
    When an identical snapshot is re-applied, deletion of the in-use profile is attempted, or "scripts/check_storage_g_profiles.py" runs repeatedly
    Then in-use profile deletion is refused fail-closed, identical snapshot reload preserves monotonic revision stability, and "scripts/check_storage_g_profiles.py" outputs an identical zero-error report
