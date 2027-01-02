[中文](deploy.md) | **English** | [Türkçe](deploy.tr.md)

# SmartDock Deployment Guide

## 1. Prerequisites

- Docker 24+ / Docker Compose v2
- Build machine: JDK 21 + Maven 3.8+ (backend), Node 20.19+ (frontend)
- Memory: minimum ≥4 GB; production target 4C8G (compose is pinned to the 8 GB tier: JVM `-Xmx2g`, PG `shared_buffers=512MB`, Redis `maxmemory 256MB`)

## 2. Build Artifacts

```bash
# Backend: produces backend/ruoyi-admin/target/ruoyi-admin.jar
cd backend
mvn clean package -DskipTests

# Frontend: produces frontend/dist/
cd frontend
npm install && npm run build:prod
```

**The backend image installs the docker client by default** (only required by the legacy "Backend Direct Docker" route, see "Runtime Environment" in Section 4; only the client is installed,
not the daemon). This step runs during `docker compose build backend`, and the build machine must be able to reach at least one Docker package repository:

- If the build machine has no internet access, uses the Sandbox Service (OpenSandbox) route, or does not need to run scripts: `INSTALL_DOCKER_CLI=false docker compose up -d --build backend`
  (can also be added to `deploy/.env`). An image built this way cannot use the legacy route: if you choose the legacy route, step 1 on that admin console page will report that the docker command was not found.
- If you have your own package repository: `DOCKER_CE_MIRRORS="url1 url2"` (wrap multiple URLs in quotes), tried in order during the build.
  By default, two mirror sites in China are tried first, falling back to the official repository.

The repository signing key is pinned by fingerprint: the build stops immediately if the retrieved key is not Docker's official key, preventing unsigned packages from being installed.
If none of the three repositories can be reached, the build fails and lists the attempted URLs—either fix the network or skip installation with `INSTALL_DOCKER_CLI=false`.

## 3. One-Command Stack Startup (deploy/)

```bash
cd deploy
docker compose up -d --build
```

Orchestrated services:

| Service | Image | Description |
|---|---|---|
| postgres | postgres:18-alpine (digest-pinned) | Mounts data at `/var/lib/postgresql` (PostgreSQL 18 major-version layout); on first startup with an empty data directory, automatically executes the baseline mounted into initdb: 00 extensions + 01..04 (original baseline) + 06/07 + 08 (all incremental migrations merged). **05 demo data is not executed by default** (for demos, manually run `psql -f`; see `deploy/README.en.md`). Once up, run `./scripts/verify-schema.sh` once—use it as the source of truth for whether all tables are present |
| redis | redis:8-alpine (digest-pinned) | Sessions / idempotency / rate limiting, with AOF enabled (AOF: Redis Append-Only File persistence, preserving written data across restarts; see `docs/decisions/redis-8-feature-adoption.en.md`) |
| minio | pgsty/minio (digest-pinned) | Attachment object storage; 9000 API / 9001 console bound only to 127.0.0.1; browser attachments go through the nginx `/oss/` read-only proxy (port 9000 is not exposed) |
| backend | Custom-built (JDK 21) | 8080; data source / Redis / encryption keys / JWT are all injected via environment variables |
| frontend | nginx:1.27-alpine | ${HTTP_PORT:-80}; MLPS (China Cybersecurity Multi-Level Protection Scheme security hardening baseline) hardening headers + login rate limiting + SSE pass-through proxy + `/oss/` read-only proxy |

> `backend/script/docker/` in the repository is a legacy MySQL stack inherited from upstream RuoYi (`image: mysql:8.0.42`), which does not match this repository's PostgreSQL setup—**do not use it**; one-command stack startup only supports `deploy/` in this directory.

`.env.example` no longer includes default passwords; for production deployment, use `scripts/install.sh` (when `.env` is missing, it automatically generates strong random passwords and keys and writes them to a mode-600 file without printing the secrets), or manually run `cp .env.example .env` and fill in the following required fields:

```bash
POSTGRES_PASSWORD=... REDIS_PASSWORD=... MINIO_PASSWORD=... \
SMARTDOCK_AI_CONFIG_KEY=$(openssl rand -base64 24) \
SMARTDOCK_MCP_HEADERS_KEY=$(openssl rand -base64 24) \
SMARTDOCK_KB_CREDENTIAL_KEY=$(openssl rand -base64 24) \
SMARTDOCK_JWT_SECRET=$(openssl rand -hex 32) \
SMARTDOCK_CONVERTER_TOKEN=$(openssl rand -base64 24) \
SMARTDOCK_BOOTSTRAP_TOKEN=<generate-random-secret-at-least-16-chars-never-commit> \
docker compose up -d
```

> `SMARTDOCK_AI_CONFIG_KEY` / `SMARTDOCK_MCP_HEADERS_KEY` are the encryption-at-rest keys for AI provider keys and MCP request-header tokens:
> both are required, must be distinct, and must be 16, 24, or 32 printable ASCII characters; the backend refuses to start if either is missing. `SMARTDOCK_KB_CREDENTIAL_KEY` is the third key (for encrypting external knowledge base API keys),
> which must be configured and distinct from the other two before configuring any external knowledge base connection: if missing when enabled knowledge base connections exist, startup is refused; if no enabled connections exist yet, startup succeeds, but saving an external knowledge base connection will be rejected.
> Legacy AI / MCP ciphertexts encrypted with the old built-in key are automatically re-encrypted on first startup (`EncryptKeyMigrationRunner`); the external knowledge base table is new and has no legacy built-in-key ciphertexts to migrate,
> so after rotating the third key you must re-save the connection keys in the UI. After rotation, also rotate the corresponding keys/tokens in your providers' consoles.
>
> `SMARTDOCK_JWT_SECRET` is the Sa-Token JWT signing secret (`application.yml` uses `${SMARTDOCK_JWT_SECRET:...}`); production environments must not use the repository's demo default—`openssl rand -hex 32` is recommended.
>
> For a fresh database, also set `SMARTDOCK_BOOTSTRAP_TOKEN` (a random value of at least 16 characters, which can be generated with `openssl rand -hex 16`;
> generate your own random value and do not commit real values; you can also add it to `deploy/.env`, which Compose reads automatically), used in Step 4 to create the first owner;
> leave it empty for an existing database that already has user accounts.

## 4. One-Time Post-Startup Configuration

1. **Create the first owner**: A fresh database does not pre-seed any accounts. Open `http://<host>/bootstrap` in your browser,
   and create the owner using the `SMARTDOCK_BOOTSTRAP_TOKEN` set at startup (`openssl rand -hex 16`, ≥16 characters);
   a password change is enforced on first login. When upgrading an existing database (with existing accounts), skip this step and log in directly;
2. **Confirm deployment mode and enable business modules**: The first-run wizard lets the owner choose Solo (individual) / Shared (small team) / Org (organization),
   which only determines which management entry points are displayed without changing code or migrating data; this can be adjusted later under Workspace Settings → Deployment Mode, with step-by-step checks when downgrading.
   On a fresh installation, all five business modules are disabled by default, leaving only the core; enable them on demand in the Enterprise Admin Console under "Platform Operations → Platform Settings → Business Modules", where toggles take effect immediately;
   existing database upgrades backfill module states from current entitlements; the "Getting Started" checklist on the Enterprise Admin home page also provides permission-aware entry points for the four steps: Business Modules, AI Models & Keys, Invite or Manage Members, and Deployment Mode;
3. Enter provider API keys in the Enterprise Admin Console under "Platform Operations → Platform Settings → AI Models & Keys" (the baseline intentionally ships without any keys);
4. Attachment access: Initial installation with `scripts/install.sh` automatically creates the MinIO bucket `smartdock`, enables anonymous read-only downloads, and writes back to `sys_oss_config`: `endpoint=minio:9000`, `domain=http://<public-base-url>/oss`, `access_policy=1`, `status=0`; browsers access attachments via the nginx `/oss/` read-only proxy without exposing port 9000 directly to the public internet. Follow the same convention when configuring manually (`endpoint` must not include `http://`, and attachments will return 404 if `domain` omits `/oss`);
5. Verify the three passwords and default secrets before going to production: confirm that `POSTGRES_PASSWORD` / `REDIS_PASSWORD` / `MINIO_PASSWORD` and `SMARTDOCK_JWT_SECRET` have all been populated with random values by `.env` (`scripts/verify.sh` scans to ensure 0 leftover default values). The RSA API encryption key pair in `api-decrypt` is hardcoded as a matching pair across frontend and backend; it has not been changed in this batch and is listed for review before production launch;
6. (Optional) Lower JVM memory: edit `JAVA_OPTS` in compose.

### Runtime Environment (Script Execution, Optional)

"Runtime Environment" is disabled by default. Once enabled, the assistant can run scripts inside an isolated sandbox: non-root, mounting only the current session's files, with CPU/time and memory limits,
and tearing down the sandbox immediately after execution. Two routes are available:

| Route | Who spawns containers | Best suited for | Trade-off |
|---|---|---|---|
| **Sandbox Service (OpenSandbox, recommended)** | A dedicated opensandbox service, invoked by the backend via the official Java SDK | Backend also runs in a container (the default in this compose stack) | One extra long-running container (opensandbox) and one extra tool image to build |
| Local Docker route (legacy: backend direct connection) | The backend runs docker commands itself | Bare-metal deployments, or setups that already hand the Docker control socket to the backend | Backend container = root-equivalent privileges over the host; if the backend switches to a non-root account, script execution fails at the "hand over workspace to sandbox user" step |

The two routes offer different isolation capabilities: the **Local Docker route** enforces `--network none`, `--read-only`, `--pids-limit 128`, `--memory 512m`, `--cpus 1`, `--cap-drop ALL`, and `no-new-privileges`; the **OpenSandbox route**, as measured in testing, has no network disablement and no read-only root filesystem, sets a process limit of 4096, and restricts resources to 1 CPU / 512 MiB, while non-root execution and dropped capabilities come built into the digest-pinned tool image. The "Hardening Checklist" on the page marks each item truthfully according to the active route—do not assume every route enforces offline and read-only root isolation.

#### Route 1: Sandbox Service (OpenSandbox)

The backend neither installs the docker client nor connects to the Docker control channel. opensandbox is the only service in this stack capable of controlling the host's Docker daemon (the only process on the machine holding
`docker.sock`), and the backend communicates with it via the official Java SDK. The image, hardening parameters, mounted directory, and task timeout are all decided by the backend; opensandbox only executes them
(`deploy/opensandbox/README.md`).

> **Read this first (verified baseline as of 2026-12-10)**: What has been verified on single-node/local setups is **the server running on the default bridge network with port 8080 published**.
> The default `opensandbox` service in the repository's `internal: true` runs on `tools_net` without publishing ports; although the backend can reach it via
> `http://opensandbox:8080`, the sandbox endpoint reported by the server to the backend is `host_ip:port`, which the backend/sandbox may not be able to reach.
> The steps below follow the verified bridge setup: use `deploy/docker-compose.local-sandbox.yml` for a local native backend (publishes `0.0.0.0:8080`; requires a host firewall to block public access); use `deploy/docker-compose.cloud-sandbox.yml` for a single-node cloud host (used automatically by `scripts/install.sh`; binds 8080 only to `172.17.0.1` without listening on public interfaces). For native Windows backends, `eip`, port 8080 firewall rules, and complete troubleshooting, see **[sandbox.md](sandbox.en.md)**.

**Isolation boundaries actually measured inside the OpenSandbox route** (measured on a test host on 2026-12-09 for this version): non-root user and dropped system capabilities—built into the tool image via
`USER 65534`; 512 MiB memory limit (this version also allocates 1 GiB of swap); 4096 process limit.
**The OpenSandbox route does not disable networking or mount the root filesystem read-only.** The admin console's "Hardening Checklist" marks each item truthfully, showing "Not measured" for unmeasured items rather than faking a pass.

Steps to enable:

1. Prepare the configuration and API key (keep secrets in environment variables only—never commit them to source code):

   ```bash
   cd deploy
   cp opensandbox/config.toml.example opensandbox/config.toml
   openssl rand -hex 16          # Shared secret used by both sides
   ```

   Edit two fields in `opensandbox/config.toml`: set `api_key` to the value generated above; set `allowed_host_paths` to the absolute path of the session folder on
   the host machine. Then add the variables to `deploy/.env` (already gitignored):

   ```bash
   SMARTDOCK_RUNTIME_SANDBOX_URL=http://172.17.0.1:8080
   SMARTDOCK_RUNTIME_SANDBOX_API_KEY=<value-generated-above>
   SMARTDOCK_RUNTIME_SANDBOX_HOST_WORKSPACE=/absolute-path/assistant-workspace
   ```

   `172.17.0.1` is the gateway of the default bridge network; verify against `Gateway` in `docker network inspect bridge`.
   When the backend also runs in a container, **do not** set `eip` in `config.toml` (let it report addresses using `host_ip`); only a native backend requires
   `eip = "127.0.0.1"`—see [sandbox.md](sandbox.en.md).

   Inside the backend container, the session folder defaults to compose's `${SMARTDOCK_RUNTIME_SANDBOX_HOST_WORKSPACE:-./data/assistant-workspace}`,
   so this value is typically the absolute path of `deploy/data/assistant-workspace`. **Deployments with existing session files must migrate data first**:
   once this bind mount is active, the original session folder inside the volume will be shadowed by this host directory (the data remains in the volume); see the comments in compose for the copy command.

2. Build the tool image and look up its digest (from the `deploy/` directory):

   ```bash
   docker compose --profile tools build tools
   docker image inspect --format '{{.Id}}' smartdock-tools:1.0
   ```

   Write the resulting `sha256:…` into `SMARTDOCK_RUNTIME_SANDBOX_IMAGE` in `.env`. **The image must be pinned by digest**:
   non-root execution and zeroed capabilities are properties of the image itself; if you specify only a tag name, a future build or pull could swap in a different image and silently defeat both safeguards.

   The tool image includes Python 3.12, pandas / openpyxl / python-docx / python-pptx, LibreOffice, CJK fonts (Noto Sans CJK),
   pandoc, poppler (pdftotext), jq, git, and zip / unzip. It is fairly large, and the initial build requires access to apt / pip repositories; on machines unable to reach official mirrors, set `TOOLS_APT_MIRROR` / `TOOLS_PIP_INDEX_URL` / `TOOLS_BASE_IMAGE` in `.env` (see `.env.example`).

3. Start the sandbox service and reload the backend with the new environment variables:

   ```bash
   docker compose --profile tools -f docker-compose.yml -f docker-compose.local-sandbox.yml up -d opensandbox
   docker compose up -d backend
   ```

   This override modifies only the server's network, port, and config mount: moving it from `tools_net` onto the default bridge and publishing
   `0.0.0.0:8080`. **Never expose port 8080 to the public internet**; on Linux, use `ufw`/`firewalld` to allow only localhost and
   `172.17.0.0/16`, and on Windows use firewall rules—see [sandbox.md](sandbox.en.md).

   This route does not need the docker client inside the backend image; you can set `INSTALL_DOCKER_CLI=false` in `.env` and run `--build`
   (removing the docker binary from the backend image).

4. Go to "Admin → Runtime & Storage", click "Re-check", and once all three checks turn green, enable "Allow Assistant to Run Scripts".

Once enabled, the backend probes the sandbox service (3-second timeout) before every run; if unreachable, that run is aborted without falling back to local execution on the backend host. Whenever the toggle is on while the status
is not "Available", an automatic re-check runs every 60 seconds and restores availability automatically once all three steps turn green again (or click "Re-check" immediately).

Sandbox container parameters: 512 MiB RAM / 1 CPU core / non-root (65534); one dedicated sandbox per task, deleted immediately after use; at most 2 concurrent sandboxes host-wide
(health checks also count toward the quota); sandboxes carrying our label that have been running for over 5 hours are swept every 10 minutes (normal lifetime is at most 4 hours).

**Disk writes are also capped** (enforced on both routes): if a single script run writes more than
`SMARTDOCK_RUNTIME_SCRIPT_DISK_LIMIT_MB` (default 1024 MB) beyond what was initially copied into the sandbox, the sandbox is forcefully terminated, no output is returned,
and the assistant receives "Disk write limit exceeded". Because the working directory is mounted from the host disk (often the same disk as the database), do not set this higher than your available free disk space.

The "Hardening Checklist" on this route is empirically measured: during the health check, a real test sandbox is inspected item by item for user identity, network interfaces, memory limit, process limit, system capabilities,
and whether the root filesystem is read-only; any unmeasured row displays "Not measured" rather than falsely claiming a pass.

**How to read the status page** (the server clearly has Docker installed, yet the page says "Does not have docker itself"—this is expected, not a broken check):

- The "This Service Process" section describes the backend itself: because it neither installs docker nor mounts the control socket, seeing "Does not have docker itself" is the secure state;
  conversely, seeing "Can connect to Docker directly itself" is a warning that you should detach the Docker control channel.
- The "Sandbox Service" section reports what the sandbox service returned: reachability, pinned image, host directory, whether the last health check actually succeeded, and last check timestamp.
- Right after a backend restart, the persisted conclusion in the database is still "Available", whereas empirical measurements live only in memory and are cleared on restart: the page honestly displays "Not measured: the backend just restarted and previous measurements were lost; automatic re-measurement will run within one minute"—no manual click needed.
- If any of the three steps fails, "How to Connect" provides a ready-to-copy command (start sandbox service / build tool image / query image digest / configure host directory).

#### Route 2: Legacy Route (Backend Direct Docker)

This route requires three prerequisites:

1. The backend image includes the docker client (`deploy/backend/Dockerfile` installs `docker-ce-cli` by default at build time;
   images built with `INSTALL_DOCKER_CLI=false` omit it—see Section 2);
2. The session folder directory shares the **exact same absolute path** on both the host machine and inside the backend container. Because the sandbox container (which runs scripts) is spawned by the host's Docker daemon,
   it only recognizes host paths—if the two paths differ, scripts cannot see session files and written files cannot be returned;
3. The backend container can control the host's Docker daemon. By default, compose mounts **neither** of these; to enable this route, uncomment the two lines below under `volumes:` of the `backend` service in `deploy/docker-compose.yml`, then run `docker compose up -d`:

   ```yaml
   volumes:
     - ./logs/backend:/app/logs
     - /app/data/assistant-workspace:/app/data/assistant-workspace
     - /var/run/docker.sock:/var/run/docker.sock
   ```

   > Both sides of the colon on the first line must match character for character: the right side is the session folder path inside the backend container (following `assistant.compaction.workspace-dir`,
   > defaulting to `/app/data/assistant-workspace`), and the left side is the directory on the host, since Docker only resolves host paths.
   > Once mounted, session folders persist directly in this host directory.
   > ⚠ It mounts **inside** the existing `backend_data` volume: once mounted, any pre-existing session folders inside that volume are shadowed and hidden by the host directory
   > (the data is still intact in the volume). For deployments that already have session files, copy `assistant-workspace` out of the volume into the host directory before mounting
   > (see the comment at the same location in `deploy/docker-compose.yml` for the command).
   > Enabling the second line grants the backend container control over the host's Docker daemon, which is equivalent to root privileges over the entire machine—proceed at your own discretion.
   > When left unmounted, only script execution is unavailable; spreadsheet and document editing continue to work normally.

Where to enable: "Admin → Runtime & Storage". All three checks (docker command found / daemon reachable / hardened test sandbox runs successfully) must turn green to enable; thereafter it re-checks daily at midnight and runs a 3-second probe before every execution. Step 3 mounts an actual session folder directory
to verify round-trip file read/write ("files go in and come back out"), and indicates which mount line is missing if it fails. Because the health check on this route only verifies that the sandbox container starts without measuring individual isolation walls,
the sandbox rows in the Hardening Checklist show "Not measured". On machines without Docker installed, the page only displays installation commands and documentation links—there is no "Install" button,
as the server never modifies the host system on the administrator's behalf.

Neither route **automatically installs** anything: when something is missing from the tool image, the admin page simply reports what is missing and provides a build command.

### Document Conversion (Optional)

Allows the assistant to convert PPT / PPTX files in a session into PDF (the session folder supports `.ppt` and `.pptx`).
Disabled by default (`assistant.conversion.enabled=false`);
while disabled, the assistant is not given the `convert_document` tool, the admin page displays "Disabled", and **Docker is neither auto-installed nor are images auto-pulled**.

Steps to enable:

1. Generate a worker token (store in environment variables only—do not hardcode in source code):

   ```bash
   export SMARTDOCK_CONVERTER_TOKEN=$(openssl rand -base64 24)
   # Put into deploy/.env (gitignored): SMARTDOCK_CONVERTER_TOKEN=...
   #                          SMARTDOCK_CONVERSION_ENABLED=true
   ```

2. Start the backend and two workers:

   ```bash
   cd deploy
   docker compose up -d --build backend
   docker compose --profile conversion up -d --build --scale converter=2
   ```

3. Log in as admin, open "Admin → Runtime & Storage", click "Open Conversion Tasks" in the "Document Conversion" section, and verify that the status shows "Running" with 2 online workers.

Worker specifications (consistent with the design doc):

| Item | Value |
|---|---|
| Per worker | 3 GB RAM / 1.25 CPU / pids 256 / shm 512 MB |
| Isolation | Attached only to `converter_net` (`internal: true`, no external internet) / UID 10001 / read-only root / tmpfs 1 GB / capabilities dropped / no-new-privileges |
| Per job | Converter limits: 50 MB, 300 pages, 180 seconds; output is saved into the session folder and bound by its 10 MB single-file limit (if converted output exceeds 10 MB, it fails immediately without retry—re-converting the same source file would produce the same size). Source files uploaded via the web UI are also subject to this limit first |
| Queue | Redis Stream by default (`smartdock:conversion:tasks`); job records and leases reside in the database, backed by a 5-second fallback sweep if the queue fails |
| Ephemeral lifecycle | One container processes only one job at a time; exits after 20 jobs so compose restarts a clean container |

`SMARTDOCK_CONVERSION_QUEUE_PROVIDER` can be set to `redis` or `db`. The RocketMQ adapter is planned for Phase 2,
so Phase 1 does not bundle its client; do not rely on "auto-detection"—the host machine might be running someone else's MQ broker.

Health check: when no tasks are queued, `/actuator/health` stays UP (even if all workers go offline, end users are unaffected); if tasks are queued and 60 seconds pass
without any worker heartbeat, it transitions to DOWN; when an administrator clicks "Pause Intake", only new submissions are halted while already-queued jobs are preserved.

**Chinese filenames and native encoding (D14)**: Because the converter reads and writes Chinese filenames inside session folders, the backend JVM must see a UTF-8 native encoding.
`deploy/backend/Dockerfile` already sets `LANG=C.UTF-8` / `LC_ALL=C.UTF-8`; the Linux / macOS bare-metal startup scripts (`start-backend.sh` /
`ry.sh`) and the bare-metal commands below all pass `-Dfile.encoding=UTF-8`, `-Dsun.jnu.encoding=UTF-8`, and
`LANG=C.UTF-8` / `LC_ALL=C.UTF-8` together. The two Windows scripts (`start-backend.ps1` / `ry.bat`) only need the first two JVM flags:
on Windows, the JVM reads and writes filenames via the OS's native Unicode APIs, where `LANG` / `LC_ALL` have no effect, and whether or not
`-Dsun.jnu.encoding` is set, it follows the system code page (verified on Win10 + JDK 21 on 2026-12-20: when started without encoding flags, `sun.jnu.encoding` is GBK,
yet creating / listing / reading back / renaming Chinese filenames—including those with spaces, subdirectories, and emoji—all work properly on such a default JVM).
On POSIX systems, if the host locale is POSIX / ASCII, `sun.jnu.encoding` resolves to `ANSI_X3.4-1968`, causing workers reading Chinese paths to fail immediately with
`InvalidPathException` (verified on 2026-12-06). Note that `-Dsun.jnu.encoding=UTF-8` may not take effect on HotSpot, so
**locale environment variables must also be set on POSIX** (deployment guard: verifies both JVM flags and locale variables for POSIX scripts and bare-metal commands in this document, while checking only JVM flags for Windows scripts).

### Right-Pane Text Preview Limit (Optional)

When viewing text / Markdown / CSV / JSON in the right pane, the read endpoint returns at most
`assistant.workspace.preview-limit-bytes` per call (default 1 MB, environment variable
`SMARTDOCK_ASSISTANT_WORKSPACE_PREVIEW_LIMIT_BYTES`, clamped between 1 KB–8 MB). Beyond that limit, only the opening portion is returned with a prompt to download.
The frontend enforces an additional safeguard: Markdown / JSON exceeding 512 KB of characters is displayed as plain text rather than rendered into a full DOM tree (preventing UI hangs when opening large files).

### Three Upload Size Limits (Optional)

A single file in a session folder is capped at 10 MB, wrapped inside two outer site-wide upload limits. From outermost to innermost, the smallest limit rejects first (each layer verified individually on a test host on 2026-12-06):

| Layer | Where configured | Default | What the user sees when exceeded |
|---|---|---|---|
| Gateway (nginx) | `client_max_body_size` in `deploy/frontend/nginx.conf` | 100 MB | The gateway's built-in 413 page (not user-friendly) |
| Application container | `spring.servlet.multipart.max-file-size / max-request-size` | 500 MB | Connection is dropped immediately; the browser only shows "Network Error" |
| Session folder single file | Code constant (`WorkspaceStore.DEFAULT_FILE_LIMIT`) | 10 MB | "File too large: maximum 10 MB per file, this file is approximately N MB…" |

**Do not set the container limit below 10 MB**: for upload requests carrying a content length, the servlet container checks its own limit before the request ever reaches application code and drops the connection immediately if exceeded,
leaving the user with a generic "Network Error" instead of the "File too large" message—this check runs before application filters, so the application cannot intercept it. If the two limits are inverted, the backend
logs a WARN message at startup; deployments using the default configuration can ignore this section.

The "File too large" prompt **is guaranteed to reach the user when uploading through the gateway** (the gateway buffers the full request body before forwarding it to the backend). Bypassing the gateway by connecting a browser directly to the backend port will not show it
(the browser only sees "Network Error"), whereas command-line clients connecting directly do receive it—so always route browser traffic through the gateway.

## 5. Multi-Instance Deployment (AI Assistant Horizontal Scaling)
Single-node deployments default to `local` mode with zero Redis dependency. To have two or more backend instances serve the AI assistant concurrently, all four requirements below must be met;
missing even one will cause false successes such as "confirmation card on A, reply landing on B" or "stop only showing a notice":

1. **Same shared-state mode across the entire cluster**: Set `SMARTDOCK_ASSISTANT_SHARED_STATE_MODE=redis` on all nodes;
   do not set `local` on some nodes and `redis` on others (a `local` node will treat active runs on other machines as dead and finalize them).
2. **Unique instance ID per node**: Set `SMARTDOCK_ASSISTANT_INSTANCE_ID=backend-a` / `backend-b` (or use the default
   `hostname:pid:random-id`). Starting two processes with the same ID will be rejected by the startup check—otherwise both sides assume
   "I am the owner" and terminate each other's active runs.
3. **Session-sticky routing at the ingress**: nginx must apply consistent hashing on `X-Thread-Id` (a load-balancing algorithm that pins the same session to the same machine) and enable
   `SMARTDOCK_ASSISTANT_STICKY_REQUIRE_HEADER=true` (returning 400 immediately when the header is missing to avoid silently routing to the wrong machine):

   ```nginx
   upstream smartdock_backend {
       hash $http_x_thread_id consistent;
       server 10.0.0.11:8090;
       server 10.0.0.12:8090;
   }
   ```

   Without consistent hashing, `/agui/run`, HITL confirmation cards, follow-up question replies, and stream resumption may all land on another machine without the live session state;
   the assistant will return a plain-language "refresh the page and try again" message, but the user experience will still break.
4. **Upgrade the database before serving traffic**: First execute the new migration scripts added in this release under `backend/script/sql/migration/`
   (at least `2026-11-01_assistant_run_owner.sql` and `2026-11-01_assistant_attachment_owner.sql`),
   then perform a rolling restart of the backend; during the rollout, remove old nodes from the upstream first to avoid running the old version (which lacks the owner field)
   alongside the new version.

> **Variable rename notice (2026-11-22)**: The toggles in this section were originally named `DCS_ASSISTANT_*` and are now standardized as
> `SMARTDOCK_ASSISTANT_*` (matching the style of existing variables such as `SMARTDOCK_AI_CONFIG_KEY`).
> `application.yml` uses **dual-read** resolution—the new name takes precedence and the old name acts as a fallback, so environments already deployed with the old names
> will start normally without modification. The old names will be kept until the next major version; please use the new names for all new deployments.

> Plan cards, confirmation results, and instance leases are stored in Redis under the `global:asst:` prefix
> (`AssistantSharedState.KEY_PREFIX`; **not** `global:smartdock:asst:`—
> rely on the code constants when troubleshooting by prefix);
> response bodies and user reply contents are not written to Redis. Because each machine still retains the `threadSessionManager` session state locally,
> pinning sessions back to their original machine is a correctness prerequisite, not a performance optimization.

## 6. Bare-Metal Deployment (Without Docker)

1. PostgreSQL 18: Create an empty database and execute the seven SQL scripts in `backend/script/sql/baseline/` in order (01→07; 05 is optional demo data, not loaded by default—run it manually only when needed for demos);
2. Redis 8: Configure requirepass;
3. Start:
   ```bash
   LANG=C.UTF-8 LC_ALL=C.UTF-8 java -Duser.timezone=GMT+8 \
     -Dfile.encoding=UTF-8 -Dsun.jnu.encoding=UTF-8 \
     -jar ruoyi-admin.jar \
     --server.port=8090 \
     --spring.datasource.dynamic.datasource.master.url=jdbc:postgresql://127.0.0.1:5432/smartdock \
     --spring.datasource.dynamic.datasource.master.password=<your-db-password> \
     --spring.data.redis.host=127.0.0.1 --spring.data.redis.port=6379 --spring.data.redis.database=0 \
     --spring.data.redis.password=<your-redis-password>
   ```
4. Frontend: After running `npm run build:prod`, serve `dist/` with any static web server and reverse-proxy `/prod-api` to port 8090
   (refer to `deploy/frontend/nginx.conf`, and make sure to keep the SSE buffering-disabled settings).

## 7. Upgrading

The official delivery package includes built-in scripts (under `deploy/`, server directory `/opt/smartdock`):

```bash
bash scripts/upgrade.sh deploy/update/smartdock-<tag>.tar.gz
bash scripts/upgrade.sh --rollback <timestamp-tag|latest>
```

`upgrade.sh` validates `manifest.json` / `MANIFEST.md5`, backs up the database and existing jar/dist/migration directories to `update/bak/<timestamp>/`, calculates new migrations against `state/applied-migrations.txt` and executes them within a single transaction, then replaces jar/dist, rebuilds and restarts the services, and runs `verify.sh`; on failure, it retains the snapshot and prints the rollback command. See `deploy/README.en.md` for details.

Manual steps (without the script):

- Backend: Re-run `mvn package`, then run `docker compose up -d --build backend`;
- Frontend: Re-run `npm run build:prod`, then run `docker compose up -d --build frontend` (`dist/` is baked into the image; see `deploy/frontend/Dockerfile`);
- Database: All schema changes after this baseline must be added as incremental `NNN_*.sql` scripts and executed in order; when upgrading an existing PostgreSQL 17 container across major versions to PostgreSQL 18 (whose container mount moves from `/var/lib/postgresql/data` to `/var/lib/postgresql`), first export a verified backup on PG17 via `scripts/backup.sh`, archive the old `data/postgres` directory, start the new `postgres:18-alpine` container, and restore via `scripts/restore-db.sh --yes --recreate` (`pg_restore` workflow; see `docs/decisions/postgresql-18-feature-adoption.en.md`);
- Upgrading an existing database (with existing accounts): Skip `/bootstrap`, and no `SMARTDOCK_BOOTSTRAP_TOKEN` configuration is needed; module toggles and deployment mode are backfilled by `2026-12-14_platform_pivot_module_gate.sql` based on existing licenses and accounts (owner is set to the first enabled super admin, or the lowest user_id if none exists). After upgrading, review them once in the Enterprise Admin Console under "Platform Operations → Platform Settings → Business Modules" and under Workspace Settings → Deployment Mode;
- Demo data: `05_demo_data.optional.sql` is not loaded automatically by default for either new or existing databases; run `psql -f` manually when needed for a demo (see `deploy/README.md` for the command);
- Rollback: With pinned image tags and persistent data volumes, `docker compose down` (without `-v`) rolls back safely; `scripts/upgrade.sh --rollback` restores the previous jar/dist and performs `restore-db.sh --yes --recreate` on the database.

**Two pitfalls when switching frontend static files to a "bind mount"** (bind mount: mounting the host's `dist/` directory directly into the nginx container so the container reads the host files directly. The one-click stack does not use this approach—follow the instructions above instead):

1. **`docker cp` will always fail when mounted read-only**—copying files into the container will be rejected. To replace files, modify the directory on the host.
2. **Swapping old and new directories with `mv` leaves the container serving the old files**—the mount locks onto that directory at container startup, so after swapping it still points to the old one;
   `nginx -s reload` does not help (it only reloads configuration without remounting); you must run `docker restart <frontend-container>`.

Verification (faster than checking the page and directly catches unswapped files): check the entry JS filename both on the host and inside the container—the two must match.

```bash
grep -o 'index-[A-Za-z0-9_-]*\.js' <host-dist-dir>/index.html
docker exec <frontend-container> grep -o 'index-[A-Za-z0-9_-]*\.js' /usr/share/nginx/html/index.html
```

## 8. Health Check

In production environments, run the unified acceptance script first:

```bash
cd /opt/smartdock/deploy && bash scripts/verify.sh
```

It covers default secret values, container health, PostgreSQL table inventory/timezone, Redis PING, MinIO buckets and `/oss/` proxy, backend API, in-container JWT injection, listening ports (5432/6379/9000/9001/8080 must not be publicly exposed), log rotation/backup cron jobs, and OpenSandbox configuration and digest. Debug and monitoring endpoints always return 404 through nginx (per security compliance policy; see nginx.conf); check health status at the container layer:

```bash
docker compose ps                    # Healthcheck status for each service
docker logs -f smartdock-backend --tail 200   # Backend has no standalone health probe; inspect startup logs, GC, and exceptions
```

## 9. External Admin Console URLs, Demo Mode, and Multi-Lane Dev Ports

For the full architectural record and post-sync verification matrix, see [Post-Sync Upstream Deployment & Configuration Assessment](decisions/upstream-deploy-config-assessment.en.md).

### 9.1 Monitor & Job Scheduler Console URLs (`VITE_APP_MONITOR_ADMIN` / `VITE_APP_SNAILJOB_ADMIN`)

- Both `frontend/.env.development` and `frontend/.env.production` keep `VITE_APP_MONITOR_ADMIN = ''` and `VITE_APP_SNAILJOB_ADMIN = ''` empty by default.
- The standard `deploy/docker-compose.yml` stack does not deploy standalone Spring Boot Admin or SnailJob servers (`SPRING_BOOT_ADMIN_CLIENT_ENABLED: "false"`). Leaving both variables empty renders a clean `<el-empty>` guidance state under Operations Monitoring instead of broken `403` iframes.
- Per-environment configuration (`import.meta.env.VITE_*` values are statically inlined by Vite at build time):
  - **Local development**: set `VITE_APP_MONITOR_ADMIN='http://127.0.0.1:<port>'` and/or `VITE_APP_SNAILJOB_ADMIN='http://127.0.0.1:<port>'` in gitignored `frontend/.env.development.local`.
  - **Staging / production**: only when standalone Spring Boot Admin or SnailJob consoles are deployed behind authenticated HTTPS endpoints, pass `VITE_APP_MONITOR_ADMIN` / `VITE_APP_SNAILJOB_ADMIN` via build-time environment variables or gitignored `frontend/.env.production.local` before running `npm run build:prod`, then rebuild the `smartdock-frontend` image.

### 9.2 Live Demo Mode (`demo.enabled`) vs `05_demo_data.optional.sql`

- **Live Demo Mode (`demo.enabled`)**: Controlled by `sys_config` key `demo.enabled` (default `'false'`, with environment fallbacks `DEMO_MODE=false` and `DEMO_USERNAME=demo`). Toggling it in **System → System Settings** takes effect immediately without restarting the backend:
  - Enables passwordless one-click entry on the login screen (`POST /auth/demo-login`);
  - Applies only when all four conditions hold (`000000` default tenant + `demo` username + `demo_member` role + non-super-admin);
  - Locks 5 self-service account-mutation paths (password change, profile edit, email change, third-party binding, password reset);
  - Scopes enterprise menus to Profile & Analytics, Mission Center, and AI Assistant, caps daily usage at `30` rounds + `10` web searches, and automatically resets `demo`-owned data daily at `04:00`.
- **Distinction from `05_demo_data.optional.sql`**: `05_demo_data.optional.sql` (`admin` and `user001`–`user003` with public password `admin123`) is strictly an offline local development seed and must never be executed on production databases. Public or shared showcase deployments must leave `05_demo_data.optional.sql` unloaded and enable `demo.enabled` instead.

### 9.3 Multi-Lane Parallel Local Development Ports (`5188–5197` / `8090–8099`)

Single-instance local defaults remain frontend `5188` and backend `8090`. To run multiple worktrees in parallel on the same machine without editing tracked files, assign paired lane variables:

```bash
# Backend (Lane 2 example: 8091)
SMARTDOCK_SERVER_PORT=8091 ./backend/script/bin/start-backend.sh

# Frontend (Lane 2 example: 5189 -> http://localhost:8091)
cd frontend
VITE_APP_PORT=5189 VITE_API_PROXY_TARGET=http://localhost:8091 npx vite --port 5189 --host --strictPort
```
