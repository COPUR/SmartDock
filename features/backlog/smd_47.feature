@SMD-47 @UC-SMD-BACKLOG @SMD-FS-BACKLOG @SMD-F-47 @kaneo-backlog
Feature: Storage migration C — Garage and Ceph RGW backend profiles
  As a SmartDock platform operator
  I want first-class Garage and Ceph RGW object storage backend profiles, Docker Compose profiles,
  Garage graceful degradation with presigned/proxied attachment reads, and Ceph RGW single-node demo container support
  So that SmartDock can run lightweight self-hosted Garage or full-capability Ceph RGW behind the hexagonal ObjectStoragePort

  @happy @garage
  Scenario: Garage backend profile degrades optional unsupported capabilities with startup WARN and presigned attachment reads
    Given "SMARTDOCK_STORAGE_BACKEND" is configured as "garage"
    And "SMARTDOCK_STORAGE_REQUIRED_CAPABILITIES" does not require "objectLock", "versioning", "bucketNotifications", "bucketPolicy", or "anonymousRead"
    When "StorageStartupCapabilityReporter" validates startup capabilities and "SysOssServiceImpl" resolves attachment URLs
    Then startup succeeds and emits an explicit WARN listing the unsupported capabilities and presigned/proxied read degradation
    And "StorageBackendProfile" for "garage" reports "LIGHTWEIGHT" footprint and "PRESIGN_GET_DEGRADATION" attachment read mode
    And "S3BucketBootstrap" creates missing buckets via S3 API without "mc" and skips bucket policy with "SKIPPED_UNSUPPORTED"
    And "SysOssServiceImpl" degrades public attachment URLs on Garage to 120-second presigned GET URLs alongside authenticated backend proxy streaming

  @happy @ceph
  Scenario: Ceph RGW backend profile exposes the full S3 capability set and marks single-node demo operational weight
    Given "SMARTDOCK_STORAGE_BACKEND" is configured as "ceph"
    When "StorageCapabilityRegistry" and "StorageStartupCapabilityReporter" evaluate the "ceph" backend profile
    Then all eight capabilities ("objectLock", "versioning", "presignGet", "presignPut", "multipart", "bucketNotifications", "bucketPolicy", "anonymousRead") are supported
    And "StorageBackendProfile" for "ceph" reports "HEAVY_SINGLE_NODE_DEMO_ONLY" operational footprint and "DIRECT_PUBLIC_URL" public read mode
    And startup emits zero unsupported-capability warnings while "S3BucketBootstrap" applies the read-only "s3:GetObject" bucket policy

  @happy @compose @v_draft
  Scenario: Docker Compose defines digest-pinned storage-garage and storage-ceph profiles and v_draft records the Garage read-path decision
    Given "deploy/docker-compose.yml" defines opt-in profiles "storage-garage" and "storage-ceph"
    And "docs/storage-migration/v_draft_c_garage_ceph.md" documents the v_draft Garage attachment read-path decision and Ceph RGW single-node demo container design
    When "scripts/check_storage_c_profiles.py" and "scripts/check_container_digests.py" inspect the repository
    Then both "garage" and "ceph-rgw" Compose services are pinned to immutable "@sha256:" digests, bind ports to "127.0.0.1" only, enforce resource limits, and use backend-neutral healthchecks without "/minio/health/live"
    And "backend" receives Twelve-Factor "SMARTDOCK_STORAGE_BACKEND", "SMARTDOCK_STORAGE_PATH_STYLE", and "SMARTDOCK_STORAGE_REQUIRED_CAPABILITIES" environment bindings

  @negative @fail-closed
  Scenario: Requiring unsupported capabilities on Garage or violating storage-garage / storage-ceph policy fails closed
    Given "SMARTDOCK_STORAGE_BACKEND" is "garage" and "SMARTDOCK_STORAGE_REQUIRED_CAPABILITIES" contains "objectLock"
    When startup capability validation or the storage C profile gate executes against invalid input
    Then "StorageStartupCapabilityReporter" fails fast with "UnsupportedCapabilityException" naming "garage" and "objectLock"
    And "scripts/check_storage_c_profiles.py" rejects missing Compose profiles, unpinned digests, non-loopback ports, "/minio/health/live" healthchecks, or missing v_draft decision records
    And "StorageHexagonalArchitectureTest" rejects any "software.amazon.awssdk.." dependency outside "org.dromara.common.oss.adapter.s3.."

  @idempotency
  Scenario: Re-running Garage/Ceph bootstrap and storage C profile verification is deterministic and side-effect free
    Given Garage and Ceph RGW buckets are already provisioned and repository manifests satisfy all SMD-47 invariants
    When "S3BucketBootstrap.provision" and "scripts/check_storage_c_profiles.py" run repeatedly
    Then neither duplicate bucket creation nor duplicate bucket policy writes occur and every verifier run returns an identical zero-error report
