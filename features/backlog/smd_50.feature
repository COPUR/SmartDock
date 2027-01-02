@SMD-50 @UC-SMD-BACKLOG @SMD-FS-BACKLOG @SMD-F-50 @kaneo-backlog
Feature: Storage migration F — shared S3 contract test matrix, capability & degradation checks, migration drill, and UI journey checks
  As a SmartDock platform engineer
  I want a shared S3 contract test suite executed cheaply per PR against SeaweedFS only (<= 5 min) and nightly against all backends via Compose profiles (including Ceph RGW on a single-node demo container and AWS S3 offline/mock-only),
  together with capability expectation tests, graceful degradation and startup warning tests, migration and rollback drills, and UI upload/download/delete journey checks (including Turkish locale)
  So that every selectable backend behind ObjectStoragePort stays 100% contract-compliant without burning PR CI minutes or paid cloud storage traffic

  @happy @per-pr-seaweedfs @contract-suite
  Scenario: Shared S3 contract suite runs per PR exclusively against SeaweedFS and verifies all core S3 operations
    Given a pull request modifying SmartDock storage code
    When the shared S3 contract suite ("StorageContractSuite" and "scripts/storage_contract_matrix.py --mode pr") executes
    Then only the "seaweedfs" backend ("storage-seaweedfs", CoE budget <= 5 minutes) is scheduled for live per-PR container contract execution
    And the contract suite verifies "put", "get", "delete", "exists", "presigned GET" (including behind nginx "/oss/" proxy Host preservation), "multipart", "path-style", "anonymous read", and "Content-MD5" through "ObjectStoragePort"

  @happy @nightly-matrix @ceph-demo
  Scenario: Nightly contract matrix schedules all selectable backends via Compose profiles with Ceph on a single-node demo container
    Given the nightly matrix planner ("scripts/storage_contract_matrix.py --mode nightly", CoE budget <= 45 minutes)
    When the nightly matrix plan is generated from "deploy/docker-compose.yml" and "StorageCapabilityRegistry"
    Then every self-hosted backend ("seaweedfs", "rustfs", "garage", "ceph", "silo", "minio-els", "minio") is scheduled against its digest-pinned Compose profile with "ceph" running on a single-node demo container ("quay.io/ceph/demo")
    And "aws-s3" runs in "OFFLINE_CONFIG_AND_MOCK_ONLY" mode with zero paid cloud test traffic

  @happy @capabilities @degradation-warnings
  Scenario: Capability matrix expectation tests and graceful degradation / startup warning tests pass for all eight backends
    Given "StorageCapabilityRegistry", "StorageStartupCapabilityReporter", and "S3BucketBootstrap"
    When capability expectation and degradation tests evaluate all eight backends
    Then unsupported optional capabilities (such as "Garage" lacking "objectLock", "versioning", "bucketNotifications", and "bucketPolicy") emit 100% visible startup "WARN" logs and fall back cleanly to 120-second presigned GET URLs
    And missing required capabilities listed in "SMARTDOCK_STORAGE_REQUIRED_CAPABILITIES" fail fast with "UnsupportedCapabilityException"

  @happy @migration-drill @ui-journey-tr
  Scenario: Migration and rollback drill and UI upload-download-delete journey checks (including Turkish UI) pass cleanly
    Given a small sample dataset on a source MinIO mirror and a target SeaweedFS mirror, plus the OSS UI journey harness
    When the migration and rollback drill ("run_migration_and_rollback_drill") and UI journey check ("verify_ui_storage_journey") execute
    Then initial sync, write freeze, final sync, checksum & "sys_oss" reconciliation, cutover, post-cutover target write, and non-destructive rollback delta copy complete with zero checksum differences
    And UI attachment upload, download/preview, delete, and Turkish ("tr_TR") workspace localization phrases are verified intact

  @negative @fail-closed
  Scenario: PR mode running non-SeaweedFS containers, paid AWS CI traffic, unpinned Ceph/backend images, or AWS SDK leakage fails closed
    Given "StorageHexagonalArchitectureTest", "StorageContractSuite", and "scripts/check_storage_f_matrix.py"
    When PR mode attempts to schedule multiple live backends, an image lacks "@sha256:" pinning or loopback ports, AWS S3 targets live "*.amazonaws.com" in CI, or AWS SDK types leak outside "org.dromara.common.oss.adapter.s3.."
    Then the gate fails closed with an explicit error and zero paid cloud traffic

  @idempotency
  Scenario: Re-running the contract suite, migration drill, and Card F matrix verifier is deterministic and idempotent
    Given a clean SmartDock repository satisfying all SMD-50 contract matrix invariants
    When "StorageContractSuite", "run_migration_and_rollback_drill", and "scripts/check_storage_f_matrix.py" run repeatedly
    Then every run produces identical zero-error results with zero leftover temporary objects or duplicate records
