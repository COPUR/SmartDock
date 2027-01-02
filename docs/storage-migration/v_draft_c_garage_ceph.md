# SmartDock Storage Migration C — Garage and Ceph RGW Backend Profiles (`v_draft` -> MVP `v0.1`)

- **Card**: `SMD-47` (`Storage migration C: Garage and Ceph RGW backend profiles`)
- **Lifecycle**: `v_sketch` (`docs/storage-migration/v_sketch.md`) -> `v_draft` -> MVP `v0.1`
- **Foundation**: Hexagonal `ObjectStoragePort`, single AWS SDK v2 `S3CompatibleAdapter`, `StorageCapabilityRegistry`, `StorageBackendProfile`, `S3BucketBootstrap` (zero `mc` dependency), and `StorageHexagonalArchitectureTest` ArchUnit boundary.

---

## 1. Architectural Decisions Resolved in `v_draft`

### 1.1 Garage Attachment Read Path (`v_sketch` §2.4 & §8 Exception E1)

**Problem**: Garage is a lightweight self-hosted S3-compatible store that intentionally omits S3 `PutBucketPolicy` (`bucketPolicy=false`), S3 anonymous bucket policies (`anonymousRead=false`), S3 Object Lock (`objectLock=false`), object versioning (`versioning=false`), and bucket notifications (`bucketNotifications=false`), while natively supporting `PutObject`, `GetObject`, `DeleteObject`, `HeadBucket`, `HeadObject`, multipart uploads (`multipart=true`), and presigned URLs (`presignGet=true`, `presignPut=true`). Because S3 anonymous bucket policies do not exist on Garage, direct unauthenticated browser reads through `nginx` `/oss/<bucket>/<key>` would fail even when `sys_oss_config.access_policy` is set to `1` (`PUBLIC`).

**Decision (`PRESIGN_GET_DEGRADATION` + Authenticated Proxy Stream Fallback)**:
1. **Automatic URL Degradation (`SysOssServiceImpl.matchingUrl`)**: Whenever `storage.accessPolicy() == AccessPolicyType.PRIVATE` **or** `!storage.capabilities().anonymousRead()`, SmartDock automatically resolves attachment URLs to **120-second presigned GET URLs** (`ObjectStoragePort.presignGet(ref, Duration.ofSeconds(120))`). Existing `sys_oss_config` rows with `access_policy = '1'` (`PUBLIC`) therefore degrade transparently on Garage without requiring manual DB reconfiguration or non-standard Garage website-mode DNS setup.
2. **Authenticated Backend Proxy Streaming**: `SysOssServiceImpl.download` (`/resource/oss/download/{ossId}`) and `SysOssServiceImpl.preview` (`/resource/oss/preview/{ossId}`) stream directly via `ObjectStoragePort.get(ref)` after enforcing `FileReviewGate` visibility checks, providing an authenticated same-origin proxy path when direct S3 endpoint access is restricted to loopback.
3. **Startup `WARN` & Fail-Fast Contract**:
   - When `SMARTDOCK_STORAGE_BACKEND=garage` and none of the unsupported capabilities are listed in `SMARTDOCK_STORAGE_REQUIRED_CAPABILITIES`, `StorageStartupCapabilityReporter` logs a `WARN` enumerating `[anonymousRead, bucketNotifications, bucketPolicy, objectLock, versioning]` and stating that public attachment reads degrade to 120s presigned GET URLs and authenticated backend proxy streaming. Startup proceeds cleanly.
   - If an operator or profile requires an unsupported capability (for example `SMARTDOCK_STORAGE_REQUIRED_CAPABILITIES=objectLock` for immutable backups), `StorageStartupCapabilityReporter` fails fast at startup with `UnsupportedCapabilityException` naming `garage` and the missing capabilities.
4. **Bootstrap Degradation (`S3BucketBootstrap`)**:
   - Creates missing buckets via standard S3 `HeadBucket` / `CreateBucket` APIs (zero `mc` dependency).
   - Skips `PutBucketPolicy` on Garage with `BootstrapResult.PolicyStatus.SKIPPED_UNSUPPORTED` and an explicit `WARN` log.

### 1.2 Ceph RGW Profile & Single-Node Demo Container (`v_sketch` §3, §5, §8 Exception E4)

**Decision (`HEAVY_SINGLE_NODE_DEMO_ONLY` Footprint Classification)**:
1. **Capability Profile**: `StorageBackendProfile` for `ceph` advertises all eight capabilities (`objectLock=true`, `versioning=true`, `presignGet=true`, `presignPut=true`, `multipart=true`, `bucketNotifications=true`, `bucketPolicy=true`, `anonymousRead=true`), `defaultPathStyle=true`, and `PublicBucketReadMode.DIRECT_PUBLIC_URL`.
2. **Operational Posture**: Ceph RGW carries high operational overhead on single-host installations (`OperationalFootprint.HEAVY_SINGLE_NODE_DEMO_ONLY`). The `storage-ceph` Compose profile runs a digest-pinned single-node `quay.io/ceph/demo` container (`ceph-rgw`, loopback-bound `127.0.0.1:8000:8000`, `mem_limit: 2g`, `cpus: 2.0`, `pids_limit: 512`) strictly for local and CI contract verification; production Ceph deployments should target an external multi-node Ceph RGW cluster via `sys_oss_config.endpoint`.

---

## 2. Profile Matrix Summary (Card C Scope)

| Backend | `SMARTDOCK_STORAGE_BACKEND` | Compose Profile | Default S3 Port | Unsupported Capabilities | Public Read Mode | Operational Footprint |
|---|---|---|---|---|---|---|
| Garage | `garage` | `storage-garage` | `3900` (admin `3903`) | `objectLock`, `versioning`, `bucketNotifications`, `bucketPolicy`, `anonymousRead` | `PRESIGN_GET_DEGRADATION` | `LIGHTWEIGHT` |
| Ceph RGW | `ceph` | `storage-ceph` | `8000` | *(none — full 8/8 capability set)* | `DIRECT_PUBLIC_URL` | `HEAVY_SINGLE_NODE_DEMO_ONLY` |

---

## 3. Security & Supply-Chain Invariants

- Every container image in `deploy/docker-compose.yml` (`garage` and `ceph-rgw`) is pinned to an immutable `@sha256:<64-hex>` digest verified by `scripts/check_container_digests.py` and `scripts/check_storage_c_profiles.py`.
- Host ports bind exclusively to `127.0.0.1` (`3900`/`3903` for Garage, `8000` for Ceph RGW demo).
- Health checks are backend-neutral (`http://127.0.0.1:3903/health` for Garage container, `http://127.0.0.1:8000/` for Ceph RGW container, and signed S3 `HeadBucket` in `S3CompatibleAdapter.health()`); neither invokes `/minio/health/live`.
- `StorageHexagonalArchitectureTest` enforces zero `software.amazon.awssdk..` dependencies outside `org.dromara.common.oss.adapter.s3..` and zero `io.minio..` dependencies across the codebase.
