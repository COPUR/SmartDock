[中文](postgresql-18-feature-adoption.md) | **English** | [Türkçe](postgresql-18-feature-adoption.tr.md)

# PostgreSQL 17 -> 18 Release-Notes Diff and Feature-Adoption Record (SMD-38)

- **Upgrade Scope**: `postgres:17-alpine` -> `postgres:18-alpine@sha256:8b91ad9fee480dd9c050dd82285299bd6922db2a7cf19afb00fdb936ec561ce5` (PostgreSQL 18.7)
- **Traceability**: `SMD-38` / `UC-SMD-07` / `SMD-FS-07` / `SMD-F21`
- **Verification Gate**: `scripts/check_pg18_adoption.py` (enforced by `scripts/ci_gate.py`)

## 1. PostgreSQL 17 -> 18 Release-Notes Diff & Feature-Adoption Matrix

| PostgreSQL 18 Capability | Upstream Change Summary (17 -> 18) | SmartDock Decision | Engineering Rationale |
|---|---|---|---|
| **Asynchronous I/O (`io_method`)** | Introduces an asynchronous I/O subsystem (`io_method = worker \| io_uring \| sync`, defaulting to `worker`) accelerating sequential scans, bitmap heap scans, and `VACUUM` read-ahead. | **Adopted (default `io_method=worker`)** | Gains non-blocking read-ahead out of the box inside standard unprivileged Docker containers without requiring `io_uring` seccomp relaxations or elevated Linux capabilities. |
| **B-tree Skip Scan & Planner Improvements** | Enables multicolored B-tree index scans when leading index columns have low cardinality and equality predicates are omitted on the leading prefix, alongside virtual generated columns as the new default for generated columns. | **Adopted (transparent engine upgrade)** | Directly benefits SmartDock's multi-tenant composite indexes `(tenant_id, ...)` during cross-tenant administrative analytics and background maintenance scans without schema rewrites. |
| **Native UUIDv7 (`uuidv7()`)** | Adds RFC 9562 timestamp-ordered `uuidv7()` generation natively in SQL without extensions. | **Justified No-Adoption for Primary Keys** | SmartDock's cross-stack architectural contract enforces 64-bit Snowflake `ASSIGN_ID` (`bigint`) primary keys across all MyBatis-Plus entities and JavaScript string-serialized IDs. Replacing `bigint` primary keys would break foreign-key joins and public API contracts; `uuidv7()` remains available as an SQL function for optional external correlation tokens only. |
| **`RETURNING` with `OLD` and `NEW` Aliases** | Allows `INSERT`, `UPDATE`, `DELETE`, and `MERGE` `RETURNING` clauses to project both pre-change (`OLD.*`) and post-change (`NEW.*`) row values in a single round-trip. | **Deferred in Application SQL** | Current `RunLedgerService` and profile state-transition SQL statements only project terminal state columns and remain portable across existing MyBatis-Plus mappers and `pgjdbc` 42.7.x prepared statements. Marked as an approved pattern for future delta-audit queries once all environments run PostgreSQL 18+. |
| **Docker Major-Version `PGDATA` Layout (`/var/lib/postgresql`) & `pg_upgrade`** | Official `postgres:18` / `postgres:18-alpine` container images set `VOLUME /var/lib/postgresql` and `PGDATA=/var/lib/postgresql/18/docker` (`pg_ctlcluster`-compatible layout), failing closed if data is mounted at the legacy `/var/lib/postgresql/data` path. `pg_upgrade` also preserves optimizer statistics across major upgrades. | **Adopted (`./data/postgres:/var/lib/postgresql`)** | `deploy/docker-compose.yml` mounts `./data/postgres:/var/lib/postgresql` so PostgreSQL 18 stores cluster files cleanly under `18/docker` and future major upgrades can run `pg_upgrade --link` inside a single mount boundary. |
| **Checksums Enabled by Default (`initdb`)** | `initdb` now enables data-page checksums by default (`--data-checksums`), surfacing silent storage corruption early. | **Adopted** | Fresh SmartDock installations automatically initialize with data-page checksums enabled on first container boot. |

## 2. Compatibility Verification Summary

1. **Bootstrap & Baseline SQL (`deploy/sql/initdb/`)**: All eight default initialization scripts (`00_extensions.sql`, `01_schema.sql`, `02_reference.sql`, `03_identity.sql`, `04_role_menu.sql`, `06_profile_protocol.sql`, `07_analytics.sql`, `08_migrations.sql`) execute cleanly with zero errors on `postgres:18-alpine`, keeping `05_demo_data.optional.sql` isolated outside `/docker-entrypoint-initdb.d`.
2. **Schema Audit (`deploy/sql/verify-schema.sql`)**: Returns 0 missing tables/columns across `public` and `agentscope` schemas and confirms `Asia/Shanghai` (`GMT+8`) session time zone alignment.
3. **JDBC & Persistence (`RunLedgerRealDbTest`)**: Verified against a live PostgreSQL 18 instance over `pgjdbc`, covering optimistic CAS run finalization, tenant isolation predicates, `COALESCE` updates, and `RETURNING` guards.

## 3. PostgreSQL 17 -> 18 Operator Upgrade Runbook

Because PostgreSQL major versions have distinct on-disk catalog formats—and Docker's official PostgreSQL 18 image moves container storage from `/var/lib/postgresql/data` to `/var/lib/postgresql` (`18/docker`)—existing PostgreSQL 17 Compose deployments MUST NOT simply swap the image tag over an unmigrated `deploy/data/postgres` directory. Follow the dump-and-restore procedure below:

1. **Export a verified custom-format backup while PostgreSQL 17 is still running**:
   ```bash
   cd /opt/smartdock/deploy
   bash scripts/backup.sh backups/pre-pg18-upgrade.dump
   ```
2. **Stop application and database containers and archive the PostgreSQL 17 data directory**:
   ```bash
   docker compose stop backend converter postgres
   docker compose rm -f postgres
   mv data/postgres "data/postgres-pg17-bak-$(date +%Y%m%d-%H%M%S)"
   mkdir -p data/postgres
   ```
3. **Pull/apply the updated `deploy/docker-compose.yml` (`postgres:18-alpine@sha256:...` mounted at `/var/lib/postgresql`) and start PostgreSQL 18**:
   ```bash
   docker compose up -d postgres
   ```
4. **Restore the pre-upgrade `pg_dump` backup via `pg_restore` (`restore-db.sh --recreate`) and run full verification**:
   ```bash
   bash scripts/restore-db.sh --yes --recreate --no-start backups/pre-pg18-upgrade.dump
   docker compose up -d backend frontend
   bash scripts/verify.sh
   ```
5. **Rollback**: Stop containers, restore the archived `data/postgres-pg17-bak-*` directory back to `data/postgres` alongside the previous release's `deploy/docker-compose.yml`, and run `docker compose up -d`.
