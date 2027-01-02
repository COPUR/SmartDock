[中文](upstream-deploy-config-assessment.md) | **English** | [Türkçe](upstream-deploy-config-assessment.tr.md)

# Post-Sync Upstream Deployment & Configuration Assessment: Demo Mode, Admin Console URLs, and Multi-Lane Dev Ports (`SMD-57`)

- **Traceability**: `SMD-57` / `UC-SMD-BACKLOG` / `SMD-FS-BACKLOG` / `SMD-F-57`
- **Upstream References**:
  - Demo mode (upstream PR `!56`, `4acef5eb` / `ac8a8dea`): live system-settings toggle `demo.enabled` and dedicated `demo` account safeguards;
  - Cleared frontend admin console defaults (upstream 2026-12-29 fix batch, `23419979`): emptying `VITE_APP_MONITOR_ADMIN` and `VITE_APP_SNAILJOB_ADMIN` defaults;
  - Multi-lane local development ports and proxy variables (upstream PRs `#7` `e678b914` and `#9` `4712cf3e`): `VITE_APP_PORT`, `VITE_API_PROXY_TARGET`, and `SMARTDOCK_SERVER_PORT`.
- **Execution Boundary**: Assessment, configuration decision archival, tri-lingual documentation alignment, and CI gate verification only — **zero live deployments or service restarts**.
- **Automated Verification & CI Gate**: `scripts/check_smd57_deploy_config.py` (wired into `scripts/ci_gate.py`)

---

## 1. Verification of Fork Compose Files, Dockerfiles, and `deploy/.env.example` After Sync

Every container orchestration manifest, Dockerfile, and environment template in the fork was audited after the upstream sync and confirmed to retain all fork security and data-platform baselines:

| Artifact | Fork Settings Verified | Verdict |
|---|---|---|
| `deploy/docker-compose.yml` | `postgres:18-alpine@sha256:...` (mounted at `/var/lib/postgresql`, `05_demo_data.optional.sql` excluded from auto-`initdb`), `redis:8-alpine@sha256:...` (AOF + `--requirepass`), `pgsty/minio@sha256:...` (`9000`/`9001` bound only to `127.0.0.1`), `SPRING_BOOT_ADMIN_CLIENT_ENABLED="false"`, fail-closed `SMARTDOCK_AI_CONFIG_KEY` / `SMARTDOCK_MCP_HEADERS_KEY` / `SMARTDOCK_KB_CREDENTIAL_KEY` / `SMARTDOCK_JWT_SECRET`, `SMARTDOCK_STORAGE_WRITE_FREEZE`, `read_only: true` + `cap_drop: ALL`, and optional `tools` / `conversion` profiles. | **Intact** |
| `deploy/backend/Dockerfile`, `deploy/frontend/Dockerfile`, `deploy/converter/Dockerfile`, `deploy/tools/Dockerfile` | All base images pinned by immutable `@sha256:<64-hex>` digests (`bellsoft/liberica-openjdk-rocky:21.0.8-cds`, `nginx:1.27-alpine`, `python:3.12-slim`); backend enforces `-Duser.timezone=GMT+8`, UTF-8, `exec` PID 1, and `INSTALL_DOCKER_CLI=false` support. | **Intact** (`check_container_digests.py` green) |
| `deploy/.env.example` | Zero default passwords or hardcoded secrets; preserves `MINIO_IMAGE` `@sha256`, `SMARTDOCK_STORAGE_WRITE_FREEZE=false`, three distinct encryption keys, `SMARTDOCK_JWT_SECRET`, `SMARTDOCK_BOOTSTRAP_TOKEN`, `SMARTDOCK_CONVERTER_TOKEN`, and OpenSandbox `SMARTDOCK_RUNTIME_SANDBOX_*` settings. | **Intact** |

---

## 2. Decision: Keep `VITE_APP_MONITOR_ADMIN` and `VITE_APP_SNAILJOB_ADMIN` Empty by Default & Per-Environment Configuration

- **Decision**: **Keep `VITE_APP_MONITOR_ADMIN = ''` and `VITE_APP_SNAILJOB_ADMIN = ''` empty by default in both `frontend/.env.development` and `frontend/.env.production`.**
- **Rationale**:
  1. The fork's standard `deploy/docker-compose.yml` stack does not deploy standalone Spring Boot Admin or SnailJob server containers, explicitly sets `SPRING_BOOT_ADMIN_CLIENT_ENABLED: "false"` on `backend`, and deliberately omits `/monitor` proxy routes in `deploy/frontend/nginx.conf`.
  2. Shipping non-empty placeholder URLs caused the "Operations Monitoring → Application Monitoring / Job Scheduler" pages to render broken `403` / connection-refused iframes whenever those external consoles were absent. When empty, `toExternalHttpUrl(...)` resolves to `''` and renders a clean, honest `<el-empty>` guidance state.
- **How to Configure Per Environment** (Vite statically inlines `import.meta.env.VITE_*` at build time):
  - **Local development**: set `VITE_APP_MONITOR_ADMIN='http://127.0.0.1:<port>'` and/or `VITE_APP_SNAILJOB_ADMIN='http://127.0.0.1:<port>'` in a gitignored `frontend/.env.development.local` file (or export them in the shell launching Vite).
  - **Staging / production**: only when standalone Spring Boot Admin or SnailJob consoles are deployed behind authenticated HTTPS endpoints, pass `VITE_APP_MONITOR_ADMIN` / `VITE_APP_SNAILJOB_ADMIN` via build-time environment variables (or gitignored `frontend/.env.production.local`) **before** running `npm run build:prod`, then rebuild the `smartdock-frontend` image. Never expose unauthenticated admin consoles on public ports.

---

## 3. Demo Mode (`PR !56`) Behavior & Interaction with the Fork's Turkish Documentation

- **Two-Tier Toggle (Off by Default / Fail-Closed)**:
  - The `sys_config` key `demo.enabled` (seeded as `'false'` by `20261225_demo_mode.sql`) takes precedence and can be toggled live in **System → System Settings** without restarting the backend; when unset, `DemoAccountService` falls back to `smartdock.demo.enabled` (`DEMO_MODE`, default `false`).
  - While disabled, the login page hides the one-click demo banner and `POST /auth/demo-login` rejects all requests.
- **Dedicated Demo Account Guards**:
  - An account is treated as the demo account only when all four conditions hold: default tenant `000000`, username matching `smartdock.demo.username` (`DEMO_USERNAME`, default `demo`), role `demo_member`, and not super-admin (protections remain active on existing `demo` sessions even after the switch is turned off).
  - **5 self-service mutation locks**: blocks password change, profile edit, email change, third-party social binding, and password reset for `demo` (super-admins can still reset it in User Management without triggering a forced-password-change deadlock).
  - **Scoped menus, dedicated quota, and daily reset**: restricts enterprise admin navigation to Profile & Analytics, Mission Center, and AI Assistant; enforces a dedicated daily quota (`30` rounds + `10` web searches); automatically purges and resets `demo`-owned data daily at `04:00` without touching other users.
- **Interaction with Turkish Documentation (`README.md`, `docs/deploy.tr.md`, `deploy/README.tr.md`)**:
  - Turkish UI strings for the demo entry banner (`frontend/src/lang/tr_TR.ts`: `demoEnter`, `demoLogging`, `demoTag`, `demoHint`; `auth.tr_TR.ts`: `demoNote`) are already localized (`Demo · Kayıt gerekmez ｜ Demoya gir →`).
  - **Clear separation from `05_demo_data.optional.sql`**: Turkish quick-start and deployment docs previously referenced `05_demo_data.optional.sql` (`admin` / `user001`–`user003` with password `admin123`) as manual demo seed data. That SQL file is strictly for **offline local development** and must never be loaded in production; public or shared showcase environments must instead keep `05_demo_data.optional.sql` unloaded and toggle **Demo Mode (`demo.enabled`)**, whose `demo` account uses a non-disclosed random BCrypt hash and passwordless one-click entry.

---

## 4. Multi-Lane Parallel Local Development Ports & Proxy Variables (`PRs #7` & `#9`)

Single-instance defaults and acceptance ports remain **frontend `5188`** and **backend `8090`**. For running multiple parallel worktrees on the same host without editing tracked files, allocate paired lanes (`5188–5197` / `8090–8099`):

| Variable | Consumed By | Default | Parallel Lane Example (Lane 2) |
|---|---|---|---|
| `SMARTDOCK_SERVER_PORT` | `backend/script/bin/start-backend.sh` / `start-backend.ps1` (or `--server.port`) | `8090` | `SMARTDOCK_SERVER_PORT=8091 ./script/bin/start-backend.sh` |
| `VITE_APP_PORT` | `frontend/vite.config.ts` (`process.env.VITE_APP_PORT` overrides `.env.development`) | `5188` | `VITE_APP_PORT=5189` (or `npx vite --port 5189 --host --strictPort`) |
| `VITE_API_PROXY_TARGET` | `frontend/vite.config.ts` (`/dev-api` HTTP + WS/SSE proxy target) | `http://localhost:8090` | `VITE_API_PROXY_TARGET=http://localhost:8091` |
