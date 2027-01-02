**中文** | [English](upstream-deploy-config-assessment.en.md) | [Türkçe](upstream-deploy-config-assessment.tr.md)

# 上游同步部署与配置变更评估记录：演示模式、监控与调度管理台地址、多路并行开发端口 (`SMD-57`)

- **追溯标识**：`SMD-57` / `UC-SMD-BACKLOG` / `SMD-FS-BACKLOG` / `SMD-F-57`
- **上游基准引用**：
  - 演示模式（上游 PR `!56`，`4acef5eb` / `ac8a8dea`）：系统设置实时开关 `demo.enabled` 与专用演示账号 `demo` 防护；
  - 前端监控与调度管理台地址默认清空（上游 2026-12-29 缺陷清理批，`23419979`）：清空 `VITE_APP_MONITOR_ADMIN` 与 `VITE_APP_SNAILJOB_ADMIN` 默认值；
  - 多路并行本地开发端口与代理变量（上游 PR `#7` `e678b914` 与 PR `#9` `4712cf3e`）：`VITE_APP_PORT`、`VITE_API_PROXY_TARGET` 与 `SMARTDOCK_SERVER_PORT`。
- **执行边界**：本批次仅做配置核验、架构决策归档、三语部署文档同步与 CI 门禁固化，**不执行任何真实环境部署或容器重启**。
- **自动化验证与 CI 门禁**：`scripts/check_smd57_deploy_config.py`（已接入 `scripts/ci_gate.py`）

---

## 1. 分叉侧 Compose、Dockerfile 与 `deploy/.env.example` 同步后完整性核验

对同步后的容器与部署清单逐项核查，分叉侧全部架构与供应链基线保持完好、零回退：

| 清单文件 | 分叉侧核心设置 | 核验结论 |
|---|---|---|
| `deploy/docker-compose.yml` | `postgres:18-alpine@sha256:...`（挂载 `/var/lib/postgresql`，`05_demo_data.optional.sql` 默认不挂入 `initdb`）、`redis:8-alpine@sha256:...`（开启 AOF 与 `--requirepass`）、`pgsty/minio@sha256:...`（`9000`/`9001` 仅绑 `127.0.0.1`）、`SPRING_BOOT_ADMIN_CLIENT_ENABLED="false"`、`SMARTDOCK_AI_CONFIG_KEY` / `SMARTDOCK_MCP_HEADERS_KEY` / `SMARTDOCK_KB_CREDENTIAL_KEY` / `SMARTDOCK_JWT_SECRET` 必填注入、`SMARTDOCK_STORAGE_WRITE_FREEZE` 写冻结护栏、只读根文件系统 + `cap_drop: ALL` + OpenSandbox `tools` / `conversion` 可选 profile。 | **完整保留** |
| `deploy/backend/Dockerfile`、`deploy/frontend/Dockerfile`、`deploy/converter/Dockerfile`、`deploy/tools/Dockerfile` | 全部基础镜像均按不可变 `@sha256:<64-hex>` 摘要钉死（`bellsoft/liberica-openjdk-rocky:21.0.8-cds`、`nginx:1.27-alpine`、`python:3.12-slim`）；后端固定 `-Duser.timezone=GMT+8`、UTF-8 与 `exec` PID 1，支持 `INSTALL_DOCKER_CLI=false`。 | **完整保留**（`check_container_digests.py` 全绿） |
| `deploy/.env.example` | 零默认弱口令与零硬编码密钥；保留 `MINIO_IMAGE` `@sha256`、`SMARTDOCK_STORAGE_WRITE_FREEZE=false`、三把独立字段加密钥匙、`SMARTDOCK_JWT_SECRET`、`SMARTDOCK_BOOTSTRAP_TOKEN`、`SMARTDOCK_CONVERTER_TOKEN` 与 OpenSandbox `SMARTDOCK_RUNTIME_SANDBOX_*` 变量。 | **完整保留** |

---

## 2. 决策：`VITE_APP_MONITOR_ADMIN` 与 `VITE_APP_SNAILJOB_ADMIN` 保持默认留空及按环境配置方式

- **决策结论**：**保持 `frontend/.env.development` 与 `frontend/.env.production` 中 `VITE_APP_MONITOR_ADMIN = ''` 和 `VITE_APP_SNAILJOB_ADMIN = ''` 默认留空。**
- **依据**：
  1. `deploy/docker-compose.yml` 标准五件套不额外部署独立的 Spring Boot Admin 或 SnailJob 服务端容器，且后端显式设置 `SPRING_BOOT_ADMIN_CLIENT_ENABLED: "false"`，`deploy/frontend/nginx.conf` 亦按安全加固口径不代理外部监控控制台路由。
  2. 旧版非空默认地址会在未部署外部控制台的环境中导致「运行监控 → 应用监控 / 任务调度中心」内嵌 `<iframe>` 直接报错 `403` 或连接拒绝；留空后前端 `toExternalHttpUrl` 解析为空串，自动渲染清晰的「当前部署未接入」空态提示（`<el-empty>`）。
- **按环境配置方式**（因 `import.meta.env.VITE_*` 在 Vite 构建期静态内联）：
  - **本地开发**：在 gitignored 的 `frontend/.env.development.local` 中设置 `VITE_APP_MONITOR_ADMIN='http://127.0.0.1:<port>'` 或 `VITE_APP_SNAILJOB_ADMIN='http://127.0.0.1:<port>'`（或启动 Vite 时由进程环境变量注入）。
  - **测试 / 生产部署**：在运行 `npm run build:prod` 打包前端产物前，通过构建机环境变量或 gitignored 的 `frontend/.env.production.local` 注入真实可达的 HTTPS 控制台地址（须为有效 `http://` 或 `https://` URL，经外层鉴权网关保护，禁止将无鉴权监控端口裸露公网），随后重建 `smartdock-frontend` 镜像。

---

## 3. 演示模式（PR `!56`）行为口径及与土耳其语主文档的衔接

- **双层开关与默认关闭（Fail-Closed）**：
  - 数据库参数 `sys_config` 键 `demo.enabled`（默认 `'false'`，由 `20261225_demo_mode.sql` 幂等写入）优先级最高，超级管理员在「系统 → 系统设置」拨动开关后经缓存刷新**即时生效、无需重启后端**；参数未配置时回退 `application.yml` 的 `smartdock.demo.enabled`（环境变量 `DEMO_MODE`，默认 `false`）。
  - 关闭状态下：登录页不渲染一键演示入口，`POST /auth/demo-login` 接口直接拒绝。
- **专用演示账号四重判定与安全护栏**：
  - `DemoAccountService` 仅当满足「默认租户 `000000` + 用户名匹配 `smartdock.demo.username`（环境变量 `DEMO_USERNAME`，默认 `demo`）+ 拥有 `demo_member` 角色 + 非超级管理员」四项条件时才认定为演示账号（即使中途关闭开关，已在线的 `demo` 会话仍受防篡改锁与菜单收窄保护）。
  - **五路自助改号锁死**：禁止演示账号修改密码、个人资料、邮箱、第三方账号绑定与找回密码（管理员仍可在后台「用户管理」重置密码且不触发强制改密死锁）。
  - **菜单收窄、专属配额与每日自动复原**：业务后台仅展示「画像与分析 / 任务中心 / AI 助手」（隐藏能力中心、系统管理与平台运营）；每日固定配额 `30` 回合 + `10` 次联网搜索；定时任务每天 `04:00` 自动清理并复原演示账号自身会话与个人数据，不影响同租户其他真实账号。
- **与土耳其语主文档（`README.md` / `docs/deploy.tr.md` / `deploy/README.tr.md`）中 `05_demo_data.optional.sql` 的区别与协同**：
  - 前端土耳其语语言包（`frontend/src/lang/tr_TR.ts` 的 `login.demoEnter` / `demoLogging` / `demoTag` / `demoHint` 及 `auth.tr_TR.ts` 的 `demoNote`）已完整本地化，开启 `demo.enabled` 后土耳其语界面直接展示「`Demo · Kayıt gerekmez ｜ Demoya gir →`」。
  - **两者严格区分**：`05_demo_data.optional.sql` 是供本地快速试用、手工通过 `psql -f` 导入的**离线开发种子**（含 `admin` 与 `user001`~`user003` 及公开密码 `admin123`，生产环境严禁导入）；而 **演示模式（`demo.enabled` + `demo` 账号）** 由正式迁移 `20261225_demo_mode.sql`（及幂等补建脚本 `backend/script/demo/demo-account-seed.sql`）创建，密码为丢弃明文的随机 BCrypt 哈希、访客免密一键体验且无法改密。生产或公开体验环境若需开放访客试用，应使用「系统设置 → 演示模式」开关，**绝不在生产库执行 `05_demo_data.optional.sql`**。

---

## 4. 本机多路并行开发端口与代理环境变量（PR `#7` / `#9`）

单路默认与验收端口保持不变：**前端 `5188`、后端 `8090`**。当同一台开发机需要并行启动多套前后端工作树时，按以下环境变量成对错开端口（前端 `5188–5197`，后端 `8090–8099`），无需改动任何受版本控制的配置文件：

| 变量名 | 作用位置 | 默认值 | 多路并行示例（第 2 路） |
|---|---|---|---|
| `SMARTDOCK_SERVER_PORT` | `backend/script/bin/start-backend.sh` / `start-backend.ps1`（或 `--server.port`） | `8090` | `SMARTDOCK_SERVER_PORT=8091 ./script/bin/start-backend.sh` |
| `VITE_APP_PORT` | `frontend/vite.config.ts`（`process.env.VITE_APP_PORT` 优先于 `.env.development`） | `5188` | `VITE_APP_PORT=5189`（或 `npx vite --port 5189 --host --strictPort`） |
| `VITE_API_PROXY_TARGET` | `frontend/vite.config.ts`（`/dev-api` 反向代理目标，支持 HTTP 与 WebSocket/SSE） | `http://localhost:8090` | `VITE_API_PROXY_TARGET=http://localhost:8091` |
