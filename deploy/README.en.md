[中文](README.md) | **English** | [Türkçe](README.tr.md)

# SmartDock Deployment Package

This deployment package = **single-host Docker Compose five-service stack (postgres / redis / minio / backend / frontend) + optional OpenSandbox sandbox + a set of repeatable install/upgrade/backup/cleanup/uninstall scripts + installation guide** (the document conversion worker `converter` is an optional profile, not started by default).
This project uses **PostgreSQL 17**; the frontend gateway does not include the monitor / warm-flow route segments.

## Table of Contents

```
deploy/
├── docker-compose.yml                  # Core 5 services; --profile tools starts OpenSandbox; --profile conversion starts document conversion
├── docker-compose.cloud-sandbox.yml    # Cloud OpenSandbox override: bridge mode, binds 8080 only on 172.17.0.1
├── .env.example                        # Config template (install.sh generates random keys into .env on fresh install)
├── ops/logrotate-smartdock             # Host logrotate template (installed to /etc/logrotate.d/smartdock by install.sh)
├── sql/
│   ├── initdb/                 # Auto-run on first start: 00 extensions + 01..04 baseline + 06/07 + 08 merged migrations (05 demo data skipped by default)
│   └── verify-schema.sql       # Schema self-check (0 rows output = all 154 listed tables present)
├── scripts/
│   ├── install.sh                      # Production first install: verify keys -> start core 5 -> create bucket/sync OSS -> start sandbox -> install cron/logrotate -> verify
│   ├── upgrade.sh                      # Upgrade/rollback: verify package -> backup -> single-tx SQL -> swap jar/dist -> verify; --rollback restores snapshot
│   ├── backup.sh                       # Database backup + N-day retention (default 7; cron daily at 03:00)
│   ├── verify.sh                       # Unified verification: keys/containers/schema/timezone/OSS/ports/sandbox/logrotate
│   ├── cleanup.sh                      # Safe cleanup (dry-run by default; --apply deletes): old backups/temp packages/dangling images & build cache
│   ├── remove.sh                       # Stop / uninstall / purge runtime data (--purge requires --yes)
│   ├── dump-db.sh                      # Atomic backup of running database (verified before writing to disk)
│   ├── restore-db.sh                   # Restore backup; supports --yes / --recreate / --no-start
│   ├── export-remote-db.sh             # Export from any reachable PostgreSQL host (for cross-host migration)
│   ├── dump-data.js                    # Data-only export fallback when pg_dump is unavailable
│   ├── verify-schema.sh                # Legacy schema + seed verification entry point (kept for compatibility)
│   ├── lib.sh                          # Shared script helper functions
│   ├── package.ps1 / package.sh        # Build release package: pin commit record + manifest/md5/LF normalization + strip local secrets
│   └── deploy.sh                       # Legacy manual startup script (use install.sh for new installations)
├── backend/Dockerfile                  # JDK21 + GMT+8 + UTF-8 + exec as PID 1 (skips docker CLI when INSTALL_DOCKER_CLI=false)
├── frontend/{Dockerfile,nginx.conf}    # Port 80 gateway + /prod-api reverse proxy + /oss/ read-only MinIO proxy + login rate limit & security headers
└── data/ logs/ backups/ update/ state/ # Runtime-generated directories (gitignored)
```

## Quick Start (Fresh Cloud Server, `/opt/smartdock` Recommended)

```bash
# 0) Server must already have Docker 24+ and Compose v2 (script only checks; does not install Docker or modify cloud security groups)
# Firewall / security group: allow ONLY ports 22 and 80; NEVER expose 5432 / 6379 / 9000 / 9001 / 8080 to the public internet (use an SSH tunnel for 9001)

# 1) Upload release tarball and extract to /opt/smartdock
mkdir -p /opt/smartdock
tar -xzf smartdock-<date>.tar.gz -C /opt/smartdock --strip-components=1
cd /opt/smartdock/deploy

# 2) One-command first install (generates strong random passwords/keys into .env if missing; never prints secrets; sandbox enabled by default)
#    Before using an external knowledge base, add SMARTDOCK_KB_CREDENTIAL_KEY to .env (must differ from the first two keys)
#    If container image builds are slow, pass a package mirror hostname first:
#    TOOLS_APT_MIRROR=mirrors.aliyun.com bash scripts/install.sh --public-url http://<public-ip-or-domain>
bash scripts/install.sh --public-url http://<public-ip-or-domain>[:port]

# 3) Create the first owner account: open http://<IP>/bootstrap in a browser
#    One-time token is in deploy/.env as SMARTDOCK_BOOTSTRAP_TOKEN (never paste publicly; clear it and restart backend after creating owner)
```

> The production baseline **does not preconfigure any demo accounts** (no admin/admin123). When demo data is needed, run the following manually after the initial startup:
> `docker compose exec -T postgres psql -U postgres -d smartdock -f /opt/smartdock/demo/05_demo_data.optional.sql`

Fixed steps performed by the initial installation script:

1. Validate `.env`: passwords/JWT must not be default values; the two required encryption keys must be 16/24/32 characters long and distinct, and the third key for the knowledge base (if enabled) must also be valid and unique; JWT must be at least 32 characters; generate required entries such as `SMARTDOCK_CONVERTER_TOKEN`;
2. Generate `opensandbox/config.toml` (api_key synced with `.env`, allowed_host_paths=absolute path of the working directory, host_ip=172.17.0.1), build `smartdock-tools:1.0`, and write the image ID (digest) into `.env`;
3. `docker compose up -d postgres redis minio` → wait for database initialization to complete → create MinIO bucket `smartdock` (anonymous read-only download) → write back to `sys_oss_config`:
   `endpoint=minio:9000`, `domain=${SMARTDOCK_PUBLIC_URL}/oss`, `access_policy=1`, `status=0`;
4. Build and start `backend` / `frontend` (the backend image does not include the docker client);
5. Start `opensandbox` (bridge mode, port 8080 bound only to `172.17.0.1`);
6. Install `/etc/cron.d/smartdock-backup` (daily at 03:00), `/etc/cron.d/smartdock-cleanup` (Sundays at 03:30), and `/etc/logrotate.d/smartdock`;
7. Run `bash scripts/verify.sh` for acceptance verification.

### Server Directories and Data

- Service root directory: `/opt/smartdock/` (`deploy/` for orchestration and scripts, `backend/` for jar, `frontend/` for dist)
- PostgreSQL data: `deploy/data/postgres`; Redis: `deploy/data/redis`; MinIO: `deploy/data/minio`
- Session/sandbox working directory: `deploy/data/assistant-workspace` (`chown 65534:65534` during installation)
- Logs: `deploy/logs/backend` (compressed daily by logback, retained for 60 days), `deploy/logs/nginx` (logrotate, 14 days), `deploy/logs/backup.log` / `cleanup.log` (logrotate, 8 weeks)
- Container stdout: `json-file` 50m×3 per service in compose (Docker daemon is configured with the same limits)
- Backups: `deploy/backups/smartdock-YYYYmmdd-HHMMSS.dump` (retained for 7 days by default)
- Upgrade backups: `deploy/update/bak/<timestamp>/` (db.dump + previous jar/dist/state, retention controlled by cleanup.sh)

## Configuration Highlights (`.env`)

- `.env` is generated only on the server with 600 permissions and is gitignored; `.env.example` contains no real secrets or default passwords;
- `SMARTDOCK_PUBLIC_URL` is the browser-accessible base URL (without `/oss`); `sys_oss_config.domain` is automatically set to `${SMARTDOCK_PUBLIC_URL}/oss` and proxied read-only to MinIO via nginx `/oss/` (without exposing port 9000 to the public internet);
- `SMARTDOCK_JWT_SECRET` is injected from `backend/application.yml` via `${SMARTDOCK_JWT_SECRET:...}` and must be set to a random value in production (`openssl rand -hex 32`);
- `SMARTDOCK_AI_CONFIG_KEY` / `SMARTDOCK_MCP_HEADERS_KEY`: 16/24/32 printable ASCII characters, and the two keys must be different; `openssl rand -hex 16` yields a 32-character value;
- `SMARTDOCK_BOOTSTRAP_TOKEN`: random value of ≥16 characters, used by `/bootstrap` to create the initial owner; clear it and restart backend once created;
- Sandbox: leave `SMARTDOCK_RUNTIME_SANDBOX_API_KEY` empty to disable; when enabled, it must match `api_key` in `opensandbox/config.toml`, and `SMARTDOCK_RUNTIME_SANDBOX_IMAGE` must be `sha256:<64-hex-chars>` (automatically written after install.sh builds the tool image);
- Document conversion is disabled by default (`SMARTDOCK_CONVERSION_ENABLED=false`); even when disabled, `SMARTDOCK_CONVERTER_TOKEN` must still have a random value (required by compose parsing).

## Operations

```bash
cd /opt/smartdock/deploy
bash scripts/verify.sh                 # Unified verification (recommended after every upgrade, rollback, or config change)
bash scripts/backup.sh                 # Trigger an immediate backup (also scheduled daily at 03:00 via cron)
bash scripts/cleanup.sh                # Dry-run preview of cleanup candidates
bash scripts/cleanup.sh --apply        # Execute cleanup (old backups/logs/upgrade temp dirs; add --docker for dangling images & old build cache)
bash scripts/remove.sh --stop          # Stop and remove containers/networks (preserves data and .env)
bash scripts/remove.sh --purge --yes   # DESTRUCTIVE (IRREVERSIBLE): permanently deletes container volumes + data/logs/backups/update/state + .env + cron/logrotate
```

## Upgrade and Rollback

```bash
# Place the new release package (smartdock-<tag>.tar.gz or extracted directory) into deploy/update/
bash scripts/upgrade.sh deploy/update/smartdock-<tag>.tar.gz
# Or: bash scripts/upgrade.sh            # Defaults to the latest package under update/
```

`upgrade.sh` steps:

1. Verify `manifest.json` and `MANIFEST.md5` in the delivery package (per-file md5);
2. Back up the database and previous jar/dist/migration directory/state to `update/bak/<timestamp>/` before upgrading;
3. Compare `state/applied-migrations.txt` against `migrations.txt` in the new package to determine incremental SQL; strip built-in `BEGIN;/COMMIT;` statements from individual migrations and execute them combined in a single transaction (`psql --single-transaction -v ON_ERROR_STOP=1`)—on failure, the transaction automatically rolls back and the previous version keeps running;
4. Replace the jar, `frontend/dist`, `backend/script/sql`, and manifest/migration state; rebuild and start backend/frontend;
5. Wait until services are healthy, then run `verify.sh`; on failure, retain the snapshot and print the rollback command.

```bash
bash scripts/upgrade.sh --rollback <timestamp-tag|latest>   # Roll back to the specified upgrade snapshot (defaults to latest)
```

Rollback restores the previous jar/dist and migration directory/state, runs `restore-db.sh --yes --recreate` against the database (drops the database via DROP DATABASE and recreates it from the backup, returning to the exact pre-upgrade state), and then rebuilds, starts, and verifies the services.

> Upgrading deployment scripts / orchestration configs: Currently, `upgrade.sh` only replaces application artifacts (jar/dist/SQL/migration directory/manifest). If a new package modifies the `deploy/` recipe (compose/nginx/scripts), sync `deploy/` from the new package as in an initial installation (preserving existing `.env`, `data/`, `logs/`, `backups/`, `opensandbox/config.toml`, and `state/`) before running `compose up -d --build`.

## Migrating Data from an Old Database

```bash
PGPASSWORD=<old-db-password> ./scripts/export-remote-db.sh <old-db-ip> <port> smartdock_shots postgres
# On target server: start an empty database first, then restore
./scripts/restore-db.sh backups/smartdock_shots-<timestamp>.dump --yes
```

> Without a full backup, the api_key in AI model configurations and MCP request header tokens (stored as ciphertext in the database) must be re-entered in the UI.
> MinIO attachments reside in `data/minio`, while `backup.sh` backs up only the database by default; include `data/minio` in cloud disk snapshots or archive it separately as needed.

## Delivery Package Contents and Verification

`package.ps1` / `package.sh` produces `deploy/release/smartdock-<Tag>.tar.gz` (+ `.md5`), with the package root containing:

- `deploy/` (stripped of `.env`, `local-sandbox.env`, `opensandbox/config.toml`, and runtime data/logs/backups; text files normalized to LF)
- `backend/ruoyi-admin/target/ruoyi-admin.jar`, `backend/script/sql/`, `frontend/dist/`
- `manifest.json`: `tag` / `commit` / `branch` / `dirty` / `builtAt` / jar md5 / frontend index md5 / migration list
- `migrations.txt`, `MANIFEST.md5` (`md5sum -c --quiet MANIFEST.md5`)

> If the current workspace has uncommitted deployment changes, `dirty=true` records this accurately; for official releases, commit the corresponding changes before packaging.

## Troubleshooting

| Symptom | Cause / Resolution |
|------|-------------|
| backend restarts repeatedly with encryption key errors in logs | The two required encryption keys in `.env` are empty, identical, or not 16/24/32 characters long; if the third knowledge-base key is set, it must also differ from the first two and have a valid length |
| Page loads, but API returns 502 | backend is not ready or has crashed: `docker compose logs -f backend`; run `bash scripts/verify.sh` to diagnose |
| Login CAPTCHA does not display | Reverse proxy blocked `/prod-api/code`; the bundled nginx already allows it—check any outer proxy |
| Garbled Chinese characters | Time zone is fixed to `Asia/Shanghai` + `-Duser.timezone=GMT+8`; initialize the database with `--encoding=UTF8` |
| Attachments cannot be opened | Check that `sys_oss_config.endpoint` does not include `http://`, and verify `domain=${SMARTDOCK_PUBLIC_URL}/oss`, the MinIO bucket policy, and nginx `/oss/` |
| OpenSandbox health check fails | Check whether api_key in `config.toml` matches `.env`, allowed_host_paths includes the working directory, the tool image digest is `sha256:...`, and port 8080 is bound only to 172.17.0.1 |
| Disk filled up by backups | Reduce `BACKUP_KEEP_DAYS` or run `bash scripts/cleanup.sh --apply --backups --logs`; inspect `df -h` |
