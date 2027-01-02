# Storage Migration F (`v_draft` -> MVP `v0.1`): Shared S3 Contract Test Matrix

- **Card / Traceability**: `SMD-50` / `UC-SMD-BACKLOG` / `SMD-FS-BACKLOG` / `SMD-F-50`
- **Upstream Sketch**: `docs/storage-migration/v_sketch.md` (§5 Test Coverage Plan, §6 Gherkin, §8 E4–E8/E11, §10 CoE Thresholds)
- **Stage**: `v_sketch` -> `v_draft` -> MVP `v0.1`
- **Gherkin Specification**: `features/backlog/smd_50.feature`

---

## 1. Test Matrix Architecture & Cost Guardrails (`v_draft` Lock-In)

1. **One Shared Vendor-Neutral S3 Contract Suite (`StorageContractSuiteTest`)**:
   - Exercises `ObjectStoragePort` and `S3CompatibleAdapter` over real HTTP wire requests without any vendor SDK (`StorageHexagonalArchitectureTest` enforces `0` `io.minio..` imports and confines `software.amazon.awssdk..` to `org.dromara.common.oss.adapter.s3..`).
   - Contract assertions verified on every run:
     - Backend-neutral S3 bucket provisioning (`CreateBucket` + `PutBucketPolicy`, zero `mc` CLI dependency)
     - Health check (`s3:HeadBucket`)
     - `PutObject` with explicit `Content-MD5` integrity digest and `path-style` addressing
     - `HeadObject` (`exists`) and `GetObject` streaming read
     - Anonymous HTTP `GET` via the nginx `/oss/<bucket>/<key>` read-only proxy path
     - `Presigned GET` (`120s` TTL) signed against the `/oss` domain `Host` header (eliminating signature-mismatch exception `E8`)
     - `Multipart` / `S3TransferManager` large stream upload (`256 KiB`+)
     - `DeleteObject` and post-delete `404` cleanup verification
2. **Cheap Per-PR Execution (`--mode pr`, CoE Budget `<= 5 minutes`)**:
   - `python3 scripts/storage_contract_matrix.py --mode pr` and `StorageCapabilityRegistry` (`VerificationTier.PER_PR_CONTRACT`) schedule **only `seaweedfs` (`--profile storage-seaweedfs`)** as the live per-PR container contract target.
   - In unit/PR CI without Docker daemon privileges, `StorageContractSuiteTest` runs the exact wire contract against its embedded loopback S3 + nginx `/oss/` proxy server in `< 2 seconds`, and switches seamlessly to a live container when `SMARTDOCK_CONTRACT_S3_ENDPOINT` is set.
3. **Full Nightly Contract Matrix (`--mode nightly`, CoE Budget `<= 45 minutes`)**:
   - `python3 scripts/storage_contract_matrix.py --mode nightly` schedules all seven self-hosted backends via `@sha256`-pinned, `127.0.0.1`-bound Compose profiles in `deploy/docker-compose.yml`:
     - `seaweedfs` (`storage-seaweedfs`, `chrislusf/seaweedfs:4.59@sha256:99e4fa17...`)
     - `rustfs` (`storage-rustfs`, `rustfs/rustfs:v1.0.0-rc.5@sha256:b7014e0c...`)
     - `garage` (`storage-garage`, `dxflrs/garage:v2.1.0@sha256:4c9b34c1...`)
     - `ceph` (`storage-ceph`, single-node demo container `quay.io/ceph/demo:latest-squid-devel@sha256:a900f003...`, `mem_limit: 1536m`, `cpus: 1.5`)
     - `silo` (`storage-silo`, `pgsty/silo:RELEASE.2026-12-26T00-00-00Z@sha256:4689cece...`)
     - `minio-els` (`storage-minio-els`, `${MINIO_ELS_IMAGE:-pgsty/minio@...}`)
     - `minio` (`minio-transition`, `pgsty/minio:RELEASE.2026-02-14T12-00-00Z@sha256:00c40446...`)
   - `aws-s3` (`storage-aws-s3`) is kept in `OFFLINE_CONFIG_AND_MOCK_ONLY` mode (`deploy.replicas: 0` + `AwsS3CiTrafficGuard`) to guarantee **$0 paid cloud test traffic**.
4. **Capability Expectations, Graceful Degradation, Migration Drill, and Turkish (`tr_TR`) UI Journey**:
   - Parameterized tests across all 8 `StorageBackendType` values verify `100%` startup `WARN` visibility when optional capabilities are absent (e.g. `Garage` degrading public policy to 120s presigned GET) and fail-fast `UnsupportedCapabilityException` when `SMARTDOCK_STORAGE_REQUIRED_CAPABILITIES` demands an unsupported capability.
   - `run_migration_and_rollback_drill` executes an automated `MinIO -> SeaweedFS` initial sync, delta write + final sync, checksum & `sys_oss` reconciliation, cutover, post-cutover target write, and non-destructive rollback copy (`0` checksum differences).
   - `verify_ui_storage_journey` validates frontend OSS upload, download, preview, delete, and Turkish (`tr_TR`) localization wiring (`PHRASES_TR` & `system.tr_TR.ts`).

---

## 2. Execution Commands

```bash
# 1. Per-PR contract suite + capability/degradation + migration drill + tr_TR UI check (<= 5 minutes)
python3 scripts/storage_contract_matrix.py --mode pr
mvn -f backend/pom.xml -B -DskipTests=false -Dsurefire.groups=local -pl ruoyi-common/ruoyi-common-oss -am test

# 2. Nightly full backend matrix plan & verification (<= 45 minutes; Ceph single-node demo container)
python3 scripts/storage_contract_matrix.py --mode nightly --work-dir .workshop/tmp/nightly-storage-matrix

# 3. Run live contract suite against any active Compose profile (example: SeaweedFS or Ceph demo)
docker compose -f deploy/docker-compose.yml --profile storage-seaweedfs up -d seaweedfs
SMARTDOCK_CONTRACT_BACKEND=seaweedfs SMARTDOCK_CONTRACT_S3_ENDPOINT=127.0.0.1:8333 \
  mvn -f backend/pom.xml -B -DskipTests=false -Dsurefire.groups=local -pl ruoyi-common/ruoyi-common-oss -am test -Dtest=StorageContractSuiteTest
```
