# Storage Migration D (`v_draft` -> MVP `v0.1`): MinIO Transition, Silo, MinIO ELS, and AWS S3 Profiles

- **Card / Traceability**: `SMD-48` / `UC-SMD-BACKLOG` / `SMD-FS-BACKLOG` / `SMD-F-48`
- **Upstream Sketch**: `docs/storage-migration/v_sketch.md` (§2.3, §3, §4, §7, §8.1 Card D, §9 E5/E6)
- **Stage**: `v_sketch` -> `v_draft` -> MVP `v0.1`
- **Gherkin Specification**: `features/backlog/smd_48.feature`

---

## 1. Executive Decisions (`v_draft` Lock-In)

1. **Zero-Breakage MinIO Transition (`minio` / `storage-minio`)**:
   - Existing deployments running `pgsty/minio` in `deploy/docker-compose.yml` remain untouched as the default Compose service (`SMARTDOCK_STORAGE_BACKEND=${SMARTDOCK_STORAGE_BACKEND:-minio}`).
   - `StorageBackendType.resolveDefault(configuredBackend, existingMinioInstallation=true)` keeps existing installations on `MINIO` (`defaultPathStyle=true`, `minioCompatible=true`), preserving `sys_oss_config.config_key='minio'` and existing browser attachment URLs under `/oss/smartdock/<key>`.
   - All callers (`SysOssServiceImpl`, `OssTextExtractor`) talk exclusively to `ObjectStoragePort` (`StorageHexagonalArchitectureTest`), with AWS SDK v2 confined strictly to `org.dromara.common.oss.adapter.s3..`.

2. **Silo (`silo` / `storage-silo`) and MinIO Extended-Lifecycle-Support (`minio-els` / `storage-minio-els`)**:
   - Both profiles run through the single AWS SDK v2 `S3CompatibleAdapter` (`defaultPathStyle=true`, `minioCompatible=true`, S3 port `9000` bound solely to `127.0.0.1` on the host, network alias `objectstore`, `mem_limit: 512m`, `cpus: 1.0`, `pids_limit: 256`).
   - `silo` pins `pgsty/silo:RELEASE.2026-12-26T00-00-00Z@sha256:4689ceceda2aa0fd266c3c25036442a5c3af47abff78598a29c6df567c0942b8`.
   - `minio-els` provides an immediate drop-in Compose profile (`--profile storage-minio-els`) with `MINIO_ELS_IMAGE` defaulting to the digest-pinned `pgsty/minio` bridge image for free unauthenticated CI/nightly runs, while enterprise operators override `MINIO_ELS_IMAGE` in `deploy/.env` with their vendor-issued ELS `@sha256:` digest.
   - **Nightly Matrix Verification (`NIGHTLY_CONTRACT_MATRIX`)**: Per `v_sketch.md` §3 & §9 E5, capability parity (`presignGet`, `presignPut`, `multipart`, `versioning`, `objectLock`, `bucketNotifications`, `anonymousRead`, `bucketPolicy`) for `SILO` and `MINIO_ELS` is marked as assumed parity and continuously verified via `StorageCapabilityRegistry.nightlyMatrixTargets()` and `StorageCapabilityRegistry.verifyNightlyCapabilityProbe(backend, observedProbe)` (failing closed with `UnsupportedCapabilityException` on any missing or regressed capability).

3. **AWS S3 Cloud Profile (`aws-s3` / `storage-aws-s3`)**:
   - **Addressing**: `S3ClientFactory` defaults `AWS_S3` to virtual-hosted-style addressing (`pathStyle=false`), resolving `https://<bucket>.s3.<region>.amazonaws.com/<key>` (or custom `domain` / CloudFront distribution when configured), while honoring `SMARTDOCK_STORAGE_PATH_STYLE=true` when path-style override is requested (e.g. VPC interface endpoints or S3-compatible proxy gateways).
   - **AWS Block Public Access (BPA) Caveat**: AWS accounts and new S3 buckets enable Block Public Access by default (`PutBucketPolicy` with `Principal: "*"` is rejected by AWS with `AccessDenied`).
     - `StorageBackendProfile` marks `AWS_S3` with `blockPublicAccessByDefault=true` and `PublicBucketReadMode.CLOUDFRONT_OR_PRESIGN_GET_BPA_CAVEAT`.
     - `S3BucketBootstrap.provision(bucket, anonymousReadRequested=true, capabilities, blockPublicAccessActive=true)` skips `PutBucketPolicy`, returns `BootstrapResult.PolicyStatus.SKIPPED_BLOCK_PUBLIC_ACCESS`, and logs an actionable `WARN` instructing operators to serve attachments via **CloudFront Origin Access Control (OAC)** or **private `access_policy='0'` with 120-second presigned GET URLs** (`SMARTDOCK_STORAGE_AWS_ALLOW_PUBLIC_POLICY=true` is required only when an operator explicitly opts into public bucket policy writes).
   - **Zero Paid Test Traffic in CI (`OFFLINE_CONFIG_AND_MOCK_ONLY`)**:
     - `StorageBackendProfile` enforces `ciPaidTrafficAllowed=false` (constructor fails closed if ever set `true`) and places `AWS_S3` in `VerificationTier.OFFLINE_CONFIG_AND_MOCK_ONLY` (excluded from live `nightlyMatrixTargets()`).
     - `AwsS3CiTrafficGuard.assertZeroPaidCiTraffic(...)` blocks any `*.amazonaws.com` endpoint when running in CI (`CI=true` / `GITHUB_ACTIONS=true`), allowing only offline configuration checks and local loopback mocks (`127.0.0.1` / `localhost`).
     - Compose profile `storage-aws-s3` defines `aws-s3-config-check` with `deploy.replicas: 0` and an offline command with zero outbound cloud network traffic.

---

## 2. Profile & Verification Matrix (Card D Scope)

| Backend ID | Compose Profile | Default Addressing | Public Read Posture | Verification Tier | Image / Endpoint Pinning |
| :--- | :--- | :--- | :--- | :--- | :--- |
| `minio` | default (`minio-transition`) | Path-style (`true`) | `DIRECT_PUBLIC_URL` (`/oss/<bucket>/<key>`) | `NIGHTLY_CONTRACT_MATRIX` | `pgsty/minio@sha256:00c40446...` (`127.0.0.1:9000`) |
| `silo` | `storage-silo` | Path-style (`true`) | `DIRECT_PUBLIC_URL` | `NIGHTLY_CONTRACT_MATRIX` (`verifyNightlyCapabilityProbe`) | `pgsty/silo@sha256:4689cece...` (`127.0.0.1:9000`) |
| `minio-els` | `storage-minio-els` | Path-style (`true`) | `DIRECT_PUBLIC_URL` | `NIGHTLY_CONTRACT_MATRIX` (`verifyNightlyCapabilityProbe`) | `${MINIO_ELS_IMAGE:-pgsty/minio@sha256:00c40446...}` (`127.0.0.1:9000`) |
| `aws-s3` | `storage-aws-s3` | Virtual-hosted (`false`, override via `SMARTDOCK_STORAGE_PATH_STYLE`) | `CLOUDFRONT_OR_PRESIGN_GET_BPA_CAVEAT` (`SKIPPED_BLOCK_PUBLIC_ACCESS`) | `OFFLINE_CONFIG_AND_MOCK_ONLY` (zero paid CI traffic) | Regional `https://s3.<region>.amazonaws.com` (blocked in CI by `AwsS3CiTrafficGuard`) |

---

## 3. Operator Configuration Recipes

### 3.1 Existing MinIO Transition (Default — Zero Config Change Required)

```dotenv
SMARTDOCK_STORAGE_BACKEND=minio
MINIO_USER=<generated-by-install-sh>
MINIO_PASSWORD=<generated-by-install-sh>
```

### 3.2 Switching to Silo (`storage-silo`) or MinIO ELS (`storage-minio-els`)

```dotenv
# Select silo or minio-els
SMARTDOCK_STORAGE_BACKEND=silo
STORAGE_ACCESS_KEY=<random-access-key>
STORAGE_SECRET_KEY=<random-secret-key>
STORAGE_BUCKET=smartdock
# For MinIO ELS, override with vendor-provided @sha256 digest:
# SMARTDOCK_STORAGE_BACKEND=minio-els
# MINIO_ELS_IMAGE=<registry>/minio-els:<tag>@sha256:<64-hex-digest>
```

### 3.3 AWS S3 Managed Cloud Deployment (`aws-s3`)

```dotenv
SMARTDOCK_STORAGE_BACKEND=aws-s3
# Optional: keep empty/false for AWS virtual-hosted default (https://<bucket>.s3.<region>.amazonaws.com)
# Set true only for VPC interface endpoints or path-style S3 proxies:
SMARTDOCK_STORAGE_PATH_STYLE=false
# Keep false under AWS S3 Block Public Access; configure sys_oss_config.access_policy='0' (120s presigned GET)
# or set sys_oss_config.domain to your CloudFront OAC distribution domain:
SMARTDOCK_STORAGE_AWS_ALLOW_PUBLIC_POLICY=false
```

---

## 4. CI & Architecture Gates

1. **`StorageHexagonalArchitectureTest`**: Verifies `software.amazon.awssdk..` is confined to `org.dromara.common.oss.adapter.s3..`, zero `io.minio..` dependencies exist, and `SysOssServiceImpl` / `OssTextExtractor` depend on `ObjectStoragePort` rather than `OssClient`.
2. **`StorageMigrationDTest` & `OssPortCallersMigrationTest`**: Exercises MinIO transition resolution, Silo & MinIO ELS nightly probe verification (pass + fail-closed regression), AWS S3 virtual-hosted & path-style URL resolution, Block Public Access bootstrap behavior (`SKIPPED_BLOCK_PUBLIC_ACCESS`), `AwsS3CiTrafficGuard` zero-paid-CI enforcement, and `OssClient` / `OssFactory` compatibility.
3. **`scripts/check_storage_d_profiles.py`** (wired into `scripts/ci_gate.py`): Audits `deploy/docker-compose.yml`, `deploy/.env.example`, `docs/storage-migration/v_draft_d_minio_silo_els_aws.md`, and Java profile/guard classes for `@sha256:` pinning, `127.0.0.1` loopback binding, MinIO transition continuity, `storage-silo` / `storage-minio-els` / `storage-aws-s3` profiles, and zero live `amazonaws.com` traffic in Compose/CI checks.
