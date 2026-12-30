[中文](architecture.md) | **English** | [Türkçe](architecture.tr.md)

# SmartDock Architecture Guide

This document is for developers who want to "understand this codebase": it starts with the global layering, then breaks down key decision points module by module.

> **To read layer by layer along the code hierarchy**: see [Backend Architecture Deep Dive](backend-architecture.en.md) (build layers / four-layer package structure / per-domain business interfaces / end-to-end agent pipeline, including core class and method tables) and [Frontend Architecture Deep Dive](frontend-architecture.en.md) (startup chain / dynamic routing and permissions / request layer / three assistant hosts and AGUI event consumption). This document retains a module-level overview as an index and cross-reference for the two deep dives; in case of any discrepancy, the `file:line` evidence in the deep dives takes precedence.
>
> **For a web edition with flowcharts and checklists**: [Backend Developer Manual](backend-dev-manual.en.html) (12 chapters · 34 diagrams) and [Frontend Developer Manual](frontend-dev-manual.en.html) (13 chapters · 20 diagrams) can be opened directly in a browser; text inside the diagrams can be selected and copied, and wider diagrams can be clicked to zoom in.

## 1. Global Layering

![SmartDock Technical Architecture](images/architecture.svg)

[Can't read this diagram clearly? Zoom in →](diagrams.en.html#architecture)

The diagram above is a module-level view (two engines + built-in demo + platform components + data and external services); within [README](../README.en.md)
the formal system architecture diagram (`images/architecture-system.png`) puts ports, connection types, and component descriptions on a single chart—use that one as the reference when reading the code.

Below is where the same layering lands in the repository:

```
┌─ frontend (Vue3 + Element Plus)
│    views/smartdock/{mission,todo,audit,notice,dashboard,profile}   ← microkernel page family
│    api/smartdock/core/*                                            ← contract layer (1-to-1 with backend endpoints)
├─ ruoyi-admin (composition root)
│    web/adapter/*    ← cross-module port adapters (notification bridge / audit probe); dependency arrows converge here
│    com.smartdock.shared.bootstrap  ← first-boot owner creation (first account on empty DB; token from env)
├─ ruoyi-modules
│    ruoyi-mission            microkernel (zero dependency on any business module)
│    ruoyi-profile-engine     profile engine (depends only on common modules)
│    ruoyi-file-security      file security (depends on ruoyi-system port interfaces & ruoyi-risk reporting, never implementations)
│    ruoyi-risk / ruoyi-ai-billing / ruoyi-assistant
│    ruoyi-system             platform base + platform steering shared pieces (module gates / deploy mode / forced password change) + extension market
└─ ruoyi-common/*     RuoYi framework common modules (mybatis/satoken/redis/oss/...)
```

**Iron Rule of Dependencies**: The micro-kernel never imports any sibling module; all cross-module collaboration converges on a
unidirectional dependency where "port interfaces are defined on the consumer side and implementations live in the admin composition root (web/adapter)."

## 2. Micro-Kernel (ruoyi-mission, package com.smartdock.mission)

### 2.1 Data Model (Three Core Tables + Notifications)

- `task`: Task header. Three-state `status ∈ {DRAFT, COLLECTING, CLOSED}`;
  `assignee_user_ids` (target members) and `auditor_user_ids` (reviewers) are JSONB arrays,
  `audit_mode = PUBLISHER` (direct review by publisher).
- `task_field`: Dynamic field definition. `field_type ∈ {text, number, date, select, multi_select, attachment}`,
  the select family carries the `options` array, and `required` is 0/1.
- `submission`: Submission. Multiple rows for the same (task, user) represent **multiple versions** (incrementing version),
  `status ∈ {PENDING_AUDIT, APPROVED, REJECTED}`; `data` JSONB stores field values.
- `notice`: In-app notifications. `dedup_key` + partial unique index (a unique constraint active only on rows matching a condition; `uk_notice_dedup`) achieves idempotent delivery.

### 2.2 State Machine and Key Invariants

![Built-in demo: Task and submission state machine](images/business-flow.svg)

[Can't read this diagram clearly? Zoom in →](diagrams.en.html#business-flow)

Below is the text version of the same state machine (refer to the code for exact transition conditions):

```
Task:       DRAFT ──publish──▶ COLLECTING ──close(requires in-flight submissions audited)──▶ CLOSED
Submission: (none) ──submit──▶ PENDING_AUDIT ──approve──▶ APPROVED
                                      └──reject──▶ REJECTED ──resubmit(new version)──▶ PENDING_AUDIT
```

- Members can submit only during the `COLLECTING` phase; duplicate submissions are blocked when PENDING_AUDIT/APPROVED already exists.
- Resubmitting after a return generates a new version, while older versions are retained as read-only (audit trail).
- The `audit` table records every decision in an append-only manner, and the `trail` endpoint aggregates and replays them by submission.

### 2.3 Permission Anchors (Minimal Set)

| Permission String | Purpose |
|---|---|
| `smartdock:task:list/add/edit/publish` | Publisher side |
| `smartdock:submission:submit` | Member side (submit / my submissions) |
| `smartdock:audit:audit` | Review decisions and queue |
| `smartdock:notice:list` | In-app notifications |

`GET /task/{id}` returns the three-part `{task, fields, mySubmission}` payload so the frontend detail page fetches everything in one request.

## 3. Profile Engine (ruoyi-profile-engine, package com.smartdock.profile)

Three tables of the event-sourced architecture: `profile_event` (raw events, partitioned into domains by `source`) →
`profile_score_dimension`/`profile_score_rule` (dimension and rule configuration) →
`profile_score_snapshot` (score snapshots, retaining history). Recalculations leave a batch audit trace via `profile_recalc_batch`.

Query endpoints (anchor `profile:score:query`): `/profile/subject/page` (subject pagination),
`/profile/score/{source}/{subjectId}` (latest snapshot + history), `/profile/dimension/list`.

Onboarding a new business domain takes only two steps: write events to `profile_event` (or call the publish API on the admin endpoint),
then configure dimension rules and trigger recalc—no engine code changes required.

Batches 1–4 expand four subdomains on top of this foundation while still sharing a single event ledger:

| Subdomain | Core Tables | Description |
|---|---|---|
| Common Protocol | `profile_protocol`, `profile_schema_registry`, `profile_identity_link/merge` | `profile.protocol/v1` registration; lightweight Schema validation; anonymous → logged-in identity merging |
| Scoring Model | `profile_score_model`, `profile_model_run/snapshot` | Binning + weight JSON model; RFM is merely a preset; snapshot chain tracks trends |
| Tag Segmentation / Review | `profile_segment*`, `profile_review_queue`, `profile_engine_config` | Rule-based / static-list segmentation; low-score review suppresses duplicate queueing; per-source toggle for auto-recalculation |
| Analytics Center | `analytics_session/daily/funnel` | Sessionization (explicit sessionId or 30-minute split) → daily rollup → trends / funnels / retention / custom |

The Analytics Center adds no extra tracking instrumentation: it reuses `profile_event` (under the single-source model, all event writes converge into the built-in unified source).
Data enters the system through only two paths: internal business systems use the event protocol (`ProfileEventPublisher`), and offline data uses CSV import;
both paths pass through idempotency and Schema validation (the external website collection endpoint was removed on 2026-10-23).

## 4. File Security (ruoyi-file-security, package com.smartdock)

OSS upload event → `OssUploadedEventListener` ticket creation, evaluation order (order cannot be swapped):

```
⓪ Guard hard block (macro / spoofed extension / sensitive-word hit → REJECTED)
⓪.5 Feedback / assistant category exemption (EXEMPT)
① Global master switch
② Admin exemption
③ Category review-required config
④ All others → PENDING (manual review queue)
```

Review decisions generate `FILE_REVIEW_REJECT` notifications (bridged to the micro-kernel notification table via admin's FileReviewNoticeAdapter).

## 5. Agent Runtime (ruoyi-assistant)

- Agents register in the AGUI registry by `agentId` and enter uniformly through `POST /agui/run/{agentId}` (with the built-in `smartdock-assistant` assistant application; this endpoint is provided by the starter jar and is not in this repository's source tree);
- SSE streaming: on the frontend, streaming goes through `api/smartdock/assistant/aguiClient.ts` via `fetch + ReadableStream` (`utils/sse.ts` is the in-app notification EventSource, not the conversation stream);
- Three-tier tool loop: 21 platform tools (`ToolRegistry`) + 3 `BizToolProvider` SPIs (mission/profile/analytics, 14 business tools in total) + tenant-level MCP; page context is carried along with the chat dialog;
- Session state is persisted in the `agentscope` schema (JDBC state store, isolated in a dedicated schema);
- Billing: dual-track wallet/credits in ai-billing (`tenant_wallet`, `ai_credit_ledger`);
  the idempotency key covers duplicate frames only within the same subscription—replays across subscriptions or after agent reconstruction may still incur duplicate billing (this boundary is acknowledged in the `BillingModelDecorator` comments);
- Package structure: new code goes only into `com.smartdock.assistant.<layer>`, with each of the four layers having a distinct role—
  controller acts solely as a gatekeeper (permissions/parameters/response wrapping), service orchestrates use cases,
  domain holds entities (`model/`) and cross-layer interfaces (`gateway/`), and infrastructure holds gateway implementations;
  the entire `com.smartdock.assistant.legacy` tree was eliminated in Batch 9 (2026-11-21) and the directory no longer exists—do not recreate a legacy directory (see the guardrails section in `backend/AGENTS.md` for details).

### 5.1 Platform Pivot: Shared Components and Extension Marketplace (2026-12-14)

Code added for the platform pivot does not introduce new Maven modules; instead, it lands in three existing modules by domain:

| Package | Module | Responsibility | Key Classes |
|---|---|---|---|
| `com.smartdock.shared.module` | `ruoyi-system` | Business module gates and toggles: HTTP endpoints intercepted by `@ModuleEndpoint` ownership; background jobs use `@ModuleEntry` + `ModuleGate`; toggle write endpoints, dependency closure, auditing, and restore points | `ModuleGateImpl`, `ModuleGateInterceptor`, `ModuleEndpointRegistry`, `ModuleSwitchService`, `ModuleCatalogService` |
| `com.smartdock.shared.deployment` | `ruoyi-system` | Deployment modes (`solo` / `shared` / `org`) and owner: mode switching, fallback checks, and identity criteria for module management | `DeploymentService`, `DeploymentModes`, `DeploymentController` |
| `com.smartdock.shared.security` | `ruoyi-system` | Mandatory password change: flag reading, hard-gate interception, allowlist, and exception rendering | `PwdChangeRequiredInterceptor`, `PwdChangeRequiredPaths`, `PwdChangeFlagService` |
| `com.smartdock.shared.bootstrap` | `ruoyi-admin` | First-boot owner creation: `/auth/bootstrap` status and creation, reading password from config property `smartdock.bootstrap.token` (compatible with environment variables) | `BootstrapController`, `BootstrapService`, `BootstrapTokens` |
| `com.smartdock.market` | `ruoyi-system` | Extension marketplace: catalog / details / install / enable & disable / update / uninstall / source management, manifest validation, and unified responses | `ExtensionMarketController`, `ExtensionMarketService`, `ExtensionManifestValidator`, `ThemeExtensionHandler` |
| `com.smartdock.assistant.market` | `ruoyi-assistant` | Persistence handlers for the two marketplace extension types (skill packs and connectors) | `SkillPackExtensionHandler`, `ConnectorExtensionHandler` |

> For evaluation rules on module gates and toggles, see [Design Trade-offs](design-decisions.en.md) Item 26; for the three deployment modes and the division of responsibilities between Workbench and Enterprise Admin, see Item 27; for initial-install owner creation, see Item 28; for the extension marketplace distributing manifests without credentials, see Item 29; for sensitive write endpoints in Solo / Shared recognizing only owner, see Item 30; for expert review, frozen snapshots, and permissions, see Item 33.
>
> Official extension manifest seeding lives in `ruoyi-admin` inside `com.smartdock.market.support.ExtensionCatalogSeeder`, and the manifest file is `backend/ruoyi-admin/src/main/resources/market/official-catalog.json`.

## 6. Frontend Contract Layer

`frontend/src/api/smartdock/core/` maps one-to-one with backend endpoints and serves as the **single source of truth** between frontend and backend:
the RuoYi interceptor returns `R<T>` envelopes as-is, and for `TableDataInfo` returns bare `{total, rows}`—
unwrapping is unified inside the core layer so pages consume only business shapes.

## 7. Test Map

- Micro-kernel state machine / three-party authorization: `ruoyi-mission` module tests
- Engine scoring / recalculation: `ruoyi-profile-engine`
- Adapter bridging (cross-tenant / idempotency): `ruoyi-admin/src/test/.../adapter`
- Frontend: 122 vitest test files (AGUI frame parsing / assistant state transitions / token guards, etc.; `environment` is still `node`, with no jsdom component mount tests and no E2E); refer to the current `npm test` output for the exact test case count
