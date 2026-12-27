[中文](README.md) | **English** | [Türkçe](README.tr.md)

# SmartDock Deployment Package

This deployment package = **single-host Docker Compose five-service stack (postgres / redis / minio / backend / frontend) + optional OpenSandbox sandbox + a set of repeatable install/upgrade/backup/cleanup/uninstall scripts + installation guide** (the document conversion worker `converter` is an optional profile, not started by default).
This project uses **PostgreSQL 17**; the frontend gateway does not include the monitor / warm-flow route segments.

## Table of Contents

```
deploy/
├── docker-compose.yml                  # 核心五件；--profile tools 起 OpenSandbox；--profile conversion 起文档转换
├── docker-compose.cloud-sandbox.yml    # 云上 OpenSandbox override：bridge 形态，8080 只绑 172.17.0.1
├── .env.example                        # 配置模板（正式安装由 install.sh 自动生成随机密钥到 .env）
├── ops/logrotate-smartdock             # 主机侧日志轮转模板（install.sh 安装到 /etc/logrotate.d/smartdock）
├── sql/
│   ├── initdb/                 # 首启自动执行：00 扩展 + 01..04 基线 + 06/07 + 08 迁移合并版（05 演示数据不自动执行）
│   └── verify-schema.sql       # 建表自检（输出 0 行 = 清单上的 154 张表齐全）
├── scripts/
│   ├── install.sh                      # 正式首装：校验密钥 → 起核心五件 → 建桶/回写 OSS 配置 → 起沙箱 → 安 cron/logrotate → verify
│   ├── upgrade.sh                      # 升级/回滚：校验包 → 备份 → 单事务 SQL → 换 jar/dist → 验收；--rollback 回滚
│   ├── backup.sh                       # 数据库备份 + 保留 N 天（默认 7；cron 每天 03:00）
│   ├── verify.sh                       # 统一验收：密钥/容器/库表/时区/OSS/端口/沙箱/日志轮转
│   ├── cleanup.sh                      # 安全清理（默认 dry-run；--apply 真删）：旧备份/临时包/悬空镜像与构建缓存
│   ├── remove.sh                       # 停服 / 卸载 / 删除运行数据（--purge 需 --yes）
│   ├── dump-db.sh                      # 原子备份运行中的库（备份校验后再落盘）
│   ├── restore-db.sh                   # 恢复备份；支持 --yes / --recreate / --no-start
│   ├── export-remote-db.sh             # 从任意可达 PG 导出（跨机迁移用）
│   ├── dump-data.js                    # 无 pg_dump 时的数据导出（只导数据）
│   ├── verify-schema.sh                # 旧版建表 + 种子自检入口（保留兼容）
│   ├── lib.sh                          # 脚本共用函数
│   ├── package.ps1 / package.sh        # 打交付包：固定 commit 记录 + manifest/md5/LF 规范化 + 剔除本地密钥
│   └── deploy.sh                       # 旧版手工起栈脚本（新装请用 install.sh）
├── backend/Dockerfile                  # JDK21 + GMT+8 + UTF-8 + exec 顶 PID1（INSTALL_DOCKER_CLI=false 时跳过 docker 客户端）
├── frontend/{Dockerfile,nginx.conf}    # 80 网关 + /prod-api 反代 + /oss/ 只读代理到 MinIO + 登录限流/安全头
└── data/ logs/ backups/ update/ state/ # 运行时生成，已 gitignore
```

## Quick Start (Fresh Cloud Server, `/opt/smartdock` Recommended)

```bash
# 0) 服务器需已有 Docker 24+ 与 Compose v2（脚本只检查，不自动装 Docker；不改云安全组）
# 安全组只放行 22 / 80；5432 / 6379 / 9000 / 9001 / 8080 不要对公网开放（9001 用 SSH 隧道）

# 1) 上传交付包并解到 /opt/smartdock
mkdir -p /opt/smartdock
tar -xzf smartdock-<日期>.tar.gz -C /opt/smartdock --strip-components=1
cd /opt/smartdock/deploy

# 2) 一条首装（缺 .env 会自动生成随机强口令/密钥，绝不打印密钥；沙箱默认启用）
#    使用外接知识库前在 .env 补 SMARTDOCK_KB_CREDENTIAL_KEY（须与前两把不同）
#    容器内构建工具镜像若网络慢，可先指定镜像源（只填主机名）：
#    TOOLS_APT_MIRROR=mirrors.aliyun.com bash scripts/install.sh --public-url http://<公网IP或域名>
bash scripts/install.sh --public-url http://<公网IP或域名>[:端口]

# 3) 建第一个负责人：浏览器打开 http://<IP>/bootstrap
#    一次性口令在 deploy/.env 的 SMARTDOCK_BOOTSTRAP_TOKEN（不要贴到公开处；建完 owner 后清空并重启 backend）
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
- Upgrade backups: `deploy/update/bak/<时间>/` (db.dump + previous jar/dist/state, retention controlled by cleanup.sh)

## Configuration Highlights (`.env`)

- `.env` is generated only on the server with 600 permissions and is gitignored; `.env.example` contains no real secrets or default passwords;
- `SMARTDOCK_PUBLIC_URL` is the browser-accessible base URL (without `/oss`); `sys_oss_config.domain` is automatically set to `${SMARTDOCK_PUBLIC_URL}/oss` and proxied read-only to MinIO via nginx `/oss/` (without exposing port 9000 to the public internet);
- `SMARTDOCK_JWT_SECRET` is injected from `backend/application.yml` via `${SMARTDOCK_JWT_SECRET:...}` and must be set to a random value in production (`openssl rand -hex 32`);
- `SMARTDOCK_AI_CONFIG_KEY` / `SMARTDOCK_MCP_HEADERS_KEY`: 16/24/32 printable ASCII characters, and the two keys must be different; `openssl rand -hex 16` yields a 32-character value;
- `SMARTDOCK_BOOTSTRAP_TOKEN`: random value of ≥16 characters, used by `/bootstrap` to create the initial owner; clear it and restart backend once created;
- Sandbox: leave `SMARTDOCK_RUNTIME_SANDBOX_API_KEY` empty to disable; when enabled, it must match `api_key` in `opensandbox/config.toml`, and `SMARTDOCK_RUNTIME_SANDBOX_IMAGE` must be `sha256:<64位>` (automatically written after install.sh builds the tool image);
- Document conversion is disabled by default (`SMARTDOCK_CONVERSION_ENABLED=false`); even when disabled, `SMARTDOCK_CONVERTER_TOKEN` must still have a random value (required by compose parsing).

## Operations

```bash
cd /opt/smartdock/deploy
bash scripts/verify.sh                 # 统一验收（建议每次升级/回滚/改配置后都跑）
bash scripts/backup.sh                 # 立即备份一次（也由 cron 每天 03:00 执行）
bash scripts/cleanup.sh                # dry-run 预览清理项
bash scripts/cleanup.sh --apply        # 实际清理（备份/日志/升级临时目录；加 --docker 清悬空镜像与旧 build cache）
bash scripts/remove.sh --stop          # 停并删容器/网络（保留数据与 .env）
bash scripts/remove.sh --purge --yes   # 删除容器卷 + data/logs/backups/update/state + .env + cron/logrotate（不可恢复）
```

## Upgrade and Rollback

```bash
# 把新版本包（smartdock-<tag>.tar.gz 或解压目录）放到 deploy/update/
bash scripts/upgrade.sh deploy/update/smartdock-<tag>.tar.gz
# 或：bash scripts/upgrade.sh            # 默认取 update/ 下最新包
```

`upgrade.sh` steps:

1. Verify `manifest.json` and `MANIFEST.md5` in the delivery package (per-file md5);
2. Back up the database and previous jar/dist/migration directory/state to `update/bak/<时间>/` before upgrading;
3. Compare `state/applied-migrations.txt` against `migrations.txt` in the new package to determine incremental SQL; strip built-in `BEGIN;/COMMIT;` statements from individual migrations and execute them combined in a single transaction (`psql --single-transaction -v ON_ERROR_STOP=1`)—on failure, the transaction automatically rolls back and the previous version keeps running;
4. Replace the jar, `frontend/dist`, `backend/script/sql`, and manifest/migration state; rebuild and start backend/frontend;
5. Wait until services are healthy, then run `verify.sh`; on failure, retain the snapshot and print the rollback command.

```bash
bash scripts/upgrade.sh --rollback <时间标签|latest>   # 回滚到指定升级快照（默认最新）
```

Rollback restores the previous jar/dist and migration directory/state, runs `restore-db.sh --yes --recreate` against the database (drops the database via DROP DATABASE and recreates it from the backup, returning to the exact pre-upgrade state), and then rebuilds, starts, and verifies the services.

> Upgrading deployment scripts / orchestration configs: Currently, `upgrade.sh` only replaces application artifacts (jar/dist/SQL/migration directory/manifest). If a new package modifies the `deploy/` recipe (compose/nginx/scripts), sync `deploy/` from the new package as in an initial installation (preserving existing `.env`, `data/`, `logs/`, `backups/`, `opensandbox/config.toml`, and `state/`) before running `compose up -d --build`.

## Migrating Data from an Old Database

```bash
PGPASSWORD=<旧库密码> ./scripts/export-remote-db.sh <旧库IP> <端口> smartdock_shots postgres
# 服务器上：先起空库，再恢复
./scripts/restore-db.sh backups/smartdock_shots-<时间>.dump --yes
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
