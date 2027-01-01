[中文](CHANGELOG.md) | **English** | [Türkçe](CHANGELOG.tr.md)

# Changelog

All notable changes to SmartDock releases are documented in this file following [Keep a Changelog](https://keepachangelog.com/en/1.1.0/) and Semantic Versioning (SemVer).

---

## [2.0.0-i18n] - 2027-01-01 (`v2.0.0-i18n`)

`v2.0.0-i18n` is SmartDock's global multi-language and reproducible open-source release milestone, delivering full **Chinese (`zh-CN`), English (`en-US`), and Turkish (`tr-TR`)** localization alongside supply-chain security hardening, transactional and billing correctness guarantees, script sandbox isolation, end-to-end observability, and LTS runtime/datastore upgrades.

### 1. Multi-Language Support (`zh-CN` / `en-US` / `tr-TR`)

- **Full Frontend UI Localization (`vue-i18n` 11.3)**: Localized the AI agent workspace (conversation stream, file panel, upload dialogs, automation task editor, HITL write-confirmation cards, sub-agent directory, and process rows), Capability Center, Extension Market, credit/wallet billing and Pricing Center, sandbox runtime monitors, and User Profiling & Behavior Analytics views across `zh-CN`, `en-US`, and `tr-TR`.
- **Backend Resource Bundles & Tri-Lingual Documentation**: Unified backend `i18n/messages` bundles and published complete tri-lingual documentation sets across root `README.{md,en.md,zh.md}`, `AGENTS.{md,en.md,tr.md}`, `CONTRIBUTING.{md,en.md,tr.md}`, and `docs/` manuals, architecture guides, deployment runbooks, roadmaps, and interactive diagram pages.
- **Automated Documentation & Locale Link Gate**: Added `scripts/check_docs_i18n_links.py` to enforce same-language internal link targeting, heading anchor resolution, translated image `alt` attributes, Mermaid diagram localization, and safety-warning purity.

### 2. Security Fixes & Supply-Chain Hardening

- **Fail-Closed Startup Key & JWT Validation**: `EncryptKeyStartupRunner` and `KbCredentialKeyStartupRunner` validate `SMARTDOCK_AI_CONFIG_KEY`, `SMARTDOCK_MCP_HEADERS_KEY`, `SMARTDOCK_KB_CREDENTIAL_KEY` (distinct 16/24/32-byte ASCII keys), and `SMARTDOCK_JWT_SECRET` at boot, refusing startup on missing, malformed, or legacy built-in keys with zero secrets tracked in git.
- **Immutable Container Digest Pinning (`@sha256:`)**: Every Dockerfile base image and service image across `deploy/docker-compose*.yml` and `backend/script/docker/docker-compose.yml` is pinned by 64-hex SHA-256 digest and verified continuously by `scripts/check_container_digests.py`.
- **SHA-Pinned GitHub Actions & Zero-Allowlist Secret Scanning**: `.github/workflows/pr-ci.yml` executes strictly on `pull_request` with minimal `contents: read` permissions, 40-char commit-SHA action pins, zero-allowlist `gitleaks` scanning, and Apache-2.0 `LICENSE` / `NOTICE` attribution verification.

### 3. Correctness Guarantees

- **Human-in-the-Loop (HITL) Write Approval**: Write tools pause before database mutation in the default Ask-First mode to present a structured confirmation card; cancellation causes zero side effects while approval executes and records an audit entry.
- **Idempotent Event Ledger & Request Guards**: The profiling engine enforces unique `(tenant, source, event_uid)` append-only ingestion so duplicate deliveries are safely ignored and replayable; mutating endpoints are guarded by `@RepeatSubmit` and distributed locks.
- **Dual-Track Credit/Wallet Billing & Margin Guardrails**: Consolidated explicit credit pricing and wallet billing with non-negative margin red/yellow guardrails in the Pricing Center to prevent negative-margin misconfiguration and duplicate deductions.
- **Expert-Team Completion Reconciliation & Input Deduplication**: Reconciles runtime rows against `plan_json` so missing member runs transition to `partial` / `failed` rather than false `completed`; registers `InputMessageDeduplicationMiddleware` for AgentScope 2.1 multi-turn conversations.

### 4. Sandbox Hardening (Off by Default)

- **Local Docker Isolation Route**: Ephemeral per-run containers enforce `--network none`, read-only root filesystem, non-root UID execution, all Linux capabilities dropped, `no-new-privileges`, and `1 CPU / 512 MiB / 128 PIDs` limits.
- **OpenSandbox HTTP Service Route (Recommended)**: Decouples the backend completely from host `docker.sock` access via an isolated HTTP control plane backed by `@sha256:`-pinned non-root tool images (`python:3.12-slim`) and per-run disk write caps.

### 5. Observability & CI Quality Gates

- **Cross-Thread Trace Propagation & Turn Telemetry**: Propagates `traceId` MDC context seamlessly across Java 21 virtual threads, `@Async` tasks, and background workers via `context-propagation` 1.1.4; exposes live tool-step durations, credit consumption breakdowns, and 90-day knowledge-base retrieval audit logs.
- **Free Local-First PR CI Gate (`scripts/ci_gate.py`)**: Enforces workflow policy hygiene, strict contributor/owner anonymity, zero skipped or weakened tests, `gitleaks` secret checks, stack-aware verification, and **>=85% bundle and per-module test coverage**.

### 6. LTS & Datastore Stack Upgrades

- **Backend Runtime & Agent Stack**: Java 21 LTS (virtual threads enabled), Spring Boot `3.5.14`, Spring AI `1.1.5`, AgentScope `2.1.0`, Sa-Token `1.45.0`, and MyBatis-Plus `3.5.16`.
- **PostgreSQL 18 Upgrade (`SMD-38`)**: Upgraded production Compose and backup tooling to `postgres:18-alpine@sha256:...` with the `/var/lib/postgresql` volume layout, tri-lingual feature-adoption records, and `scripts/check_pg18_adoption.py`.
- **Redis 8 Upgrade (`SMD-39`)**: Upgraded cache, distributed locks (`RLock`), rate limiters (`RRateLimiter`), and refresh-token storage to `redis:8-alpine@sha256:...` (`--requirepass` and `--appendonly yes`) with verified Redisson `3.52.0` compatibility and `scripts/check_redis8_adoption.py`.
- **Frontend Stack**: Vue `3.5.30`, TypeScript, Element Plus `2.13.5`, Pinia `3.0.4`, Vue Router `5.0.3`, and Vue I18n `11.3.0`.

### 7. Upgrade & Tagged Release References

- For fresh installation, migration, and tagged release steps, see the [Deployment Guide](docs/deploy.en.md), [PostgreSQL 18 Feature-Adoption Record](docs/decisions/postgresql-18-feature-adoption.en.md), [Redis 8 Feature-Adoption Record](docs/decisions/redis-8-feature-adoption.en.md), and [v2.0.0-i18n Release Readiness Record](docs/decisions/v2-0-0-i18n-release.en.md).
