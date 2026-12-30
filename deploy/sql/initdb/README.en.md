[中文](README.md) | **English** | [Türkçe](README.tr.md)

# initdb (Automatic Database Initialization on First Startup)

`docker-entrypoint-initdb.d` executes only once, in filename order, when the **data directory is empty**. The execution order follows the prefixes:

| File | Source | Description |
|------|------|------|
| `00_extensions.sql` | Newly written | `pg_trgm` |
| `01_schema.sql` | Verbatim from `backend/script/sql/baseline/` | Business tables + `agentscope` schema |
| `02..04` | Same as above | Reference data / identity blocks / role menus |
| `05_demo_data.optional.sql` | Same as above | Optional demo data: four demo accounts (with default passwords) and one demo task; **not mounted into initdb by default** (Compose only mounts it to `/opt/smartdock/demo/`); run `psql -f` manually when a demo is needed |
| `06/07` | Same as above | Profile protocol / Analytics Center |
| `08_migrations.sql` | `backend/script/sql/migration/*.sql` merged in filename order (preceded by a separator line per file) | **Must run** |

## How to Stay Consistent with the Authoritative SQL

This directory is assembled by copying: 01..07 copy the baseline, and 08 merges the migrations directory. Without verification after copying, it drifts out of sync—in a live test on 2026-12-06,
the baseline in the deployment package was missing 1 table (`ai_search_service`) compared to the authoritative SQL, while 08 was missing 5 migrations and contained a 95-line handwritten section:
anyone deploying from these instructions ended up with a database missing a table, failing only when the backend queried that table.

This consistency is enforced by the backend test `DeploySqlSyncTest` (`backend/ruoyi-admin/src/test/java/org/dromara/test/deploy/`),
which runs every time in the `local` group. If it fails, the deployment package has fallen behind `backend/script/sql/`: the error message states which file diverged (and for 08, pinpoints the first mismatched line number).
Regenerate it following the three rules below, and **do not manually edit anything else in this directory**:

- 01..07 = verbatim copies of the same-named files in `backend/script/sql/baseline/`;
- 08 = the existing file header (kept as is) + `backend/script/sql/migration/*.sql` in filename order, each preceded by a single line
  `-- ===================== <filename> =====================` followed by its verbatim content; not a single extra character after the first separator line—
  inserting a handwritten block between two migrations or appending one at the end will also fail the test;
- Expected table list in `../verify-schema.sql` = all tables created in baseline 01 + 07.

## Why 08 Must Run

Starting from Batch 9 (2026-11-21), baseline 01..07 already represents the **full new-world schema** (including all tables for Analytics Center / Profile /
Automation / Memory, etc.), so this file is expected to be an entirely idempotent no-op on a brand-new database, yet it retains two purposes:
(1) incremental audit trail—providing a traceable record of how tables, columns, and indexes evolved step by step; (2) replay verification on new-naming databases—databases built from the new baseline can replay the entire file (expected to be an idempotent no-op); **do not replay this file on existing legacy-named databases (whose table names still carry dcs_)**, and always upgrade them via `2026-11-21_b9_strip_dcs_prefix.sql`. The `dcs_` prefixes in historical migrations were uniformly rewritten to the new names in Batch 9 (see
git history for the original text) to ensure self-consistent replay of "new baseline + this file"; existing legacy databases do not upgrade via this file, but via
`2026-11-21_b9_strip_dcs_prefix.sql`.

## Self-Check

```bash
# Container already running
../scripts/verify-schema.sh
# Or manually
docker compose exec -T postgres psql -U postgres -d smartdock -f - < ../sql/verify-schema.sql
```

`verify-schema.sql` returning 0 rows = all tables on the checklist are present (the exact count is governed by the list in `verify-schema.sql` and is not hardcoded in this document).
The actual table count will exceed the checklist: backup tables created automatically during migrations are not on the list.

## ✅ Verification Log (2026-12-06, Fresh Database on Official PostgreSQL 17 Image)

Two disposable databases deleted immediately after use (`pgvector/pgvector:pg17`, PostgreSQL 17.11, no exposed ports), each mounted with one set of initialization scripts:

- **Before fix (the deployment package in the repository at the time)**: database initialization succeeded, but the table `ai_search_service` was missing—117 tables in public.
- **After regeneration**: `00..08` all executed in order successfully; public 118 + agentscope 8; `verify-schema.sql` returned 0 rows.
  The only table actually added in this round was `ai_search_service` (117 → 118). The 4 transformation / runtime environment tables
  (`assistant_conversion_task` / `assistant_conversion_worker` / `assistant_conversion_setting` / `assistant_runtime_setting`)
  were already in the database before the fix and remained after—do not misread those 4 tables as "newly added this time." Additionally, 08 was brought up from 66 sections to 71 sections (all migrations currently in the migrations directory).

That missing table and those omitted migrations are the exact reason the "How to Stay Consistent with the Authoritative SQL" section above exists.

## ✅ Verification Log (2026-11-21 Batch 9 Regeneration, Fresh Local PG Database)

`00..08` executed in order **all succeeded with zero conflicts** (559 statements in total in 08). `verify-schema.sql`
returned 0 missing rows: all 120 expected tables were created. Table-name residue check: tables with the `dcs_` prefix were limited to the allowlisted
`dcs_changelog` + migration-created `dcs_assistant_conversation_title_bak_*` backup tables;
in `sys_menu` permission strings/components/routes, `dcs:`/`dcs/` residue was 0; `dcs_` sequences: 0.

## ✅ Verification Log (2026-11-08, Fresh Local PG 17.10 Database, Historical Archive)

`00..08` executed in order **all succeeded with zero conflicts**. At that time, the baseline snapshot was missing the 4 batch10 tables
(analytics_rebuild_log / analytics_replay_task / analytics_visitor_first_seen /
profile_event_archive), which were filled in by 08—this gap no longer exists since the Batch 9 full baseline.

## In Case 08 Fails Midway (Theoretically Should No Longer Happen)

initdb aborts on error and **will not run again** (since the data directory is no longer empty). Resolution:

```bash
docker compose down
rm -rf ../data/postgres          # WARNING (DATA LOSS): ONLY wipe a freshly initialized empty database; NEVER run on a host with existing data
# Open 08_migrations.sql, comment out the failing statement (prefix with --), and retry
./scripts/deploy.sh
```

Each migration is originally the exact script executed against the production database; errors are usually duplicate operations caused by
"the baseline snapshot already includes this change"—simply comment out that single statement and leave all other statements untouched.

**Modify only the copy on the server; do not bring those edits back into the repository**: 08 in the repository must match the migrations directory character for character (ignoring line-ending differences), and bringing manual edits back
will cause `DeploySqlSyncTest` to fail. The permanent fix is to repair the offending migration file itself and regenerate following "How to Stay Consistent with the Authoritative SQL" above.
