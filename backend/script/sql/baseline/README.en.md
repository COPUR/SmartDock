[中文](README.md) | **English** | [Türkçe](README.tr.md)

# SmartDock Database Baseline

Installing a runnable SmartDock instance from scratch requires **PostgreSQL 17** (the baseline is exported from PG 17; it also requires the `pg_trgm` extension, created by `deploy/sql/initdb/00_extensions.sql`).

> On Windows, before executing SQL with psql, run `set PGCLIENTENCODING=UTF8` first (or `export` in Git Bash);
> otherwise, psql reads UTF-8 files using the GBK code page and randomly throws encoding errors on Chinese characters.

## Installation (Single-Pass Setup on an Empty Database)

For a fresh installation, follow the "Quick Start" section in the repository root [README](../../../../README.en.md) first: under `deploy/sql/initdb/`, execute the `00` extension, `01..04`, `06/07`, and `08_migrations.sql` (skipping 05 demo data by default). In this directory, `01..07` is the authoritative baseline source and is kept in sync with the identically named files in `deploy/sql/initdb/`.

If you install manually from this directory, execute in the following order:

```bash
# Create pg_trgm extension first (you can run deploy/sql/initdb/00_extensions.sql directly)
psql -d smartdock -f ../../../../deploy/sql/initdb/00_extensions.sql
psql -d smartdock -f 01_schema.sql      # Business tables + standalone agentscope schema
psql -d smartdock -f 02_reference.sql   # Framework and domain reference data (menus/dicts/model catalog/profile dimensions/risk rules...)
psql -d smartdock -f 03_identity.sql    # Synthetic identity seed (tenant/dept/user/role/OSS/wallet)
psql -d smartdock -f 04_role_menu.sql   # Role-to-menu bindings
psql -d smartdock -f 06_profile_protocol.sql     # Profile event protocol & built-in event schemas (idempotent)
psql -d smartdock -f 07_analytics.sql            # Analytics center: sessions/daily rollups/funnels (idempotent)
# Run 05_demo_data.optional.sql ONLY when demo data is needed: 4 demo accounts + 1 demo task; skip in production
psql -v ON_ERROR_STOP=1 -d smartdock -f ../../../../deploy/sql/initdb/08_migrations.sql
```

Notes:

- Starting from Batch 9 (2026-11-21), `01..07` contains the full schema (including all tables for Analytics Center, Profiles, Automation, Memory, etc.), and its table set matches the list in `deploy/sql/verify-schema.sql`.
- `08_migrations.sql` is the merged version of `backend/script/sql/migration/*.sql` concatenated in filename order; on a fresh baseline, all statements are currently expected to be idempotent no-ops, but it must still be executed in order so future incremental migrations are not missed.
- Run the self-check after installation (from the repository root):

```bash
psql -U postgres -d smartdock -f deploy/sql/verify-schema.sql
```

0 rows of output = all tables on the list are present (the table count is governed by that list rather than hardcoded in this document). The actual table count may exceed the list: backup tables created automatically during migrations are not on the list.

## Upgrading an Existing Database

**Do not re-run the baseline on a database that already contains data.** After backing up, execute the incremental scripts under `../migration/` added since the last upgrade in **filename date order** (the scripts are idempotent and safe to replay in order):

```bash
# Example: for an older database that has never run incremental migrations, apply all scripts under migration/ in filename order
for f in ../migration/*.sql; do
  psql -v ON_ERROR_STOP=1 -d smartdock -f "$f" || break
done
```

When upgrading a legacy database with old naming (where table names still carry the `dcs_` prefix), do not replay the merged script; follow `2026-11-21_b9_strip_dcs_prefix.sql` instead. See [initdb instructions](../../../../deploy/sql/initdb/README.en.md) for details.

The vast majority of upgrade scripts only add columns, tables, indexes, or permissions; data-cleanup exceptions to note:

- `2026-10-23_drop_external_collect.sql` drops the two tables for external website integration
  (`analytics_site` / `analytics_collect_log`; the corresponding feature was retired on 2026-10-23,
  so confirm that external integration data is no longer needed before running it).
- `2026-10-30_drop_legacy_sys_notice_seed.sql` deletes the two 2018 demo announcements bundled with the framework
  (matching criteria: id is 1/2 + default tenant + title contains `2018-07-01`; user-created announcements are unaffected),
  and removes orphaned read records whose corresponding announcements no longer exist.
- `2026-10-30_assistant_title_fragment_cleanup.sql` sets JSON fragments in AI session titles to NULL
  (backing up all matched rows into table `dcs_assistant_conversation_title_bak_20261030` before execution).

## Initial Setup Accounts

The production baseline **does not preconfigure any accounts**. After setting up an empty database, open `/bootstrap` (visiting the login page for the first time redirects there automatically),
and create the first owner account using the bootstrap password `smartdock.bootstrap.token` / `SMARTDOCK_BOOTSTRAP_TOKEN` (length ≥ 16);
this account is required to change its password upon first login.

Demo accounts (`admin` / `user001~user003`, default password `admin123`) reside in `05_demo_data.optional.sql`
and are not loaded by default; the demo seed scripts depend on these four accounts.

## Role Set

- `1` Super Administrator (superadmin)
- `5` Member (member): To-dos/Messages/Kanban + AI Assistant suite
- `6` Tenant Administrator (tenant_admin): All Member permissions + Task Management/Review Queue/User Profiles
- `7` File Reviewer (file_reviewer): File Security Review suite

## Notes

- All organizations, personnel, and contact details are **synthetic demo data**; OSS keys are placeholders.
- AI provider integrations (`ai_provider_access` / `ai_config`) **contain no seed data**—after installation, enter your own API Key in
  Enterprise Admin under "Platform Operations → Platform Settings → AI Models & Keys"; the web search Key via `sys_config` is likewise configured post-installation.
- Additional database requirement for application startup: the `agentscope` schema (already created in 01).
- File responsibilities: `01..07` + `05_demo_data.optional.sql` in this directory are the authoritative sources; `deploy/sql/initdb/` is the first-boot deployment package (adding `00_extensions.sql` and the merged migrations file `08_migrations.sql`). `01..07` on both sides is kept in sync by `DeploySqlSyncTest`.
