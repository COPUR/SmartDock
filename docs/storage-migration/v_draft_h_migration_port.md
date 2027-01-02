# Storage Migration Card H — Per-Bucket Temporary Migration Port (`v_draft` -> `MVP v0.1`, SMD-52)

## 1. Scope & Lifecycle
- **Card**: `SMD-52` (`UC-SMD-BACKLOG` / `SMD-FS-BACKLOG` / `SMD-F-52`)
- **Lifecycle**: `v_sketch` §12.2 & §10 -> `v_draft` -> `MVP v0.1`
- **Dependencies**:
  - Builds directly on **Card G (`SMD-51`)** (`StorageProfileRegistry`, `StorageBindingRegistry`, `PublicOssReadRouter`).
  - Reuses the pinned `rclone/rclone:1.69.1@sha256:07731a6bb8beac6bfacbd525e04ffdc7fc5fb696303d8e2badff8d9fc2d9ff9e` conventions and SHA-256 verification discipline of **Card E (`SMD-49`)**, while leaving `scripts/storage_migration_e.py` as sole owner of maintenance-window `rclone sync` migration and rollback tooling.

## 2. Decorator Architecture (`org.dromara.common.oss.migration.*`)
- `MigratingObjectStorage` implements `ObjectStoragePort` over two named profiles (`oldPort` and `newPort`) without exposing migration state or vendor SDKs to domain or service callers.
- `BucketMigrationPortManager` enforces at most one active decorator per `(tenantId, logicalBucket)` (**E20**); non-migrating buckets (e.g. `avatars` while `attachments` migrates) continue resolving directly to their standalone `ObjectStoragePort`.
- **State Machine**: `PREPARING -> DUAL_WRITE -> VERIFYING -> VERIFIED -> CUTOVER -> FINALIZING -> COMPLETED`, with `ROLLED_BACK` reachable from any active state via the single runtime setting `smartdock.storage.bindings.<bucket>.migration.direction = forward | rollback`.
- **Repeatable Spool Dual-Write**: Uploads are drained once to `RepeatableContentSpool` (computing SHA-256 in a single pass), journaled first, and replayed independently to primary and secondary so the caller's `InputStream` is never consumed twice.
- **Secondary Failure Policies (`E16`)**:
  - `async-repair` (default): Primary success returns to caller; secondary error enters `StorageMigrationJournal` repair queue with exponential backoff (`5s` base up to `15m` cap) and blocks cutover until `pendingRepairs == 0`.
  - `strict` (default for `backups`): Secondary error throws `OssException` to caller and records `INCOMPLETE` in the operation journal for idempotent reconciliation.
- **Read-Through Fallback & Optional Copy-on-Read (`E19`)**:
  - Forward reads probe `newPort` first and fall back to `oldPort` **only** on `OssObjectNotFoundException` (propagating 403/timeout/integrity errors).
  - Public `/oss/<logical-bucket>/<key>` requests route through `PublicOssReadRouter` -> `StorageBindingRegistry` -> `MigratingObjectStorage`, preserving tombstones and fallback reads.
  - When `copyOnRead=true`, fallback reads copy bytes + metadata to `newPort` with SHA-256 and generation/tombstone verification; copy errors log `WARN` and enqueue repair without failing the caller's read.
- **Idempotency, Generations, and Tombstones (`E17`, `E18`)**:
  - Monotonic `generation` per `(tenantId, logicalBucket, objectKey)` prevents stale retries, backfills, or copy-on-read passes from overwriting newer writes.
  - `operationId` deduplicates identical retries and rejects conflicting payloads.
  - Deletes record a tombstone generation first and remove from both profiles; tombstones block fallback reads and clean up racing backfill/copy-on-read writes.
  - Presigned `PUT` is disabled with `UnsupportedCapabilityException` (**E18**) while migration is active.
- **Background Backfill (`E21`)**:
  - Supports `internal` copier and `rclone` (`rclone copy --ignore-existing --checksum`, never destructive `rclone sync`), resuming from keyset checkpoints and verifying SHA-256, `Content-Type`, and metadata parity on every object.
- **Per-Bucket Cutover, 7-Day Observation & Retirement (`E22`)**:
  - `cutover()` briefly pauses writes on that logical bucket, runs `verifyForCutover()` (`0` SHA-256 mismatches, `0` missing `sys_oss` keys, `0` pending repairs, `0` tombstone violations, CoE thresholds green), promotes `newProfile` to primary, and keeps `oldProfile` as reverse-mirror secondary during the `>= 7` day observation window.
  - After observation elapses and `remainingOldProfileDbReferences == 0`, `retireDecoratorAfterObservation()` marks `COMPLETED` and unwraps the binding to `newPort` directly (without deleting old data). Post-retirement single-setting rollback is rejected under **E22** in favor of a new verified reverse migration.

## 3. PostgreSQL Schema & Low-Cardinality Metrics (§10 CoE Thresholds)
- **PostgreSQL DDL**: `backend/script/sql/migration/20270102_storage_migration_port.sql` (synced to `baseline/01_schema.sql`, `deploy/sql/initdb/01_schema.sql`, `deploy/sql/initdb/08_migrations.sql`, and `deploy/sql/verify-schema.sql`) adds tenant-scoped tables `storage_migration_bucket`, `storage_migration_generation`, `storage_migration_operation`, and `storage_migration_repair`.
- **Micrometer Metrics (`StorageMigrationTelemetry`)** (low-cardinality tags only — never `tenantId` or `objectKey`):
  - `storage_migration_dual_write_total{bucket,side,operation,result}`
  - `storage_migration_secondary_errors_total{bucket}` (CoE: `< 1%` 15m error rate)
  - `storage_migration_repair_pending{bucket}` (CoE: `0` at cutover) & `storage_migration_repair_oldest_seconds{bucket}` (CoE: `<= 1800s`)
  - `storage_migration_read_total{bucket,source}` (`new`, `fallback`, `not_found`, `tombstone`; CoE post-cutover fallback `< 0.1%`)
  - `storage_migration_copy_on_read_total{bucket,result}`
  - `storage_migration_backfill_objects{bucket,state}`
  - `storage_migration_checksum_mismatch_total{bucket}` (CoE: `0` at final verify)
  - `storage_migration_tombstones{bucket}` (CoE: `0` tombstone violations)
  - `storage_migration_write_latency_seconds{bucket}` (CoE: p95 overhead `<= +50%`)
