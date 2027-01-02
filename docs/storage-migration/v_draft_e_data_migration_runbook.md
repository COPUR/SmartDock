# Storage Migration E (`v_draft` -> MVP `v0.1`): Data Migration Tooling & Operator Runbook

- **Card / Traceability**: `SMD-49` / `UC-SMD-BACKLOG` / `SMD-FS-BACKLOG` / `SMD-F-49`
- **Upstream Sketch**: `docs/storage-migration/v_sketch.md` (§4, §6, §9, §10 CoE thresholds)
- **Stage**: `v_sketch` -> `v_draft` -> MVP `v0.1`
- **Gherkin Specification**: `features/backlog/smd_49.feature`
- **Tooling**:
  - Orchestrator CLI & verification engine: `scripts/storage_migration_e.py`
  - Operator shell wrapper: `deploy/scripts/migrate-storage.sh`
  - Backend short write-freeze guard: `StorageWriteFreezeGuard` (`smartdock.storage.write-freeze` / `SMARTDOCK_STORAGE_WRITE_FREEZE`)
  - CI policy & runbook gate: `scripts/check_storage_e_migration.py` (wired into `scripts/ci_gate.py`)

---

## 1. Architecture & Safety Invariants (`v_draft` Decisions)

1. **Zero Data Loss & Checksum-First Verification**:
   - Multipart S3 uploads produce composite ETags (`<md5>-<parts>`) rather than pure content hashes; therefore every sync, verification, and rollback copy runs with `--checksum` and explicit SHA-256 content verification (`rclone check --checksum`).
   - Cutover is **hard-blocked** (`MigrationGateError`) unless `verification.json` exists and reports `passed: true` with `0` checksum differences, `0` object count / byte-size drift, `0` missing `sys_oss` database keys, matching sample SHA-256 digests, and `0` failed smoke steps.
2. **Short Write Freeze Without Read Downtime**:
   - During `final-sync`, `cutover`, or `rollback`, enabling `SMARTDOCK_STORAGE_WRITE_FREEZE=true` (`smartdock.storage.write-freeze=true`) activates `StorageWriteFreezeGuard` in `SysOssServiceImpl`, rejecting new uploads and deletes fail-closed while keeping attachment downloads, previews, and `/oss/` reads live.
3. **Public URL Continuity (`/oss`) & Atomic Cache Clear**:
   - Cutover updates `sys_oss_config.endpoint` and `deploy/frontend/nginx.conf` (`location /oss/ -> proxy_pass http://<target>/;`) **without** changing `sys_oss_config.domain` (`${SMARTDOCK_PUBLIC_URL}/oss`), so every existing `/oss/smartdock/<key>` URL continues resolving transparently.
   - Immediately after updating `sys_oss_config`, Redis keys `global:sys_oss:default_config` and `global:sys_oss_config*` are deleted so `OssFactory` rebuilds its cached client against the new endpoint.
4. **Read-Only Observation Window (`>= 7` Days) & Non-Destructive Rollback (`<= 15` Minutes)**:
   - Source data is **never deleted** during cutover or before the `>= 7`-day observation window expires (`enter_observation_window` fails closed if `days < 7` and emits a read-only `s3:GetObject` / `s3:ListBucket` bucket policy).
   - If rollback is triggered during the observation window, `execute_rollback` enables the short write freeze, copies post-cutover objects written to the target back to the source via **non-destructive `rclone copy --checksum`** (never `rclone sync`, preserving pre-existing source data), verifies zero checksum drift via `rclone check --checksum`, restores `sys_oss_config.endpoint` and nginx `/oss/` upstream to the source, clears Redis OSS caches, and releases the write freeze within the CoE `<= 15` minute target.
5. **Secret Hygiene & Pinned Container Digest**:
   - Access keys and secret keys are read exclusively from `0600` config files / `.env` and are never passed on CLI command lines or written into `state/storage-migration/*.json`.
   - When host `rclone` is absent, containerized runs pin `rclone/rclone:1.69.1@sha256:07731a6bb8beac6bfacbd525e04ffdc7fc5fb696303d8e2badff8d9fc2d9ff9e`.

---

## 2. CoE Gate Thresholds (Enforced by Tooling)

| Metric | CoE Threshold (`v_sketch` §10) | Enforcement if Violated |
| :--- | :--- | :--- |
| `rclone check --checksum` diff count | `0` | Cutover / rollback completion blocked (`MigrationGateError`) |
| Object count & total byte parity | `source == target` | Verification fails (`passed = false`), cutover blocked |
| `sys_oss` DB <-> target bucket missing keys | `0` | Verification fails (`passed = false`), cutover blocked |
| Sample SHA-256 mismatch count | `0` | Verification fails (`passed = false`), cutover blocked |
| Observation window duration | `>= 7` days (source read-only) | `observation` command fails closed if `< 7` days |
| Rollback duration target | `<= 15` minutes | Single `migrate-storage.sh rollback` command + `apply-cutover-db-cache` |

---

## 3. Step-by-Step Operator Runbook

### Phase 0 — Preparation
1. Provision the target backend profile (e.g., `seaweedfs:8333` or `silo:9000`), ensure the target `smartdock` bucket exists, and verify target health.
2. Create a `0600` rclone configuration file (`deploy/state/rclone.conf`, gitignored) defining `[source]` and `[target]` S3 remotes (`provider = Other`, `env_auth = false`), or mount local bucket mirror paths for dry-run rehearsal.

### Phase 1 — Initial Online Sync (`initial-sync`, Writes Open)
```bash
bash deploy/scripts/migrate-storage.sh initial-sync \
  --source-dir deploy/data/minio/smartdock \
  --target-dir deploy/data/seaweedfs/smartdock \
  --state-dir deploy/state/storage-migration \
  --transfers 8
# Live S3 remote equivalent:
# rclone sync source:smartdock target:smartdock --checksum --transfers 8 --fast-list --metadata
```

### Phase 2 — Pre-Cutover Incremental Sync (`incremental-sync`, Writes Open)
Run right before the maintenance pause to shrink the remaining delta to seconds:
```bash
bash deploy/scripts/migrate-storage.sh incremental-sync \
  --source-dir deploy/data/minio/smartdock \
  --target-dir deploy/data/seaweedfs/smartdock \
  --state-dir deploy/state/storage-migration
```

### Phase 3 — Short Write Freeze & Final Delta Sync (`write-freeze` + `final-sync`)
1. Enable the short write freeze (`StorageWriteFreezeGuard` rejects new uploads/deletes while downloads stay online):
   ```bash
   bash deploy/scripts/migrate-storage.sh write-freeze --enable \
     --env-file deploy/.env \
     --state-dir deploy/state/storage-migration
   ```
2. Run the final delta sync (fails closed if write freeze is not active):
   ```bash
   bash deploy/scripts/migrate-storage.sh final-sync \
     --source-dir deploy/data/minio/smartdock \
     --target-dir deploy/data/seaweedfs/smartdock \
     --state-dir deploy/state/storage-migration
   ```

### Phase 4 — Five-Fold Verification (`verify`)
1. Export active `sys_oss` object keys from PostgreSQL:
   ```bash
   bash deploy/scripts/migrate-storage.sh export-sys-oss-keys \
     deploy/state/storage-migration/sys_oss_keys.txt
   ```
2. Run the five-fold verification (`rclone check --checksum`, object count & byte-size parity, `sys_oss` key reconciliation, sample SHA-256 comparison, and the 6-step application smoke report covering `upload`, `download`, `anonymous_oss_read`, `private_presign_get`, `delete`, and `assistant_text_extract`):
   ```bash
   bash deploy/scripts/migrate-storage.sh verify \
     --source-dir deploy/data/minio/smartdock \
     --target-dir deploy/data/seaweedfs/smartdock \
     --sys-oss-keys deploy/state/storage-migration/sys_oss_keys.txt \
     --bucket smartdock \
     --sample-size 20 \
     --smoke-report deploy/state/storage-migration/smoke.json \
     --state-dir deploy/state/storage-migration
   ```

### Phase 5 — Cutover (`cutover` + Cache Clear)
Only when `verify` exits `0` (`verification.json` -> `"passed": true`):
```bash
bash deploy/scripts/migrate-storage.sh cutover \
  --state-dir deploy/state/storage-migration \
  --env-file deploy/.env \
  --nginx-conf deploy/frontend/nginx.conf \
  --source-endpoint minio:9000 \
  --target-endpoint seaweedfs:8333 \
  --target-backend seaweedfs

# Apply SQL to PostgreSQL, purge Redis keys (global:sys_oss:default_config & global:sys_oss_config*), and reload nginx:
bash deploy/scripts/migrate-storage.sh apply-cutover-db-cache \
  deploy/state/storage-migration/cutover.sql
```

### Phase 6 — Observation Window (`observation`, Source Read-Only >= 7 Days)
Keep the source backend online in **read-only mode** for at least 7 days (`s3:GetObject`, `s3:ListBucket` only; zero source deletion):
```bash
bash deploy/scripts/migrate-storage.sh observation \
  --state-dir deploy/state/storage-migration \
  --bucket smartdock \
  --days 7
```

### Phase 7 — Rollback Including Post-Cutover Writes (`rollback`)
If elevated 5xx errors (`>= 0.5%`) or backend faults occur during the observation window:
1. Execute `rollback` (automatically enables write freeze, copies post-cutover target writes back to source via `rclone copy --checksum`, verifies zero SHA-256 mismatch via `rclone check --checksum`, reverts `nginx.conf` & `.env`, emits `rollback.sql`, and releases write freeze):
   ```bash
   bash deploy/scripts/migrate-storage.sh rollback \
     --source-dir deploy/data/minio/smartdock \
     --target-dir deploy/data/seaweedfs/smartdock \
     --state-dir deploy/state/storage-migration \
     --env-file deploy/.env \
     --nginx-conf deploy/frontend/nginx.conf \
     --source-backend minio
   ```
2. Apply `rollback.sql`, clear Redis OSS caches, and reload nginx:
   ```bash
   bash deploy/scripts/migrate-storage.sh apply-cutover-db-cache \
     deploy/state/storage-migration/rollback.sql
   ```
