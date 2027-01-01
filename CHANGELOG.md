**中文** | [English](CHANGELOG.en.md) | [Türkçe](CHANGELOG.tr.md)

# 更新日志 (Changelog)

本文件记录 SmartDock 各正式发布版本的重要变更，遵循 [Keep a Changelog](https://keepachangelog.com/zh-CN/1.1.0/) 与语义化版本（SemVer）规范。

---

## [2.0.0-i18n] - 2027-01-01 (`v2.0.0-i18n`)

`v2.0.0-i18n` 是 SmartDock 面向全球多语言协作与开源可复现交付的里程碑版本，完成 **中文 (`zh-CN`)、英文 (`en-US`)、土耳其语 (`tr-TR`)** 全栈国际化覆盖，并同步收敛供应链安全、业务与账本正确性、脚本沙箱隔离、可观测性以及 Java / PostgreSQL / Redis 数据底座升级。

### 1. 多语言支持 (`zh-CN` / `en-US` / `tr-TR`)

- **前端全界面三语本地化（`vue-i18n` 11.3）**：完成智能体工作台（会话流、文件面板、上传弹窗、自动化任务编辑器、写操作 HITL 确认卡片、子智能体目录与过程行）、能力中心与扩展市场、积分/钱包计费与定价中心、沙箱与运行环境监控、用户画像与行为分析中心在 `zh-CN`、`en-US`、`tr-TR` 三种语言下的完整翻译与布局适配。
- **后端国际化消息与三语文档体系**：统一后端 `i18n/messages` 资源束，提供根 `README.{md,en.md,zh.md}`、`AGENTS.{md,en.md,tr.md}`、`CONTRIBUTING.{md,en.md,tr.md}` 以及 `docs/` 架构、部署、沙箱、画像引擎、智能体引擎、路线图与交互式图表页的三语镜像。
- **自动化文档链接与语种一致性门禁**：通过 `scripts/check_docs_i18n_links.py` 强制校验跨文档相对链接、标题锚点、图片 `alt` 文本、Mermaid 图表与部署安全提示不出现未翻译残留或错链。

### 2. 安全修复与供应链加固

- **启动期密钥与 JWT 强校验（Fail-Closed）**：`EncryptKeyStartupRunner` 与 `KbCredentialKeyStartupRunner` 在启动阶段强制校验 `SMARTDOCK_AI_CONFIG_KEY`、`SMARTDOCK_MCP_HEADERS_KEY`、`SMARTDOCK_KB_CREDENTIAL_KEY`（16/24/32 位互异 ASCII 密钥）及 `SMARTDOCK_JWT_SECRET`；缺失、长度错误或沿用旧内置密钥一律拒绝启动，仓库跟踪文件零明文密钥。
- **全量容器镜像不可变摘要钉死（`@sha256:`）**：所有 Dockerfile 基础镜像与 `deploy/docker-compose*.yml`、`backend/script/docker/docker-compose.yml` 中的服务镜像均钉死 64 位 SHA-256 摘要，并由 `scripts/check_container_digests.py` 门禁守护。
- **GitHub Actions 40 位提交 SHA 钉死与零白名单密钥扫描**：`.github/workflows/pr-ci.yml` 仅在 `pull_request` 最小只读权限（`contents: read`）下运行，所有第三方 Action 钉死 40 位提交 SHA，配合 `gitleaks` 零白名单增量扫描与 Apache-2.0 `LICENSE` / `NOTICE` 完整性校验。

### 3. 正确性与幂等保障

- **写操作执行前人工确认（HITL）**：默认「先问」模式下一切写工具在落库前暂停并弹出确认卡片，明确展示变更影响；取消零副作用，确认后执行并写入审计流水。
- **事件账本与接口请求幂等**：画像引擎遵循 `(tenant, source, event_uid)` 唯一约束与 append-only 事件账本，重复投递安全忽略且支持重放对账；写接口统一由 `@RepeatSubmit` 与分布式锁防护。
- **双轨积分/钱包计费与利润护栏**：统一显式积分定价与钱包计费双轨模型，定价中心提供保底利润红黄线拦截与套餐双利润护栏，杜绝负毛利误配与并发重复扣费。
- **专家团终态对账与输入去重**：修复专家团缺失运行行时误判 `completed` 的问题，按 `plan_json` 对账并将缺行映射为 `partial` / `failed`；接入 `InputMessageDeduplicationMiddleware` 消除多轮历史重传导致的上下文膨胀。

### 4. 沙箱加固（默认关闭）

- **本地 Docker 强隔离路线**：单次任务容器启用 `--network none` 断网、只读根文件系统（read-only rootfs）、非 root 用户、全量 Linux Capabilities 剥离、`no-new-privileges` 以及 `1 CPU / 512 MiB / 128 PIDs` 资源上限。
- **OpenSandbox 服务隔离路线（推荐）**：后端仅通过受控 HTTP API 与 OpenSandbox 通信，彻底解除后端与宿主机 `docker.sock` 的接触；使用按 `@sha256:` 钉死的非 root 工具镜像（`python:3.12-slim`）及单次磁盘写入配额限制。

### 5. 可观测性与质量门禁

- **跨线程链路追踪与运行明细**：通过 `context-propagation` 1.1.4 实现 `traceId` MDC 在虚拟线程、`@Async` 与后台工人间的无损传播；对话过程行实时呈现工具步耗时、输入输出摘要与本轮积分消耗，知识库检索保留结构化审计日志。
- **本地优先免费 PR CI 门禁（`scripts/ci_gate.py`）**：统一串联工作流安全策略、匿名与身份脱敏检查、禁止删改/跳过测试守卫、`gitleaks` 扫描、栈变更感知构建单测及 **≥85% 整体与单模块覆盖率门禁**。

### 6. LTS 与数据底座升级

- **后端运行时与 AI 引擎**：Java 21 LTS（虚拟线程默认开启）、Spring Boot `3.5.14`、Spring AI `1.1.5`、AgentScope `2.1.0`、Sa-Token `1.45.0`、MyBatis-Plus `3.5.16`。
- **PostgreSQL 18 升级（`SMD-38`）**：生产编排与备份脚本升级至 `postgres:18-alpine@sha256:...` 与 `/var/lib/postgresql` 标准挂载布局，配套三语特性采纳记录与 `scripts/check_pg18_adoption.py` 门禁。
- **Redis 8 升级（`SMD-39`）**：缓存、分布式锁（`RLock`）、限流（`RRateLimiter`）与令牌刷新存储升级至 `redis:8-alpine@sha256:...`（开启 `--requirepass` 与 `--appendonly yes`），完成 Redisson `3.52.0` 兼容性验证与 `scripts/check_redis8_adoption.py` 门禁。
- **前端工程栈**：Vue `3.5.30`、TypeScript、Element Plus `2.13.5`、Pinia `3.0.4`、Vue Router `5.0.3`、Vue I18n `11.3.0`。

### 7. 升级与标签发布指引

- 全新部署与存量升级步骤详见 [部署指南](docs/deploy.md)、[PostgreSQL 18 特性采纳记录](docs/decisions/postgresql-18-feature-adoption.md)、[Redis 8 特性采纳记录](docs/decisions/redis-8-feature-adoption.md) 与 [v2.0.0-i18n 发布准备记录](docs/decisions/v2-0-0-i18n-release.md)。
