@SMD-48 @UC-SMD-BACKLOG @SMD-FS-BACKLOG @SMD-F-48 @kaneo-backlog
Feature: Storage migration D — MinIO transition, Silo, MinIO ELS and AWS S3 backend profiles
  As a SmartDock platform operator
  I want MinIO transition compatibility, Silo (MinIO fork) and MinIO ELS profiles verified by the nightly capability matrix,
  and an AWS S3 cloud profile supporting virtual-hosted or path-style addressing, Block Public Access safeguards, and zero paid CI traffic
  So that existing MinIO installations continue working during migration while operators can select Silo, MinIO ELS, or AWS S3 behind the hexagonal ObjectStoragePort

  @happy @minio-transition
  Scenario: Existing MinIO deployment continues working seamlessly as the transition profile
    Given an existing SmartDock installation with "config_key" set to "minio" and "pgsty/minio" running in Compose
    When SmartDock resolves the active storage backend without an explicit "SMARTDOCK_STORAGE_BACKEND" override
    Then the backend resolves to "minio" with "defaultPathStyle=true" and "minioCompatible=true"
    And existing attachment URLs under "/oss/smartdock/<key>" and "SysOssServiceImpl" / "OssTextExtractor" continue working through "ObjectStoragePort"

  @happy @silo @minio-els @nightly
  Scenario: Silo and MinIO ELS backend and Compose profiles are registered and verified through the nightly capability matrix
    Given "SMARTDOCK_STORAGE_BACKEND" is configured as "silo" or "minio-els"
    And "deploy/docker-compose.yml" defines digest-pinned profiles "storage-silo" and "storage-minio-els"
    When "StorageCapabilityRegistry" evaluates the profiles and runs nightly capability probe verification
    Then both "silo" and "minio-els" expose "defaultPathStyle=true", "minioCompatible=true", and verification tier "NIGHTLY_CONTRACT_MATRIX"
    And "verifyNightlyCapabilityProbe" confirms all eight assumed S3 capabilities against live nightly probe observations

  @happy @aws-s3 @bpa @zero-paid-ci
  Scenario: AWS S3 profile supports virtual-host or path-style addressing, enforces Block Public Access caveat, and prevents paid CI traffic
    Given "SMARTDOCK_STORAGE_BACKEND" is configured as "aws-s3" with region "eu-central-1"
    When "S3ClientFactory", "StorageStartupCapabilityReporter", and "S3BucketBootstrap" evaluate the AWS S3 profile
    Then "S3ClientFactory" defaults to virtual-hosted-style addressing ("pathStyle=false", "https://<bucket>.s3.eu-central-1.amazonaws.com") and honors "SMARTDOCK_STORAGE_PATH_STYLE=true" when overridden
    And "S3BucketBootstrap" does not assume public anonymous S3 buckets under AWS Block Public Access ("SKIPPED_BLOCK_PUBLIC_ACCESS"), emitting a WARN recommending CloudFront or 120-second presigned GET URLs
    And verification tier is "OFFLINE_CONFIG_AND_MOCK_ONLY" with zero paid live AWS S3 traffic in CI

  @negative @fail-closed
  Scenario: Live paid AWS S3 endpoints in CI, nightly capability regressions on Silo/ELS, unpinned Compose digests, or AWS SDK leakage fail closed
    Given "AwsS3CiTrafficGuard", "StorageCapabilityRegistry.verifyNightlyCapabilityProbe", "scripts/check_storage_d_profiles.py", and "StorageHexagonalArchitectureTest"
    When a CI run targets a live "*.amazonaws.com" endpoint without loopback mock override, a nightly probe reports a missing capability on "silo" or "minio-els", a Compose service lacks "@sha256:" pinning or loopback ports, or AWS SDK types leak outside "org.dromara.common.oss.adapter.s3.."
    Then the check fails closed with an explicit error and zero partial state or paid cloud requests

  @idempotency
  Scenario: Re-running bucket bootstrap across MinIO/Silo/ELS/AWS S3 and re-running the Card D profile gate is idempotent
    Given buckets are already provisioned and repository manifests satisfy all SMD-48 invariants
    When "S3BucketBootstrap.provision" and "scripts/check_storage_d_profiles.py" execute repeatedly
    Then no duplicate bucket creations or policy writes occur and every verifier run returns an identical zero-error report
