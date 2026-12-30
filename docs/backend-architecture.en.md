[中文](backend-architecture.md) | **English** | [Türkçe](backend-architecture.tr.md)

# SmartDock Backend Architecture Deep Dive: Code Hierarchy, Core Classes, and Request Flows

> **What this document solves**: Understanding what each folder does, which components a request passes through from the browser to the database, and exactly which classes and methods an Agent traverses from a single user prompt to a streaming response.
>
> **Baseline**: Current working tree as of 2026-12-15; packages and statistics related to the platform pivot have been verified against this codebase snapshot. Line numbers in historical call chains may drift as the code evolves—**class names and method names serve as stable anchors**.
>
> **How to read**: On your first pass, read Sections 0, 2, and 3 to build an overall mental model of "modules — layers — requests"; jump straight to Section 4 to look up a specific business domain; jump to Section 5 (the heaviest section in this document) if you only want to understand the Agent; see Sections 5.14 and 9 for troubleshooting.
>
> **Web version**: For the developer manual edition of the same content (26 flowcharts + checklists + troubleshooting trees), see [backend-dev-manual.html](backend-dev-manual.en.html).
>
> **Relationship to older documents**: `docs/architecture.md` is a module-level overview, and `docs/agent-engine.md` is a dedicated Agent guide; this document is the **code-level deep dive**. Whenever the three conflict, this document and the current code take precedence; 6 outdated assertions in the older documents are listed in Appendix C.

---

## 0. One-Minute Overview

Start by remembering three sentences:

1. **This is a monolith, not microservices.** A single `ruoyi-admin` process loads all 9 business modules and 24 common components into the same JVM; modules invoke one another through Maven dependencies and Spring Beans rather than HTTP calls.
2. **Business code is partitioned by "domain" and organized into "four layers" inside each domain.** Profiling, analytics, collection demo, risk control, billing, file security, system management, and AI assistant each occupy a module; inside every domain, code follows the fixed `controller → service → domain → infrastructure/mapper` structure, and new code goes exclusively into `com.smartdock.<domain>.<layer>`.
3. **The Agent entry point lives in a framework JAR, not in this repository.** The `/agui/run/{agentId}` HTTP endpoint is provided by AgentScope's `agentscope-agui-spring-boot-starter`; this repository is responsible for three things: **gatekeeping** (`AssistantRuntimeContextResolver` handles login, permissions, quotas, and persistence), **assembly** (`AssistantAgentFactory` wires models, tools, and middleware into a `ReActAgent`), and **framing** (`AssistantEventEnricher` translates engine events into AGUI events and custom cards understood by the frontend).

A panoramic view (each subsequent section unpacks one part of it):

```mermaid
flowchart TB
  subgraph L1["Access Layer"]
    FE["Frontend Vue 3<br/>Pages / AGUI Client"]
  end
  subgraph L2["ruoyi-admin Monolith Process (default 8090)"]
    direction TB
    SEC["Filter Chain + Sa-Token<br/>Auth / Permissions / Tenant"]
    subgraph L3["Business Domains"]
      MISSION["ruoyi-mission<br/>Collection Demo"]
      PROFILE["ruoyi-profile-engine<br/>Profiling + Analytics"]
      ASSIST["ruoyi-assistant<br/>AI Assistant"]
      BILL["ruoyi-ai-billing<br/>Models & Billing"]
      RISK["ruoyi-risk<br/>Risk Control"]
      FILE["ruoyi-file-security<br/>File Security"]
      SYS["ruoyi-system<br/>Users / Roles / Menus / Tenants"]
    end
    COMMON["ruoyi-common/*<br/>24 Shared Modules"]
  end
  subgraph L4["Data & External Services"]
    PG[("PostgreSQL 17<br/>Business Tables + agentscope schema")]
    REDIS[("Redis / Redisson<br/>Cache / Locks / Sessions")]
    OSS["Object Storage MinIO"]
    LLM["Model Providers<br/>OpenAI-Compatible API"]
  end
  FE -->|HTTP / SSE| SEC
  SEC --> L3
  L3 --> COMMON
  L3 --> PG
  L3 --> REDIS
  FILE --> OSS
  ASSIST --> LLM
  BILL --> PG
```

---

## 1. Glossary (Skim First — Not Re-explained Later)

| Term | Plain-English Explanation |
|---|---|
| **Module** | A Maven subproject that compiles into a JAR. For example, `ruoyi-assistant` is the "AI Assistant" JAR. |
| **Package** | A Java folder namespace, such as `com.smartdock.assistant.controller`. |
| **Controller** | Front-desk receptionist: only does three things—accept parameters, verify permissions, and wrap results into a unified response format. Contains no business logic. |
| **Service** | Business manager: orchestrates a use case—for example, "publish task" updates status, writes an event, and sends notifications in sequence. |
| **Mapper** | Warehouse keeper: solely responsible for interacting with database tables and writing SQL. |
| **BO / VO / DTO / Query** | The four-piece data set: `*Bo` for input parameters, `*Vo` for output responses, `*DTO` for cross-module transfer, and `*Query` for query filters. |
| **Gateway (Port)** | A "socket" interface: the domain layer defines "what capability I need," and the infrastructure layer provides the implementation. Keeps the business layer free from direct dependencies on databases or external services. |
| **SPI** | "Extension socket standard": this repository defines the interface, and other modules plug into it according to the standard. Business tools for the AI Assistant work via SPI. |
| **Decorator** | Nesting dolls: adds behavior layer by layer without modifying the original object. A model decorator simply "does one thing before and one thing after sending the actual request." |
| **Middleware** | Pipeline checkpoint: every step the Agent takes (reasoning/acting) passes through it, allowing interception, rewriting, or bypassing. |
| **SSE** | Server-Sent Events: a unidirectional pipe over which the server continuously pushes data to the browser. Used for streaming chat responses. |
| **AGUI** | An "Agent ↔ Frontend" event protocol: `RUN_STARTED`, `TEXT_MESSAGE_CONTENT`, `TOOL_CALL_*`, etc. The frontend renders UI elements based on event types. |
| **HITL** | Human-In-The-Loop: a step that requires a human to click "Confirm / Cancel" before execution can proceed. |
| **R&lt;T&gt;** | Unified backend response envelope: `{ code, msg, data }`. |
| **TableDataInfo** | Paginated response envelope: `{ total, rows }`. |
| **Tenant** | A customer organization. Almost all business tables include `tenant_id`, and a MyBatis plugin automatically appends isolation predicates. |
| **Idempotent** | Delivering the same request multiple times produces the effect of a single execution. The event ledger enforces this with a unique key on `(tenant, source, event_uid)`. |
| **Snapshot Chain** | Takes and stores a "photo" on every scoring run, linked together via `prev_snapshot_id` so you can trace how a score changed over time. |
| **Event Ledger** | The `profile_event` table, append-only (insert-only, never updated in place), from which all user profiles and analytics are derived. |
| **Composition Root** | The `web/adapter` package inside `ruoyi-admin`: when Module A needs a capability from Module B without depending directly on B, the bridge is wired in the composition root. |

---

## 2. Global Code Hierarchy

### 2.1 Build Hierarchy: Four-Part Aggregation

The root `backend/pom.xml` aggregates only 4 items:

```text
ruoyi-vue-plus (root pom, packaging=pom)
├── ruoyi-admin          ← Sole runnable web service (entry class org.dromara.DromaraApplication)
├── ruoyi-common         ← 24 shared modules (pom aggregation)
├── ruoyi-extend         ← 2 standalone services (Monitor server, SnailJob scheduler server)
└── ruoyi-modules        ← 9 business modules (pom aggregation)
```

Startup class of `ruoyi-admin`:

- Path: `backend/ruoyi-admin/src/main/java/org/dromara/DromaraApplication.java`
- Key annotations: `@SpringBootApplication(scanBasePackages = {"org.dromara", "com.smartdock"})`
- There are historical reasons for the two scan roots: `org.dromara.*` covers the RuoYi foundation and the main assistant codebase, while `com.smartdock.*` holds new domain code. **New code must only go into `com.smartdock.<domain>.<layer>`—do not add new business classes under `org.dromara`** (see the package hygiene gate in `backend/AGENTS.md` for details).

### 2.2 Business Modules at a Glance (with Codebase Size)

| Module | main Java | Controller | One-Line Responsibility | Key Dependencies |
|---|---:|---:|---|---|
| `ruoyi-admin` | 37 | 5 | Startup class, login authentication, cross-module adapters (`web/adapter`), startup Runners, first-boot owner provisioning (`shared.bootstrap`) | Depends on all business modules below |
| `ruoyi-system` | 248 | 25 | Users/roles/menus/departments/dictionaries/parameters/tenants/OSS/notifications/monitoring; platform-pivot shared components (`shared.module` / `shared.deployment` / `shared.security`) and extension marketplace (`market`) | Depends only on common |
| `ruoyi-mission` | 43 | 7 | Built-in collection demo: task → entry → submission → review → notification | profile-engine, assistant-spi |
| `ruoyi-profile-engine` | 189 | 18 | Profile engine + behavioral analytics center (two packages: `com.smartdock.profile` / `com.smartdock.analytics`) | assistant-spi |
| `ruoyi-assistant` | 335 | 28 | AI Assistant: AGUI, sessions, memory, skills, MCP, HITL, automation, billing decorators; marketplace handlers (`assistant.market`) | mission, system, ai-billing, assistant-spi |
| `ruoyi-assistant-spi` | 5 | 0 | Business tool SPI contract (pure JDK + Lombok, zero business dependencies) | None |
| `ruoyi-ai-billing` | 134 | 12 | AI model configuration, pricing, usage, wallets, credits, service fees, reconciliation | system |
| `ruoyi-risk` | 67 | 8 | Risk control: risk events, scoring, disposition, CAPTCHA, sensitive words, automated content moderation | system |
| `ruoyi-file-security` | 35 | 1 | File security scanning (fileguard) + manual file review (file-review) | risk, system |
| `ruoyi-job` | 11 | 0 | SnailJob executor examples (billing DAG, etc.), no business tables | common-job |

> Counting notes: main Java file counts are tallied under `src/main/java/**/*.java`; Controller counts are tallied under `*Controller.java`; figures are as of 2026-12-15. The monitoring server and SnailJob server under `ruoyi-extend` run as standalone processes and are not counted as business modules.

### 2.3 Module Dependency Graph (Who Can Call Whom)

```mermaid
flowchart TB
  ADMIN["ruoyi-admin<br/>Bootstrap + Composition Root"]
  MISSION["ruoyi-mission<br/>Collection Demo"]
  PROFILE["ruoyi-profile-engine<br/>Profiling + Analytics"]
  ASSIST["ruoyi-assistant<br/>AI Assistant"]
  SPI["ruoyi-assistant-spi<br/>Business Tool Socket"]
  BILL["ruoyi-ai-billing<br/>Models & Billing"]
  RISK["ruoyi-risk<br/>Risk Control"]
  FILE["ruoyi-file-security<br/>File Security"]
  SYS["ruoyi-system<br/>System Management"]
  JOB["ruoyi-job<br/>SnailJob Sample"]
  COMMON["ruoyi-common/*<br/>24 Shared Modules"]

  ADMIN --> MISSION
  ADMIN --> PROFILE
  ADMIN --> ASSIST
  ADMIN --> BILL
  ADMIN --> RISK
  ADMIN --> FILE
  ADMIN --> SYS
  ADMIN --> JOB
  MISSION --> PROFILE
  MISSION --> SPI
  PROFILE --> SPI
  ASSIST --> MISSION
  ASSIST --> BILL
  ASSIST --> SYS
  ASSIST --> SPI
  BILL --> SYS
  RISK --> SYS
  FILE --> RISK
  FILE --> SYS
  MISSION -.-> COMMON
  PROFILE -.-> COMMON
  ASSIST -.-> COMMON
  BILL -.-> COMMON
  RISK -.-> COMMON
  FILE -.-> COMMON
  SYS -.-> COMMON
```

**Three Iron Rules of Dependency**:

1. **`ruoyi-common/*` never depends on any business module in reverse.** Common modules only provide capabilities (MyBatis, Redis, Sa-Token, OSS, etc.) and have zero awareness of business domains.
2. **Business modules avoid importing each other directly whenever possible.** When cross-module calls are necessary, use "Port + Composition Root Adapter": the consumer defines an interface (`FileReviewGate`, `RiskBehaviorSink`, `MissionReviewProbe`), and the implementation lives in `ruoyi-admin/src/main/java/org/dromara/web/adapter/`. This converges dependency arrows at the composition root while keeping business modules unidirectional.
3. **`ruoyi-mission` is a demo, not core.** It depends on the profile engine (translating collection actions into profile events) and `assistant-spi` (plugging collection tools into the AI Assistant), whereas the profile engine never depends back on mission.

### 2.4 Package Hierarchy: Domain-First + Four Layers

Package names for new code have only one valid shape:

```text
com.smartdock.<domain>.<layer>
  domain: profile / analytics / mission / risk / aibilling / filesecurity / assistant / shared
  layer:  controller / service / mapper / domain/bo / domain/vo / domain/model
          / domain/gateway / infrastructure / query / protocol / engine / tools / support / config
```

What goes into each layer (one-line version):

| Layer | What Belongs Here | What Is Forbidden |
|---|---|---|
| `controller` | Permission annotations, parameter validation, calling services, returning `R<T>` | Business decisions, calling Mappers directly |
| `service` | Use-case orchestration, transaction boundaries, cross-table workflows | HTTP details, SQL |
| `domain` | Entities (`model`), input/output models (`bo/vo`), cross-layer interfaces (`gateway`) | Heavy Spring annotation coupling, direct dependencies on infrastructure |
| `infrastructure` | Gateway implementations, external service clients, model/billing implementations | Business use-case orchestration |
| `mapper` | MyBatis-Plus Mapper interfaces + XML | Business rules |

Packages added during the platform pivot (2026-12-14) also follow this exact layout without introducing new Maven modules:

```text
com.smartdock.shared.module      → ruoyi-system    Business module gates, toggles, audit, and restore points
com.smartdock.shared.deployment  → ruoyi-system    Deployment modes (solo / shared / org) and owner
com.smartdock.shared.security    → ruoyi-system    Forced password-change flag and hard gate
com.smartdock.market             → ruoyi-system    Extension marketplace catalog / install / source management
com.smartdock.shared.bootstrap   → ruoyi-admin     First-boot owner creation (/auth/bootstrap)
com.smartdock.assistant.market   → ruoyi-assistant Two marketplace handlers: skill packages / connectors
```

> For the responsibilities and key classes of each package, see §5.1 of [Architecture Overview](architecture.en.md).

**What `legacy` looks like now**: The entire `com.smartdock.assistant.legacy` tree was eliminated in Batch 9 (2026-11-21), and the directory no longer exists; the rule remains unchanged: new features go exclusively into `com.smartdock.assistant.<layer>`—never recreate a legacy directory. Currently, there are 335 main Java files under the `assistant` root (counted on 2026-12-15).

### 2.5 Quick Reference: Commands and Entry Points

| Concern | Where to Look |
|---|---|
| Startup class | `ruoyi-admin/.../org/dromara/DromaraApplication.java` |
| Global exception handling | `ruoyi-common/ruoyi-common-web/.../handler/GlobalExceptionHandler.java` |
| Login / permission interception | `ruoyi-common/ruoyi-common-security/.../config/SecurityConfig.java` |
| Tenant plugin | `ruoyi-common/ruoyi-common-tenant/.../config/TenantConfig.java` |
| MyBatis plugin ordering | `ruoyi-common/ruoyi-common-mybatis/.../config/MybatisPlusConfig.java` |
| Cross-module adapters | `ruoyi-admin/.../org/dromara/web/adapter/` |
| Agent factory | `ruoyi-assistant/.../assistant/engine/core/AssistantAgentFactory.java` |
| AGUI identity gatekeeper | `ruoyi-assistant/.../assistant/engine/core/AssistantRuntimeContextResolver.java` |
| AGUI event framing | `ruoyi-assistant/.../assistant/engine/core/AssistantEventEnricher.java` |

---

## 3. Lifecycle of a Standard HTTP Request

Let's start with a standard business request without an Agent. Once you understand this chain, the Agent pipeline is simply the same path with a few extra gates.

```mermaid
sequenceDiagram
  autonumber
  participant B as Browser
  participant P as Vite Proxy /dev-api
  participant F as Servlet Filter Chain
  participant S as Sa-Token Interceptor
  participant C as Controller
  participant V as Service
  participant M as MyBatis-Plus
  participant DB as PostgreSQL / Redis

  B->>P: HTTP + Authorization: Bearer xxx
  P->>F: Forward to 8090
  F->>F: TraceId → XSS → Repeatable-read body
  F->>S: Enter Spring MVC
  S->>S: Auth state + clientId consistency + @SaCheckPermission
  S->>C: Allow
  C->>C: BO parameter validation (@Validated)
  C->>V: Call Service use case
  V->>M: Mapper / LambdaQuery
  M->>M: Tenant plugin → Data scope → Pagination → Optimistic lock
  M->>DB: SQL
  DB-->>M: Rows
  M-->>V: Entity
  V-->>C: VO / Business result
  C-->>B: R<T> or TableDataInfo
```

### 3.1 Seven Cross-Cutting Checkpoints and What Each Controls

| Order | Checkpoint | Key Classes | What It Controls | What Happens When It Fails |
|---:|---|---|---|---|
| 1 | TraceId | `TraceIdFilter` (`ruoyi-common-web`) | Generates a `traceId` per request and writes it into MDC and response headers | Logs cannot be correlated across a single request |
| 2 | XSS | `XssFilter` | Sanitizes request parameters according to `xss.enabled` | Rich text may be falsely stripped; configure `excludeUrls` to exempt |
| 3 | Repeatable body | `RepeatableFilter` | Allows `@RequestBody` to be read multiple times | Encryption/audit handlers fail to read the request body |
| 4 | Login & permissions | `SecurityConfig` + `SaInterceptor` | Verifies login session, `clientId` consistency, and `@SaCheckPermission` | 401/403; async dispatches pass straight through (required for Agent SSE) |
| 5 | Tenant | `TenantLineInnerInterceptor` | Automatically appends `tenant_id` predicates to SQL | Hand-written SQL may fail with "column does not exist" and requires `@InterceptorIgnore` |
| 6 | Data permissions | `PlusDataPermissionInterceptor` | Restricts visible rows by role/department | Unauthorized data reads |
| 7 | Pagination / optimistic lock | `PaginationInnerInterceptor` / `OptimisticLockerInnerInterceptor` | Enforces max page size of 500 and version CAS | Full-table scans, concurrent lost updates |

**Why the tenant plugin runs first**: MyBatis-Plus plugins execute in registration order. The tenant predicate must be injected first so that downstream data-permission and pagination plugins operate on a table that is already tenant-isolated. This order is hardcoded in `MybatisPlusConfig`—do not rearrange it.

### 3.2 The Controller's "Three Gatekeeping Duties"

Taking `TaskController` as an example:

```java
@SaCheckPermission("smartdock:task:publish")
@PostMapping("/publish/{taskId}")
public R<Void> publish(@PathVariable Long taskId) {
    taskService.publish(taskId, LoginHelper.getUserId());
    return R.ok();
}
```

1. **Permissions**: `@SaCheckPermission` must use the three-segment format (`domain:resource:action`); two-segment strings fail to match the super-admin wildcard `*:*:*`.
2. **Parameters**: Validation annotations such as `@NotNull`/`@Size` on BOs; failures are uniformly converted into HTTP 400 responses by `GlobalExceptionHandler`.
3. **Return value**: `R.ok(data)` or `TableDataInfo`, which frontend interceptors unwrap according to the envelope contract.

**What Controllers must never do**: Inject Mappers directly, manage transactions, or call another module's Service directly. ArchUnit's `LayeringTest` catches any "Controller directly depending on a Mapper or borrowing Services from another module."

### 3.3 The Service's "Three Duties"

1. **Orchestration**: Call multiple Mappers or domain services in use-case order.
2. **Transactions**: Mark cross-table writes with `@Transactional(rollbackFor = Exception.class)` so they execute within a single transaction.
3. **Event publishing**: Translate business actions into profile events (`ProfileEventPublisher`) or Spring events (notifications/auditing), while minding transaction boundaries—database writes inside `afterCommit` must use `REQUIRES_NEW`, otherwise they will roll back along with the outer transaction.

---

## 4. Domain-by-Domain Breakdown

This section walks through each business domain in order: **what the domain does → where the code lives → endpoint map → core classes and methods → primary flow → key takeaways**.

> Endpoint counting methodology: Across the repository under `ruoyi-modules`, there are 108 Controllers and 674 method-level `@*Mapping` endpoints in total (including 37 Controllers and 204 endpoints in assistant; counted from method-level mapping annotations on `*Controller.java` under `src/main` as of 2026-12-22). Rather than listing all 674 methods one by one, this section maps them out by "Controller + primary flow"; to inspect a specific endpoint, run a global search for the Controller class name shown in the tables.

### 4.1 Profile Engine (profile)

**In one sentence**: Records "events" generated by business systems into an append-only ledger, then derives from that ledger who a user is, what score they hold, which cohorts they belong to, and whether manual review is needed.

**Code location**: `backend/ruoyi-modules/ruoyi-profile-engine/src/main/java/com/smartdock/profile/`

#### 4.1.1 Data Model (Meet the Four Core Tables First)

| Table | Purpose | Key Columns |
|---|---|---|
| `profile_event` | Event ledger, append-only | Unique `(tenant_id, source, event_uid)`; `event_name`, `subject_id`, `session_id`, `occurred_at`, `props` JSONB |
| `profile_subject` | Subject (user / anonymous device) | `subject_type`, `subject_id`, first-seen / last-seen timestamps |
| `profile_score_dimension` / `profile_score_rule` | Scoring dimensions and weight rules | Dimension enable toggle, rule JSON |
| `profile_score_snapshot` | "Photo" taken on each scoring run | `total_score`, `grade`, `prev_snapshot_id` (chain pointer) |

#### 4.1.2 Endpoint Map

| Subdomain | Controller | Base Path | Methods | Permission Prefix |
|---|---|---|---:|---|
| Query / Overview | `ProfileQueryController` | `/profile` | 8 | `profile:score:query`, etc. |
| Admin / Ingestion | `ProfileAdminController` | `/profile` | 4 | `profile:event:publish`, `profile:recalc:run` |
| Right to Erasure | `ProfileDeletionController` | `/profile/deletion` | 3 | `profile:deletion:*` |
| Export Logs | `ProfileExportController` | `/profile/export` | 1 | `profile:export:query` |
| Source Configuration | `ProfileSourceConfigController` | `/profile/source-config` | 1 | `profile:engine:query` |
| Identity Graph | `ProfileIdentityController` | `/profile/identity` | 2 | `profile:identity:*` |
| Ingestion Protocol | `ProfileProtocolController` | `/profile/protocol` | 5 | `profile:protocol:*` |
| Schema | `ProfileSchemaController` | `/profile/schema` | 3 | `profile:schema:*` |
| Scoring Models | `ProfileScoreModelController` | `/profile/model` | 17 | `profile:model:*` |
| Weight Rules | `ProfileRuleController` | `/profile/rule` | 12 | `profile:rule:edit` |
| Dimension Governance | `ProfileDimensionController` | `/profile/dimension` | 8 | `profile:dimension:edit` |
| Scenario Templates | `ProfileScenarioController` | `/profile/scenario` | 5 | `profile:scenario:edit` |
| Segmentation / Outreach | `ProfileSegmentController` | `/profile/segment` | 16 | `profile:segment:*`, `profile:reach:*` |
| Low-Score Review | `ProfileReviewController` | `/profile/review` | 7 | `profile:review:*` |
| PII Fields | `ProfilePiiFieldController` | `/profile/pii` | 3 | `profile:pii:*` |

#### 4.1.3 Primary Flow: How an Event Turns into a Score

```mermaid
flowchart LR
  A["Business Action<br/>(publish task / submit / login / risk)"] --> B["ProfileEventPublisher<br/>publish / publishQuiet"]
  B --> C["prepare: tenant / length / schema validation<br/>+ identity resolution resolveAndLink"]
  C --> D["After transaction commit (afterCommit)"]
  D --> E["ProfileEventMapper.insertIgnore<br/>profile_event (idempotent)"]
  E --> F["upsert profile_subject<br/>+ analytics_visitor_first_seen"]
  D --> G["ProfileRecalcTrigger<br/>@Async debounce"]
  D --> H["AnalyticsRollupTrigger<br/>@Async 2s debounce"]
  G --> I["ProfileScoreEngine.recalcSubject"]
  I --> J["profile_score_snapshot<br/>prev_snapshot_id chain"]
  I --> K["ProfileReviewService<br/>Low-score review"]
  H --> L["AnalyticsService.rebuildRecent"]
  L --> M["AnalyticsSessionizer<br/>Session rebuild"]
  M --> N["analytics_session"]
  L --> O["analytics_daily"]
```

**Core Classes and Core Methods**:

| Class | Path | Core Methods | What It Does |
|---|---|---|---|
| `ProfileEventServiceImpl` | `profile/event/ProfileEventServiceImpl.java` | `publish` / `publishQuiet` | Standard publish triggers "scoring + aggregation," whereas quiet triggers aggregation only (high-frequency actions like mission skip repeated scoring) |
| Same as above | Same as above | `publishBatchDetailed` | Writes records individually in isolated transactions and returns written/duplicated/failures for exact reconciliation during CSV backfills |
| Same as above | Same as above | `writePrepared` | Writes the event via `insertIgnore` inside `REQUIRES_NEW`, then upserts the subject / first-seen timestamp in a separate short transaction |
| `ProfileScoreEngine` | `profile/engine/ProfileScoreEngine.java` | `recalcSubject(source, subjectType, subjectId)` | Loads enabled dimensions + latest rules, calculates per-dimension scores, performs weighted normalization, and writes a snapshot; if no dimensions exist, writes a "placeholder score of 50" marked with `unconfigured` |
| `ProfileRecalcService` | `profile/engine/ProfileRecalcService.java` | `startAndRun` / `resume` | Batch recalculation; records batches in `profile_recalc_batch` and resumes from checkpoints via `last_subject_id` |
| `ProfileScoreModelService` | `profile/engine/ProfileScoreModelService.java` | `run` / `evaluateSubjectIfActive` | Full model evaluation + post-event incremental runs; publish / rollback / version comparison |
| `ProfileSegmentService` | `profile/engine/ProfileSegmentService.java` | `evaluate` / `writeRun` | Rule-based cohort evaluation; writes run + member snapshots + statistics, retaining only the 30 most recent real runs |
| `ProfileReviewService` | `profile/engine/ProfileReviewService.java` | `evaluateAfterRecalc` / `finish` | Enqueues subjects below threshold; auto-closes cases when scores recover; uses conditional UPDATE for manual approval/rejection to prevent concurrency races |
| `ProfileIdentityService` | `profile/identity/ProfileIdentityService.java` | `resolveAndLink` / `unmerge` | Merges anonymous ↔ authenticated subjects; switching accounts on a shared browser only re-links the association without stealing the previous user's identity |

**Key Takeaways**:

- **Idempotency**: Unique key on `(tenant, source, event_uid)` + `insertIgnore`. Duplicate deliveries return false without throwing an error.
- **In-transaction calls**: When `publish` returns true inside a transaction, it only means "accepted"—actual ledger persistence happens in `afterCommit`; use `publishBatchDetailed` when exact reconciliation is required.
- **Snapshot chain**: Linked via `prev_snapshot_id`, using `advisoryXactLock("score:...")` under concurrency to prevent the chain from forking into a tree.
- **PII**: `profile_pii_field` is a global field dictionary (**no tenant_id**), which is intentional: field definitions are shared across tenants.

### 4.2 Analytics Center (analytics)

**In one sentence**: Without adding any extra tracking instrumentation, directly reuses the `profile_event` ledger to reconstruct events into "sessions," then computes daily rollups, trends, funnels, retention, and user paths.

**Code location**: `backend/ruoyi-modules/ruoyi-profile-engine/src/main/java/com/smartdock/analytics/`

#### 4.2.1 Endpoint Map

| Controller | Base Path | Methods | What It Controls |
|---|---|---:|---|
| `AnalyticsController` | `/analytics` | 25 | Overview, trends, breakdown, funnels, retention, sessions, paths, custom reports, CSV import, rebuild, real-time |
| `AnalyticsHealthController` | `/analytics/health` | 1 | Active source health check |
| `AnalyticsReplayController` | `/analytics/replay` | 5 | Replay jobs: start/resume/pause/list/get |

#### 4.2.2 Session Accounting Rules (Most Error-Prone Calculation in the System)

| Scenario | Rule |
|---|---|
| Explicit `sessionId` present | Uses it directly to generate session key `s:{sessionId}`; one sessionId maps to one session |
| No explicit sessionId | Splits after 30 minutes of inactivity; implicit key `v:{visitor}:{minuteBucket}` **is anchored to the first event** (does not switch buckets on every subsequent event) |
| New visitor | The very first session under a given `source` |
| Bounce | Single-page session; sessions with search activity are not counted as bounces; `page_leave` does not count as "continuation" |
| Late-arriving events | Rebuild window expands backward by up to 7 days so late events do not lose their sessions |

#### 4.2.3 Primary Flow: Events → Sessions → Daily Rollups

```mermaid
flowchart TB
  A["New profile_event"] --> B["AnalyticsRollupTrigger.onEvent<br/>@Async + JVM 2s debounce"]
  B --> C["AnalyticsService.rebuildRecent<br/>Redisson rebuild lock + read watermark"]
  C --> D["AnalyticsSessionizer.rebuild<br/>Delete old window sessions → pull events → build"]
  D --> E{"Has sessionId?"}
  E -- Yes --> F["s:{sessionId}"]
  E -- No --> G["30-min inactivity split<br/>Implicit key anchored to first event"]
  F --> H["analytics_session"]
  G --> H
  H --> I["AnalyticsService.rollup<br/>deleteRange + upsert"]
  I --> J["analytics_daily"]
  J --> K["Trends / Funnels / Retention / Paths / Custom"]
  L["Daily 00:20<br/>AnalyticsDailyBackfillJob"] --> I
```

**Core Classes**:

| Class | Core Methods | What It Does |
|---|---|---|
| `AnalyticsService` | `rebuildRecent` | Rebuilds sessions and daily rollups for the last two days; distributed lock prevents concurrent runs; default window spans D-2 through tomorrow |
| `AnalyticsService` | `backfillDaily` | Recalculates D-1..D-3 daily; idempotent; shares the same entry point for manual backfills |
| `AnalyticsSessionizer` | `rebuild` / `build` | Purely functional session reconstruction; deletes old sessions in the window first, splits events according to rules, and batch-inserts 500 records at a time |
| `AnalyticsRollupTrigger` | `onEvent` | 2-second debounce; multiple events within the coalescing window trigger only once; correctness is safeguarded by the lock in `rebuildRecent` |
| `AnalyticsReplayRunner` | `execute` | `@Async` day-by-day replay progression with day-granularity checkpoints |
| `AnalyticsReportValidator` | `validate` | Security and structural validation for custom reports (prevents injection and out-of-scope access) |

**Key Points**:

- **Analytics Center does not maintain its own event table**: It queries `profile_event` directly, which is why the "single source of truth" holds. The external website collection endpoint was removed on 2026-10-23, leaving only two paths for data to enter the system: business systems go through `ProfileEventPublisher`, and offline data enters via CSV backfill.
- **Debouncing does not equal correctness**: The 2-second in-JVM debounce only saves computation; actual concurrency protection relies on the Redisson lock + watermark. Do not rely on in-JVM flags in multi-instance deployments.

### 4.3 Collection Demo (mission)

**In one sentence**: Retains the minimal closed loop of "task → form filling → submission → review → notification" as the platform's demo capability and the business vehicle for AI tools.

**Code location**: `backend/ruoyi-modules/ruoyi-mission/src/main/java/com/smartdock/`

#### 4.3.1 Endpoint Map

| Controller | Base Path | Methods | What It Manages |
|---|---|---:|---|
| `TaskController` | `/task` | 8 | Task pagination, my tasks, details, create/update/publish/close |
| `SubmissionController` | `/submission` | 2 | Submit, my submissions |
| `AuditController` | `/audit` | 3 | Pending review list, review decision, audit trail |
| `FeedbackController` | `/mission/feedback` | 7 | Product feedback |
| `NoticeController` | `/notice` | 2 | My notifications, mark as read |
| `ChangelogController` | `/changelog` | 5 | Changelog (global table) |
| `StatsController` | `/mission/stats` | 1 | Dual-perspective overview (publisher/member) |

#### 4.3.2 State Machine and Invariants

```mermaid
flowchart LR
  subgraph S1["Task"]
    D["DRAFT"] -->|publish| C["COLLECTING"]
    C -->|"close (in-flight submissions reviewed)"| X["CLOSED"]
  end
  subgraph S2["Submission"]
    P["PENDING_AUDIT"] -->|approve| A["APPROVED"]
    P -->|reject| R["REJECTED"]
    R -->|"resubmit (new version)"| P
  end
```

| Invariant | Description |
|---|---|
| Only members during the `COLLECTING` phase can submit | The submission endpoint rejects requests after the task is closed |
| No duplicate submission for the same (task, user) when `PENDING_AUDIT`/`APPROVED` already exists | Resubmitting after return creates a new version; older versions are retained as read-only |
| CAS for review | Conditional update on `WHERE status='PENDING_AUDIT'` to prevent double review |
| Idempotent notifications | `dedup_key` + partial unique index (a unique constraint active only on rows matching the condition) `uk_notice_dedup` |
| Append-only audit | `audit` is append-only; `trail` aggregates and replays by submission |

#### 4.3.3 Main Flow: Publish → Submit → Review

```mermaid
sequenceDiagram
  autonumber
  participant P as Publisher
  participant T as TaskService
  participant S as SubmissionService
  participant A as AuditService
  participant E as ProfileEventPublisher
  participant N as NoticeService
  P->>T: publish(taskId)
  T->>T: Validate fields / members / reviewers + CAS state transition
  T->>E: task.published (publishQuiet)
  T->>N: Notify each member
  P->>S: submit(taskId, data)
  S->>S: Task status / member check + field validation + new version row
  S->>E: data.submitted (with responseHours)
  S->>N: Notify reviewer
  P->>A: decide(submissionId, PASS/REJECT)
  A->>A: Ownership check + CAS audit status
  A->>E: data.audit_passed / data.audit_rejected
  A->>N: Notify submitter
```

**Core Classes**:

| Class | Core Methods | What It Specifically Does |
|---|---|---|
| `TaskService` | `publish` / `close` | Validate → CAS state transition → translate profile event → notify members |
| `SubmissionService` | `submit` | Task/member/field validation → `insertJsonb` new version → emit event → notify reviewer |
| `AuditService` | `decide` | Ownership validation → `auditStatus` CAS → write `audit` → emit event → notify submitter |
| `NoticeService` | `notify` | Per-user delivery, idempotent on `dedup_key` |
| `ToolProvider` | `tools` / `execute` | Plugs "query tasks / query my to-dos / query submissions / create task" into the AI assistant |

### 4.4 Risk Control (risk)

**In one sentence**: Collects risk events → calculates risk scores (L0–L4) → freezes accounts, triggers CAPTCHAs, or routes cases to the manual review queue as appropriate.

**Code location**: `backend/ruoyi-modules/ruoyi-risk/src/main/java/com/smartdock/risk/`

#### 4.4.1 Endpoint Map

| Controller | Base Path | Methods | What It Manages |
|---|---|---:|---|
| `RiskDashboardController` | `/risk` | 3 | Dashboard, my risk score, specified user's risk score |
| `RiskEventController` | `/risk` | 2 | Event list/details |
| `RiskActionController` | `/risk` | 11 | Enforcement action list/release/review, high-risk profile review |
| `RiskRuleController` | `/risk` | 5 | Rule CRUD and enable/disable |
| `RiskWhitelistController` | `/risk` | 4 | Whitelist |
| `RiskContentConfigController` | `/risk/content-config` | 2 | Automated content moderation toggle |
| `SensitiveWordController` | `/sensitive-word` | 8 | Sensitive word dictionary |
| `RiskCaptchaController` | `/captcha` | 4 | CAPTCHA need/generate/verify/verify-otp |

#### 4.4.2 Main Flow

```mermaid
flowchart LR
  A["Business Action<br/>login / submit / file rejection"] --> B["RiskEventCollector.record<br/>@Async"]
  B --> C{"Whitelist / idempotency key hit?"}
  C -- Yes --> X["Skip"]
  C -- No --> D["risk_event"]
  D --> E["RiskScoreService.assess<br/>Stricter of event score and global score"]
  E --> F{"L0–L4"}
  F -- L3/L4 --> G["RiskActionService<br/>Temp freeze and other actions"]
  F -- L1–L4 --> H["CaptchaService<br/>CAPTCHA difficulty"]
  D --> I["RiskBehaviorSink<br/>→ Profile RISK event"]
  J["Content Moderation<br/>ContentModerationService"] --> B
```

**Core Classes**:

| Class | Core Methods | What It Specifically Does |
|---|---|---|
| `RiskEventCollector` | `record` | `@Async` collection; whitelist/idempotency/rule weights; persists to `risk_event`; also records profile `RISK` behavior |
| `RiskScoreService` | `assess(userId, ip)` | Event-type rule score vs. global cumulative score; `HybridRiskPolicy` takes the stricter of the two and outputs L0–L4 |
| `RiskActionService` | `syncAssessment` | Enforces actions only for L3/L4; expires existing ACTIVE records first, then performs an idempotent insert via the `userId:actionType` unique key |
| `CaptchaService` | `generate` / `verify` | L1–L4 difficulty; stores challenges in Redis; adds OTP for L4; issues a one-time pass upon success |
| `ContentModerationService` | `moderateDetail` | Automated moderation of submitted text; logs `TASK_CONTENT_RISK` on hit; canary toggle determines whether to block |
| `FileReviewServiceImpl` | `reject` | Logs a follow-up `FILE_REJECTED` risk event after file review rejection |

**Key Points**:

- **The two "profile reviews" are not the same thing**: `profile_review_queue` is the profile engine's "low-score review"; `profile_review` is the risk control side's "high-risk profile manual review." Their names look similar, but both their tables and entry points are different.
- **Whitelist takes precedence over rules**: Matching an IP or user whitelist skips evaluation immediately, preventing false positives against internal staff.

### 4.5 Billing (ai-billing)

**In one sentence**: Manages model configurations, pricing, usage, wallets, credits, service fees, and reconciliation; every time AI invokes a model, a usage record is persisted here and funds (or credits) are deducted.

**Code location**: `backend/ruoyi-modules/ruoyi-ai-billing/src/main/java/com/smartdock/`

#### 4.5.1 Endpoint Map

| Controller | Base Path | Methods | What It Manages |
|---|---|---:|---|
| `AiConfigController` | `/ai-config` | 29 | Models / providers / keys / health probes / default slots |
| `AiModelPriceController` | `/ai-model-price` | 7 | Model pricing |
| `AiPriceController` | `/ai-price` | 2 | Effective pricing |
| `AiUsageController` | `/ai-usage` | 5 | Usage query / aggregation |
| `AiCreditController` | `/ai-credit` | 12 | Credit plans / subscriptions / add-on packs / ledger entries |
| `TenantWalletController` | `/tenant-wallet` | 8 | Wallet / top-up / deduction / thresholds |
| `TenantWalletLedgerController` | `/tenant-wallet-ledger` | 1 | Wallet transactions |
| `WalletPaymentOrderController` | `/wallet-payment-order` | 3 | Top-up orders |
| `ServiceChargeRuleController` | `/service-charge-rule` | 5 | Service fee rules |
| `AiDocDomainController` | `/ai-doc-domain` | 5 | Documentation domain whitelist |
| `AiFaviconController` | `/ai/favicon` | 1 | Favicon proxy (anonymous + IP rate limiting) |

#### 4.5.2 Main Flow: How a Single Model Call Is Billed

```mermaid
sequenceDiagram
  autonumber
  participant M as Model Call (BillingModelDecorator)
  participant S as AiBillingService
  participant W as TenantWalletService
  participant C as Credit Service
  participant DB as Ledger Tables

  M->>M: Pre-check balance gate / credit gate
  M->>M: Pass through model stream, aggregate usage
  M->>S: recordTransactional(...) or recordTransactionalUnified(...)
  S->>S: Idempotency key lookup + findEffectivePrice + calculate price
  alt Wallet-only (no prepaid layer)
    S->>W: deductForAiUsageJoinTx
    W->>DB: tenant_wallet + tenant_wallet_ledger
  else Prepaid-first (two-layer coexistence)
    S->>C: deductTwoLayer
    C->>DB: ai_credit_ledger (+ tenant_wallet_ledger fallback for shortfall, only when toggle enabled)
  end
  S->>DB: ai_usage (single usage record)
```

**Core Classes**:

| Class | Core Methods | What It Specifically Does |
|---|---|---|
| `AiBillingService` | `recordTransactional` | Idempotency lookup → fetch effective price → calculate cost → deduct wallet in the same transaction → insert `ai_usage` |
| Same as above | `recordTransactionalUnified` / `recordTransactionalUnifiedDetail` | Prepaid tier first: deducts credits in the same transaction; any shortfall is deducted from the wallet when the balance-fallback toggle is enabled (snapshot `walletFallback:true`), otherwise marked `fallback_off` / `insufficient`; uses wallet-only when there is no prepaid tier |
| `TenantWalletService` | `deductForAiUsageJoinTx` | Conditional UPDATE ("deduct only if balance suffices") and writes ledger entry; insufficient balance leaves an audit trace without blocking |
| `AiCreditServiceImpl` | `preGate` / `deduct` | Dual-bounded deduction across subscription / weekly pool / add-on pack (takes the tighter of the two cap limits and deducts only when both sides suffice); idempotent ledger entries |
| `AiBillingCalculator` | `calculate` | Pure calculation: token/call-based pricing, service fee, currency, billing snapshot |
| `WalletReconcileJob` | `reconcile` | Nightly reconciliation at 02:30 (balance vs. net ledger amount, ledger chain, empty biz_id, assistant billing, two-tier coverage, request_id hygiene); alerts only, never mutates balances |

**Key Points**:

- **The idempotency key is not globally idempotent across all scenarios**: The key for `BillingModelDecorator` is `ai-assistant:{tenant}:{configId}:{instanceId}:{seq}`, which includes `instanceId` and only prevents "duplicate doFinally triggers within the same subscription." Replays across subscriptions or after agent reconstruction generate a new key and may double-record. The code comments explicitly acknowledge this as a known limitation (`BillingModelDecorator.java:38-41`). Older docs stated "idempotency key prevents duplicate billing," which is easily misread as covering all scenarios—corrected here.
- **Insufficient balance does not block responses**: A failed wallet deduction only flags `walletDeducted:false` while the conversation continues, avoiding a sudden cutoff mid-chat when funds run out; however, it leaves an arrears trace for reconciliation.

### 4.6 File Security (file-security)

**In one sentence**: Runs security checks before file upload (macros / spoofing / sensitive content), then determines whether to "exempt / skip / route to manual queue" based on configuration after upload; files remain invisible to others until approved.

**Code location**: `backend/ruoyi-modules/ruoyi-file-security/src/main/java/com/smartdock/`

#### 4.6.1 Endpoint Map

| Controller | Base Path | Methods | What It Manages |
|---|---|---:|---|
| `FileReviewController` | `/fileReview` | 9 | Review list / approve / reject / config / guard stats and logs |

#### 4.6.2 Main Flow: Upload → Evaluation → Review

```mermaid
flowchart TB
  U["Upload File"] --> G{"FileGuardChecker<br/>Extension → Magic bytes → Macro / PDF JS / SVG XSS"}
  G -- Reject --> R["Throw error, file not saved to OSS"]
  G -->|"Pass / Pending"| O["Upload to OSS + insert sys_oss"]
  O --> E["OssFileUploadedEvent (same transaction)"]
  E --> Q{"Evaluation Order"}
  Q --> Q1["Guard hit → PENDING"]
  Q --> Q2["Feedback / assistant category → EXEMPT (logged)"]
  Q --> Q3["Toggle off / admin / category disabled → SKIPPED"]
  Q --> Q4["All others → PENDING"]
  Q4 --> V["Manual Review"]
  V -- Approve --> A["CAS approved; write back avatar"]
  V -- Reject --> J["CAS rejected + notification + risk event"]
```

**Core Classes**:

| Class | Core Methods | What It Specifically Does |
|---|---|---|
| `OssUploadedEventListener` | `onUploaded` | In the same transaction as upload; creates review tickets in the order "guard → feedback/assistant exemption → toggle → admin → category → PENDING" |
| `FileReviewServiceImpl` | `approve` / `reject` | Per-record CAS; writes back avatar on approval; sends notification + risk event on rejection |
| `FileReviewGateImpl` | `isVisibleToCurrentUser` | Access matrix for preview/download/list/delete; deletion cascades to close the review ticket |
| `FileGuardCheckerImpl` | `checkUpload` | Extension whitelist → magic numbers → deep scan for macros / PDF JS / SVG XSS |
| `FileReviewConfigServiceImpl` | `save` | Tenant-level toggles, categories, guard mode, whitelisted extensions |

**Key Points**:

- **Evaluation order cannot be swapped**: A guard hit must ignore config, admin status, and category to enter review directly; feedback/assistant categories are EXEMPT, not PENDING.
- **The read side must also intercept**: Enforcement does not end once review finishes—`preview/download/listByIds` must all pass through `FileReviewGate`, otherwise anyone holding an ossId could bypass review.

### 4.7 System Management (system)

**In one sentence**: The RuoYi foundation: users, roles, menus, departments, dictionaries, parameters, tenants, OSS, notifications, and monitoring. It is also the source of "dynamic menus" and "tenant initialization."

**Code location**: `backend/ruoyi-modules/ruoyi-system/src/main/java/org/dromara/system/`

#### 4.7.1 Endpoint Map (21 Controllers)

| Subdomain | Controller | Base Path |
|---|---|---|
| Users / Roles / Menus / Departments / Posts | `SysUserController` / `SysRoleController` / `SysMenuController` / `SysDeptController` / `SysPostController` | `/system/user`, `/system/role`, `/system/menu`, `/system/dept`, `/system/post` |
| Dictionaries / Parameters / Notifications / Clients | `SysDictTypeController` / `SysDictDataController` / `SysConfigController` / `SysNoticeController` / `SysClientController` | `/system/dict/*`, `/system/config`, `/system/notice`, `/system/client` |
| Tenants / Packages | `SysTenantController` / `SysTenantPackageController` | `/system/tenant`, `/system/tenant/package` |
| OSS | `SysOssController` / `SysOssConfigController` | `/resource/oss`, `/resource/oss/config` |
| Social / Personal Center | `SysSocialController` / `SysProfileController` | `/system/social`, `/system/user/profile` |
| Announcement Portal | `SysNoticePortalController` | `/announcement` |
| Monitoring | `CacheController` / `SysLogininforController` / `SysOperLogController` / `SysUserOnlineController` | `/monitor/*` |

#### 4.7.2 Core Flows: Dynamic Menus and Tenant Initialization

**Dynamic Menus** (source of frontend routes):

```text
sys_menu table
  → SysMenuServiceImpl.selectMenuTreeByUserId(userId)
     Super admin: all menus; Regular user: menus linked to roles + tenant package
  → buildMenus() converts to RouterVo (path/component/meta/hidden/children)
  → GET /system/menu/getRouters
  → Frontend permissionStore.generateRoutes() + router.addRoute()
```

**Tenant Initialization**:

```text
SysTenantServiceImpl.insertByBo
  → Create tenant + initialize package / menus / roles / dictionaries
  → TenantCoreProvisioners.runAll(tenantId)
      → ModuleTenantProvisioningHandler (order=0) inserts 5 module toggle rows (all off by default)
      → AssistantCoreProvisioner inserts default assistant config row
      → BillingCoreProvisioner / FileReviewConfigProvisioner insert default billing / file-review rows
      (Risk's RiskTenantProvisioningHandler still uses the module's own provisioning hook to seed rules on demand)
```

**Core Classes**:

| Class | Core Methods | What It Specifically Does |
|---|---|---|
| `SysOssServiceImpl` | `upload` | Runs `FileGuardChecker` before uploading; inserts `sys_oss` + emits `OssFileUploadedEvent`; deletes object as compensating action on exception |
| `SysUserServiceImpl` | `insertUser` / `updateUserAvatar` | User-to-role/post associations; single-column avatar update (written back after file review approval) |
| `SysTenantServiceImpl` | `insertByBo` | Creates tenant + packages/menus/roles/dictionaries + domain initialization hooks |
| `SysMenuServiceImpl` | `selectMenuTreeByUserId` / `buildMenus` | Menu tree + RouterVo conversion |
| `SysPermissionServiceImpl` | `getMenuPermission` | Aggregates role permissions + menu permissions for Sa-Token authorization checks |

#### 4.7.3 Platform Pivot Shared Components and Extension Marketplace (2026-12-14)

Code for the platform pivot did not introduce a separate Maven module; instead, it is organized by domain across `ruoyi-system`, `ruoyi-admin`, and `ruoyi-assistant`:

| Package | Entry / Key Classes | Description |
|---|---|---|
| `shared.module` | `ModuleController` / `ModuleGateInterceptor` / `ModuleSwitchService` | `/smartdock/module/list`, `/switch`, `/preset`, `/restore-last`; state in `sys_module`, audit in `sys_module_audit` |
| `shared.deployment` | `DeploymentController` / `DeploymentService` | `/smartdock/deployment`, `PUT /mode`; global single-row `sys_deployment` (`mode` + `owner_user_id`) |
| `shared.security` | `PwdChangeRequiredInterceptor` / `PwdChangeFlagService` | Hard gate for mandatory password change; allowlist in `PwdChangeRequiredPaths`, flag read directly from the database per request |
| `market` | `ExtensionMarketController` / `ExtensionMarketService` / `ExtensionManifestValidator` | `/smartdock/market/*`; catalog in `sys_extension`, sources in `sys_extension_source`, installations in `sys_extension_install` |
| `shared.bootstrap` (admin) | `BootstrapController` / `BootstrapService` | `/auth/bootstrap` and `/auth/bootstrap/status`; creates an owner only when no active super admin exists in the default tenant |
| `assistant.market` | `SkillPackExtensionHandler` / `ConnectorExtensionHandler` | Side effects of installing skill packs / connectors into the skill library and MCP service table |

> Module ownership of HTTP endpoints is registered item by item at startup by `ModuleEndpointRegistry`: business packages are assigned by package name, whereas legacy layer-first packages like `com.smartdock.controller.*` must be explicitly annotated with `@ModuleEndpoint`—if ownership cannot be resolved, service startup fails.

### 4.8 Scheduled Jobs (job)

**In one sentence**: `ruoyi-job` holds only SnailJob executor examples (such as billing DAGs) and has no business tables; actual business scheduled jobs are distributed across `@Scheduled` in each business module.

#### 4.8.1 Scheduled Jobs Actually Running (Excluding assistant)

| Class.Method | Schedule | What It Does |
|---|---|---|
| `AnalyticsDailyBackfillJob.backfillRecentDays` | Daily at 00:20 | Backfills D-1..D-3 daily summaries |
| `ProfileOpsJob.refreshSegments` | Hourly at :05 | Refreshes dynamic segments |
| `ProfileOpsJob.scanReviewSla` | Daily at 09:10 | Review SLA overdue reminders |
| `ProfileOpsJob.scanHealth` | Hourly at :15 | Engine health check |
| `ProfileRetentionJob.cleanup` | Daily at 03:30 | Event archiving/cleanup; 30-day rebuild log cleanup |
| `WalletAlertScheduler.scanLowBalance` | Daily at 09:00 | Low-balance alerts |
| `CreditAlertScheduler.scanCreditState` | Daily at 09:10 | Credit expiration / weekly pool / add-on pack alerts |
| `WalletReconcileJob.reconcile` | Daily at 02:30 | Wallet reconciliation (alert-only) |
| `ModelHealthScheduler.patrol` | Daily at 04:00 | Health probes for active models |
| `AiProviderAccessServiceImpl.scheduledBalanceRefresh` | Daily at 04:30 | Provider API key balance refresh |

#### 4.8.2 SnailJob

In `ruoyi-job`, `AlipayBillTask` / `WechatBillTask` / `SummaryBillTask` are DAG examples, and `Test*Job` is a sharding/broadcast/MapReduce example. **They are not business jobs**—do not mistake demo code for production logic.

### 4.9 "Hidden Links" Across Business Domains

These relationships are easy to miss without reading the code:

| Hidden Link | How It Connects |
|---|---|
| Collection → Profile | `TaskService/SubmissionService/AuditService` calls `ProfileEventPublisher.publishQuiet` |
| Collection → Notification | `NoticeService`; file rejections and wallet alerts bridge in via adapters in admin |
| Risk Control → Profile | `RiskBehaviorSinkAdapter` writes risk behaviors as profile events in `source=risk` |
| File → Risk Control | `RiskEventCollector.record(FILE_REJECTED)` after file rejection |
| File → Notification | `FileReviewNoticeEvent` → `FileReviewNoticeAdapter` → `NoticeService` |
| Billing → Notification | `WalletAlertEvent` → `WalletAlertNoticeAdapter` → `NoticeService` |
| Profile → Collection | Segment outreach `ProfileReachChannel` is implemented by mission's `InAppReachChannel` (in-app notifications) |
| Assistant → Business | `BizToolProvider` SPI: three providers—mission/profile/analytics |

---

## 5. Agent Runtime (Key Focus of This Guide)

> This chapter answers: "From the moment I send a message in the input box to the answer streaming word by word onto the screen, what exactly does it pass through?" and "What does each core class and core method specifically do?"

### 5.1 First, Distinguish: What Belongs to the Framework vs. This Repository

Many people reading the codebase for the first time cannot find the Controller for `/agui/run` because it **is not in this repository**.

| Capability | Ownership | Exact Location |
|---|---|---|
| `POST /agui/run/{agentId}` endpoint | **Framework JAR** | `io.agentscope.spring.boot.agui.mvc.AguiRestController` inside `io.agentscope:agentscope-agui-spring-boot-starter:2.1.0-beta2` |
| SSE transport, SseEmitter, timeouts | **Framework JAR** | `AguiMvcController` |
| AGUI protocol orchestration (resolving context/agent/adapter) | **Framework JAR** | `AguiRequestProcessor` |
| Agent registry, thread session cache | **Framework JAR** | `AguiAgentRegistry` / `ThreadSessionManager` / `DefaultAgentResolver` |
| ReAct reasoning loop, tool-calling protocol | **Framework JAR** | `ReActAgent` and AgentScope core |
| Identity / permission / quota / persistence gatekeeper | **This repo** | `AssistantRuntimeContextResolver` |
| How an Agent is assembled (models / tools / middleware) | **This repo** | `AssistantAgentFactory` |
| Skills, MCP, business tools, HITL, planning, compaction, billing | **This repo** | `com.smartdock.assistant.*` |
| Translating engine events into frames understood by the frontend | **This repo** | `AssistantEventEnricher` |

In this repository, `application.yml` configures only three related keys:

```yaml
agentscope:
  agui:
    server-side-memory: true      # Enable server-side session cache
    default-agent-id: smartdock-assistant
```

No path prefix is configured, so the actual endpoint is simply `/agui/run/{agentId}`.

### 5.2 End-to-End Architecture Panorama

```mermaid
flowchart TB
  U["Frontend aguiClient<br/>POST /agui/run/smartdock-assistant"] --> F1["AguiAuthStatusFilter<br/>Unauthenticated → true 401"]
  F1 --> F2["AssistantResumeUnlockFilter<br/>Dangling confirmation card → inject resume=cancelled"]
  F2 --> C1["Framework AguiRestController<br/>(inside starter jar)"]
  C1 --> C2["Framework AguiMvcController<br/>Create SseEmitter + worker thread"]
  C2 --> C3["Framework AguiRequestProcessor<br/>Parse threadId / runId / agentId"]
  C3 --> R["AssistantRuntimeContextResolver<br/>Auth / perms / payload / toggle / quota / budget / admission / persist"]
  R --> H["AssistantIdentityHolder<br/>Same-thread identity bridge"]
  R --> A["agentId resolution<br/>path > header > forwardedProps > default"]
  A --> S["ThreadSessionManager<br/>(user, thread) cache"]
  S -- Miss --> F["AssistantAgentFactory.createFromLogin"]
  F --> AG["ReActAgent"]
  AG --> D["Model Decorator Chain<br/>Billing → PII → Memory → Date → Skill → Thinking"]
  AG --> T["Tools + Permission Context<br/>21 Platform + SPI + MCP"]
  AG --> MW["Middleware Chain<br/>PlanGate / SkillGate / SkillUsage / Heartbeat / Eviction / Compaction"]
  AG --> ST["agentscope schema<br/>JdbcAgentStateStore"]
  AG --> EN["AssistantEventEnricher<br/>Standard events + CUSTOM frames + persistence"]
  EN --> HUB["AssistantRunStreamHub<br/>Replay hub"]
  HUB --> SSE["SSE frames → Frontend"]
```

**How to read the diagram**: Follow the main trunk from top-left to bottom-right first (incoming request → gatekeeper → select agent → run agent → emit frames), then look back at this repo's classes next to each node. Below we break down the pipeline stage by stage in this exact order.

### 5.3 Entry Point: Three Filters + Two Framework Layers

When a request enters `/agui/*`, it passes through three repo/framework filters before reaching the framework Controller:

| Order | Class | Path | What It Does |
|---:|---|---|---|
| 1 | `AguiAuthStatusFilter` | `engine/core/AguiAuthStatusFilter.java:29` | Intercepts only `/agui/*`; returns a **true HTTP 401** (not a 401 wrapped in a JSON envelope) when `StpUtil.checkLogin()` fails |
| 2 | `AssistantResumeUnlockFilter` | `engine/core/AssistantResumeUnlockFilter.java:62` | If the request body omits `resume`, a confirmation card is still pending on the thread, and the requester owns that card → automatically injects `resume=cancelled` to invalidate the stale card and prevent a "stale card poisoning the thread" |
| 3 | Sa-Token `SaInterceptor` | `ruoyi-common-security/.../SecurityConfig.java` | Validates login state + `clientId`; **passes async dispatches straight through** (otherwise SSE secondary dispatches would re-authenticate and amplify exceptions) |

On the framework side:

| Class | What It Does | Key Point |
|---|---|---|
| `AguiRestController#runWithAgentId` | Parses JSON body into `RunAgentInput` and delegates to `AguiMvcController` | Annotated with `@PostMapping("${agentscope.agui.path-prefix:/agui}/run/{agentId}", produces = TEXT_EVENT_STREAM_VALUE)` |
| `AguiMvcController#handleInternal` | Creates `SseEmitter` (default 600000ms) and submits processing to `Executors.newCachedThreadPool()` | **Both resolver and factory execute synchronously on this worker thread**, which is the prerequisite for the `AssistantIdentityHolder` ThreadLocal downstream to work |
| `AguiRequestProcessor#process` | Runs `resolveRuntimeContext` first, then `resolveAgentId`, then `resolveAgent`, and finally `adapter.run` | `threadId`/`runId` are extracted from the request body; agentId precedence is fixed |

**agentId Precedence** (`AguiRequestProcessor.resolveAgentId`):

```text
URL path variable  >  X-Agent-Id header  >  forwardedProps.agentId  >  agentscope.agui.default-agent-id  >  "default"
```

Therefore, `/agui/run/smartdock-assistant` always selects `smartdock-assistant`; only when `/agui/run` has no path segment does it fall back to header / props / default.

### 5.4 Gatekeeper: AssistantRuntimeContextResolver Gate by Gate

This is **the heaviest class** in this repository along the Agent pipeline. It implements the framework's `AguiRuntimeContextResolver` interface and executes once per request.

File: `backend/ruoyi-modules/ruoyi-assistant/src/main/java/com/smartdock/assistant/engine/core/AssistantRuntimeContextResolver.java`

#### 5.4.1 The Ten Gates (Order Must Not Change)

| # | Gate | Method | What It Checks | Failure Response |
|---:|---|---|---|---|
| 1 | Login | Start of `resolve` | Bearer token → `LoginHelper.getLoginUser(token)` | 401 |
| 2 | Assistant permission | Immediately after login check | `LoginHelper.isSuperAdmin` or permission set contains `*:*:*` / `smartdock:assistant:use` | 403 "Role not enabled" |
| 3 | Tenant resolution | `resolveTenantId` | Superadmin dynamic tenant (Redis key) takes precedence; otherwise login snapshot tenant | Falls back to snapshot, non-blocking |
| 4 | Input size | `inputGuard.validate` | Last user message > 16,000 characters | 400 |
| 5 | Tenant toggle | `configService.assertOpen` | Whether the tenant has the assistant enabled | 403; 503 on PG error |
| 6 | User disabled | `quotaService.assertEnabled` | Whether the user is individually suspended | 429 |
| 7 | Daily turn limit | `dailyQuota.tryTurn` | Uses tenant default (personal quota overrides are retained for record/display only; only an explicit "unlimited" flag takes effect, and tenant emergency stop still takes precedence); skipped in credit mode (unless emergency-stopped) | 429/503 |
| 8 | Daily budget | `dailyQuota.checkBudget` | Always checked for wallet-only; with a subscription, checked only when the balance fallback toggle is on (fallback draws from the wallet) | 429 |
| 9 | Admission gate | `admissionGate.admit` | Redis sliding window: dual active limits (per-tenant / site-wide) | 429/503 |
| 10 | Persistence | `persistUserSide` | Initial thread binding + run registration + user message persistence | 403 on owner mismatch; degrades and continues on PG failure (requests with an expert or a project workspace folder do not degrade and return 503) |

**Two additional checks outside the table can also reject requests**: "sub-session read-only" after Gate 4 (`SubagentReadOnlyGuard.assertNotSubagentThread`—a sub-agent's thread cannot be used as a root session, 403), and "personal credits" after Gate 7 when billing by credits (`quotaService.assertPersonalCredits`, 429). They do not occupy dedicated rows in the table, so do not miss them during troubleshooting.

**Why Gate 7 handles credit mode separately**: For credit-subscription tenants, "turn count" is no longer the cost gate—plan credits are. However, requests must still be blocked when an administrator sets the turn limit to 0 (emergency stop), so the condition is written as `!creditsMode || roundLimit <= 0` and cannot simply be skipped.

**Failure compensation**: If any gate after Gate 7 fails, in `catch`, `refundTurn` refunds the turn that was just deducted (not refunded in credit mode, since none was deducted in the first place). This detail guarantees that "rejected requests do not consume quota."

**Why Gate 8 checks the balance fallback toggle**: Credit subscriptions originally skipped the daily budget check altogether on the premise that "the wallet is untouched and the budget SUM never grows." With the two-tier ledger, enabling the fallback toggle deducts shortfalls from the wallet, invalidating that premise. The condition was therefore changed to `dailyBudgetApplies(limits) = !creditsMode || walletFallback` (a static method on `AssistantUserQuotaService` shared across five places: main chain, follow-up sidecar, auto-run, post-turn auto-memory (`AssistantMemoryAutoService`), and automatic memory consolidation (`AssistantMemoryConsolidationService`)).

#### 5.4.2 "Side Effects" After the Ten Gates

After passing the gates, the resolver performs six more tasks:

1. **Identity bridge**: `AssistantIdentityHolder.set(user, threadId, runId, workspaceScope)`. Later, the framework calls `agentFactory::createFromLogin` on the same worker thread, and the factory retrieves the identity from this ThreadLocal—because reactive threads carry no Sa-Token context.
2. **Write session-level Holders**: thinking level `AssistantThinkingTierHolder`, model selection `AssistantModelChoiceHolder`, web access `AssistantWebSearchHolder`, auto-continue on question `AssistantAskPrefHolder`, autonomy `AssistantAutonomyHolder`, and skills `AssistantSkillHolder`. These values are read **per request** from `forwardedProps` and can be completely different on the next request. The sole exception is an expert-bound session: when the expert snapshot includes a thinking level, the snapshot takes precedence (`applyExpertThinkTier`) and cannot be overridden by the level sent in the request (see 5.17).
3. **Bind expert** (Expert Mode Phase 1; actually occurs inside Gate 10 `persistUserSide` before the identity bridge, grouped here by topic): When the first message carries `forwardedProps.expertId`, it is strictly resolved (`ExpertIdParser`; if present but unresolvable, it returns 400 immediately rather than running as a regular session), then enters `RunLedgerService.persistUserRound(…, expertId)` along with the user message and is written to `expert_id` on the session row within the same transaction; every subsequent turn assembles the expert from the session row (see 5.17).
4. **Process plan card decision**: `planDecision=confirm/cancel/adjust` → `planSignal.decide`. If confirm fails to claim the card (stale card / second click), it conditionally finalizes the run, refunds the turn, and throws 409 "This plan card has already been processed; please refresh and try again."
5. **Manual skill usage tracking**: Selecting a skill from a pill also counts as "usage" via `skillUsageService.record`; it is not double-counted when a HITL resume carries `resume`.
6. **Cache invalidation check**: Any change in model selection, custom scope, autonomy, or tenant assembly fingerprint (explicit web-access disablement via the legacy API also counts) → `ThreadSessionManager.removeSession("t:<tenant>:<user>", threadId)`, rebuilding the agent on the next request; changes to the permission surface additionally mark `markRuleInstallPending` so the factory loads the new rules back into the existing session state.

#### 5.4.3 An Easily Overlooked Tenant Scope Distinction

The `RuntimeContext.userId` returned by the resolver is `"t:" + tenantId + ":" + userId`, where `tenantId` is the **dynamic tenant**; meanwhile, the factory uses `LoginUser.getTenantId()` (the login snapshot tenant) when building models and tools. The two may differ when a superadmin switches tenants. Code comments explicitly document this trade-off, and Chapter 9 lists it as a risk point "requiring runtime verification."

### 5.5 Agent Selection: Registry + Thread Session Cache

```mermaid
flowchart LR
  P["AguiRequestProcessor"] --> D["DefaultAgentResolver"]
  D -->|server-side-memory=true| T["ThreadSessionManager"]
  T -->|Hit| A["Reuse existing ReActAgent"]
  T -->|Miss| R["AguiAgentRegistry.getAgent('smartdock-assistant')"]
  R --> F["AssistantAgentFactory.createFromLogin()"]
  F --> A
```

| Class | Path | Core Methods | What It Specifically Does |
|---|---|---|---|
| `AssistantAgentConfiguration` | `engine/config/AssistantAgentConfiguration.java:31` | `assistantAgentRegistryCustomizer()` | Registers a lazy factory with the framework: `registerFactory("smartdock-assistant", agentFactory::createFromLogin)` |
| `AguiAgentRegistry` (framework) | starter jar | `registerFactory` / `getAgent` | Creates a new instance via `get()` each time if a factory exists; otherwise falls back to singleton |
| `DefaultAgentResolver` (framework) | starter jar | `resolveAgent(agentId, threadId, userId)` | Uses the thread session cache when `server-side-memory=true`; otherwise queries the registry directly |
| `ThreadSessionManager` (framework) | starter jar | `getOrCreateAgent` / `removeSession` | Keyed by `(normalizeUser(userId), threadId)`; creates only on first access or when agentId changes, otherwise reuses |
| `AssistantIdentityHolder` | `engine/core/AssistantIdentityHolder.java:30` | `set` / `consumeEntry` | Single-use ThreadLocal handoff; validates same thread + 30-second TTL; fails closed with 401 if missing |

**Important correction**: Older documentation stated that "a new instance is created for every new session." More accurately, "**a new instance is created the first time each new `(runtimeUserId, threadId)` appears, and reused thereafter**." Sending consecutive messages in the same session does not rebuild the agent; it is rebuilt only when the cache is invalidated via `removeSession` (on model, web access, or permission surface changes) or upon process restart.

### 5.6 Assembly: The 14 Steps of AssistantAgentFactory

File: `backend/ruoyi-modules/ruoyi-assistant/src/main/java/com/smartdock/assistant/engine/core/AssistantAgentFactory.java`

There are two entry points:

- `createFromLogin()` (L410): Invoked by the framework supplier; retrieves identity from `AssistantIdentityHolder`, returning 401 if unavailable.
- `create(LoginUser, threadId)` (L154): Accepts an explicit identity, used for automation and similar scenarios.

Main flow of private `create(...)` (L158):

| Step | What It Does | Lines |
|---:|---|---|
| 1 | `modelFactory.resolveConfigWithUserChoice(tenantId, threadId)`: user session selection → assistant default slot → last used → API default | L161 |
| 2 | Writes back the "build-time baseline" for model selection, scope, web access, and autonomy so the resolver can evaluate invalidation next time | L163-178 |
| 3 | `assistantConfigService.effective(tenantId)` reads memory/toolGate/compaction all at once to avoid half-stale data across three separate queries | L182-186 |
| 4 | `ToolIdentity.from(user)` identity snapshot (role tier, tenant, user) | L197 |
| 5 | Constructs the model decorator chain from inside out (see 5.7) | L198-227 |
| 6 | `new Toolkit()`, `PermissionContextState.Builder`, session workspace `s/<tenant>/<user>/<thread>` | L228-234 |
| 7 | `autoAllow` predicate + `AuditScope` + `AssistantActionLedgerHook` (write-operation audit) | L239-244 |
| 8 | `ToolRegistry.registerAll(...)`: registers 21 platform tools and generates ALLOW/ASK rules **in the same loop** | L245-260 |
| 9 | `ProviderToolRegistry.registerProviders(...)`: registers the three SPI providers (mission/profile/analytics) | L265-266 |
| 10 | `McpPilotService.attachEnabled(...)`: mounts enabled MCP tools; single failure only logs a warn without affecting others | L271-277 |
| 11 | Read-only mode pruning: retains only `view_skill` / `load_skill_through_path` / `read_file` + read-only SPI + selected read-only MCP | L283-302 |
| 12 | `AssistantSkillGateMiddleware`: authoritative skill visibility filtering | L308-315 |
| 13 | `ReActAgent.builder()`: sysPrompt, model, stateStore, toolkit, skillWorkDir, permissionContext, 6 middlewares, pending recovery | L316-380 |
| 14 | If the permission surface changed, `replacePermissionContext` loads the new rules back into the existing session's persisted state | L389-400 |

**sysPrompt pruning in Step 13**: `PromptAssets.filterCheatsheet` + `filterDiscipline` prune tools missing from the "actually registered tool names" out of the quick-reference card. The reason is practical: AgentScope defaults to ASK for unregistered tools, so if the model hallucinates a call to a nonexistent tool listed in the prompt, it will pop up a dead card. Therefore, the prompt and the registration surface must share the same source.

**How expert-bound sessions are assembled (Expert Mode Phase 1, 2026-12-21)**: Upon entry, `create(...)` first runs `resolveExpertSnapshot`—fetching the expert by `assistant_conversation.expert_id` on the session row, while `AssistantExpertService.verifySnapshot` verifies the published snapshot's sha256 (throwing a business exception on verification failure without falling back to the live row). When a session has no bound expert, model and tool setup follows the 14 steps above without changing a single line (only appending a session-folder `AGENTS.md` section at the end of the prompt; see "Prompt" below). When a snapshot is present, three paths diverge:

- **Model**: Uses `modelConfigId` if specified in the snapshot (`modelFactory.resolveConfigById`); falls back to the Step 1 selection chain only when omitted.
- **Tools**: The final set registered in Steps 8–11 passes through an additional `ExpertAssemblyPolicy.allowedToolNames` filter that takes only the intersection—strictly subtractive, never additive. `readonly` ("Read-only only" in the form) = platform read-only retention list `PLATFORM_READ_ONLY_TOOLS` (`view_skill` / `load_skill_through_path` / `read_file` / `grep_files` / `glob_files`) plus business-side read-only tools; `custom` = the allowlist checked in the form; other values apply no pruning. Tenant read-only mode in Step 11 also reads from the exact same constant—there is only one definition of "read-only" across the entire site.
- **Prompt**: `rootSystemPrompt` = base prompt + expert persona + `AGENTS.md` in the session folder root (read-only, max 4KB, does not follow symlinks, `SubagentPrompts.readConventions`). This final segment takes effect for **all** root sessions (read automatically); when the folder does not contain this file, the prompt is verbatim identical to the previous version.

### 5.7 Model Decorator Chain: Six Nested Layers

```mermaid
flowchart LR
  B["BillingModelDecorator<br/>Outermost: billing / balance gate"] --> P["AssistantPiiModelDecorator<br/>PII redaction"]
  P --> M["MemoryInjectModelDecorator<br/>Long-term memory (tenant toggle)"]
  M --> D["DateInjectModelDecorator<br/>Today's date"]
  D --> S["SkillInjectModelDecorator<br/>Current-turn skill body"]
  S --> T["ThinkingTierModelDecorator<br/>Thinking tier"]
  T --> O["OpenAIChatModel<br/>Actual HTTP request"]
```

**How to read this diagram**: The left side is the outermost layer (closest to the request boundary), and the right side is the innermost layer (closest to the model). A model call enters at `Billing.stream()`, delegates layer by layer via `delegate.stream()`, and actually goes out over the network at `OpenAIChatModel`; on return, it unwinds back out layer by layer.

| Order (Inside Out) | Decorator | One-Line Purpose | Toggle / Notes |
|---:|---|---|---|
| 1 | `ThinkingTierModelDecorator` | Translates `fast/balanced/deep` into provider-native parameters `reasoning_effort` or `thinking.type` | Not injected for `balanced`; uses server default |
| 2 | `SkillInjectModelDecorator` | Appends user-selected skill body as a system message, effective for the current turn only | Reads Holder live on each model call; omitted once deselected; passes through the `visibleTo` gate |
| 3 | `DateInjectModelDecorator` | Appends "Today is YYYY-MM-DD <Weekday>" to the end of messages | Per-turn dynamic zone; does not touch the cache prefix |
| 4 | `MemoryInjectModelDecorator` | Retrieves long-term memory based on the last user query of the current turn and appends a system message | Assembled only on tenant `memoryEnabled=1` |
| 5 | `AssistantPiiModelDecorator` | Masks names, phone numbers, IDs, and emails before outbound network calls | Inside the billing layer; billing estimates use masked text |
| 6 | `BillingModelDecorator` | Pre-flight balance/credit gate; usage aggregation; `doFinally` ledger posting; cost accumulation; Key pool reporting | Outermost layer; title and follow-up sidecars share the same chain |

**Three points that are easy to get backward**:

1. **PII is inside the billing layer**: Content actually sent to the model is already masked; billing sits on the outer layer, preferring the usage returned by the model and estimating from outbound character count only when usage is missing.
2. **Skill is inside the memory layer**: The append order at the tail of messages is `[original messages..., memory block, date block, skill block]`—memory is appended first (further inward), date second, and skill last (further outward). Thus, "the skill section comes last."
3. **Sidecars are also billed**: Title generation and follow-up generation reuse the same `BillingModelDecorator`, so small consumptions also go through wallet/credits.

### 5.8 Tool System: Three Source Layers, One Permission Model

#### 5.8.1 Three Tool Layers

```mermaid
flowchart TB
  T["Toolkit<br/>Session tool bag"] --> P["21 Platform Tools<br/>ToolRegistry.SPECS"]
  T --> S["Business SPI Tools<br/>ProviderToolRegistry"]
  T --> M["External MCP Tools<br/>McpPilotService"]
  P --> R["PermissionContext<br/>ALLOW / ASK rules"]
  S --> R
  M --> R
  R --> E["ReActAgent execution"]
```

| Layer | Provided By | Count | Examples |
|---|---|---:|---|
| Platform built-in | `ToolRegistry.SPECS` | 21 registered items (list pinned by `ToolRegistryGuardTest`) | File-reading trio `read_file` / `grep_files` / `glob_files`; session-file trio `write_file` / `edit_file` / `list_files`; document `doc_toolbox` / `convert_document`; script execution `execute` / `job_output`; plus `web_search`, `read_attachment`, `submit_plan`, `ask_user`, `todo_write`, `save_memory`, `view_skill`, `report_blocked_capability`, `search_skill_library`, `dispatch_subagent`, `wait_subagents`. Among these, `save_memory` requires tenant memory enabled, `convert_document` requires document conversion enabled, `execute` / `job_output` require all three runtime environment health-check steps green, `web_search` requires an available search key configured for the tenant and not disabled in the session, and `ask_user` is registered only for interactive sessions; otherwise they are not registered |
| Business SPI | `BizToolProvider` implementations | 3 providers | mission: query tasks / query my to-dos / query submissions / create task; profile: query profile / audience targeting / segment overview / low-score review; analytics: overview / trends / funnel / retention / path / custom |
| External MCP | Mounted by `McpPilotService` | Dynamic | Admin-configured MCP server tools; governed by the `mcp:<server>` gate and role tier |

Additionally, `load_skill_through_path` is registered by the **framework skill middleware** and is not in `ToolRegistry.SPECS`; this repository only adds an ALLOW rule for it (`AssistantAgentFactory.java:313-315`).

#### 5.8.2 Three Permission Tiers

| Tier | Meaning | Evaluated By |
|---|---|---|
| Role tier | `member` / `admin`; tool declares `minRole`, gate can only raise, never lower | `ToolIdentity.roleLevel` + `ToolRegistry.effectiveMinRole` |
| Tenant gate | `tool_gate` JSON: `off` / `member` / `admin`; `off` skips registration altogether | `AssistantConfigService.effective().toolGate()` |
| Per-tool behavior | `ALLOW` executes directly / `ASK` prompts HITL confirmation | `PermissionRule` + `PermissionContextState` |

**Single source of truth**: `ToolRegistry.registerAll` places "registering tools" and "writing permission rules" inside the same loop (L155-180), preventing mismatches where "a tool is registered without a rule" or "a rule is written without the tool registered." `effectiveMinRoleSingle` (L222) is the tier formula shared by tools and skills: `off=-1`; `member/admin` and the built-in threshold take `max`; invalid values are ignored.

#### 5.8.3 SPI Contract (How Business Modules Plug In Tools)

`ruoyi-assistant-spi` consists of only 5 files:

```java
public interface BizToolProvider {
    String namespace();                       // Namespace, e.g. "mission"
    List<BizToolSpec> tools();                // Tool specifications
    BizToolResult execute(BizToolCall call);  // Execution
    default void revoke(...) { }              // Optional: revocation
}
```

`BizToolSpec` describes the tool name, display name, description, parameters, read-only flag, minimum role, required permission string, and confirmation card title. Write tools default to `ASK` (popping up a confirmation card), while read-only tools default to `ALLOW`.

Filtering chain of `ProviderToolRegistry.eligibleSpecs` (from L165):

1. Skip blank names;
2. Name collision with platform built-in → **built-in takes precedence**, SPI yields;
3. Duplicate across providers → first-come, first-served;
4. Insufficient `minRole` → skip;
5. Permission string mismatch → skip.

`BizToolAgentAdapter` bridges SPI tools into AgentScope's `ToolBase`: read-only tools are explicitly allowed; write tools pass an empty context → routed to ASK; `AssistantActionLedgerHook` is invoked before and after execution for audit logging; slow tools emit a `tool_progress` every 2 seconds.

### 5.9 Skill System: Three-Tier Repository + One Gate

#### 5.9.1 Three-Tier Repository

```mermaid
flowchart LR
  A["classpath /skills<br/>(built-in)"] --> M["Merged View<br/>Later layer overrides same name"]
  B["config/skills/{name}/SKILL.md<br/>(deployment override)"] --> M
  C["Database assistant_skill<br/>(tenant online layer, highest priority)"] --> M
  M --> G{"Visibility Gate<br/>Disable mask → minRole → skill:{name} matrix"}
  G -- Visible --> V["Model skill catalog / per-turn injection / view_skill"]
  G -- Hidden --> X["Filtered out"]
```

| Layer | Source | Priority | How Changes Take Effect |
|---|---|---:|---|
| classpath | `resources/skills/<name>/SKILL.md` | Lowest | Bundled with release package |
| Deployment directory | `config/skills/<name>/SKILL.md` | Medium | Restart after modifying files |
| Database | `assistant_skill` | Highest | Immediate invalidation via Redis broadcast after saving in Capability Center + 30-second fallback |

A single skill body is capped at **20,000 characters**; saving beyond that limit is rejected outright. There are 30 built-in skills: 10 embedded business skills (`create-mission`, `create-template`, `data-analysis`, `data-reading`, `draft-notice`, `feedback-summary`, `meeting-minutes`, `ppt-outline`, `urge-wording`, `weekly-report`) + 4 document skills (`docx`, `pdf`, `pptx`, `xlsx`) + 16 general-purpose skills (`brainstorming`, `writing-plans`, `executing-plans`, `systematic-debugging`, `verification-before-completion`, `requesting-code-review`, `receiving-code-review`, `writing-skills`, `grill-me`, `grilling`, `grill-with-docs`, `codebase-design`, `first-principles`, `thinking-pre-mortem`, `thinking-second-order`, `thinking-socratic`). Expert packages are imported declaratively; scripts and hooks inside packages are never executed.

#### 5.9.2 Visibility Formula

`AssistantSkillGateMiddleware.filterVisible` (L55) → `filterVisibleImpl` (L74):

```text
visible = not masked as disabled
      and roleLevel >= max(skill frontmatter minRole, tool gate skill:<name> tier)
```

- Skills matched by `disabledIds` are masked in their entirety for **all roles**—even superadmins cannot see them.
- The semantics of `skill:<name>` rows mirror those of tool rows: `off` excludes the skill; `member`/`admin` can only raise the tier, never lower it.
- The evaluation path is **purely in-memory with no database queries**: a snapshot is taken at construction time; because the official base class treats exceptions from `filterVisible` as "allow all," exceptions here must be caught locally rather than thrown to the base class.

#### 5.9.3 Three Paths for Skill Bodies to Enter Context

| Path | Triggered By | Class |
|---|---|---|
| Model self-fetch | Model calls `load_skill_through_path` | Framework `DynamicSkillMiddleware` |
| User selection for current turn | Selecting skill in Composer → `forwardedProps.skillId` | `SkillInjectModelDecorator` |
| Tool fallback | Model calls `view_skill` | `SkillTools` |

All three paths pass through the same gate `visibleTo` (L116). Skill usage metrics are recorded by `AssistantSkillUsageMiddleware.onActing`: incremented by 1 only when `TOOL_CALL_RESULT` succeeds; manual pill selections are recorded once by the resolver, with deduplication across both sides.

### 5.10 Sessions, State, and Run Lifecycle

#### 5.10.1 Two Sets of "State"

| State | Where It Lives | Used By | Notes |
|---|---|---|---|
| Agent runtime state (message history, tool state, permission context) | PostgreSQL `agentscope` schema | AgentScope framework | `agentscope_sessions` / `agentscope_snapshots` / `agentscope_store` |
| Business session (session list, messages, runs, feedback, favorites, memory) | `assistant_*` tables | This repository | Frontend queries, admin console, auditing, billing |

**How the `agentscope` schema is isolated**: `AssistantStateStoreConfig` wraps the DataSource with `SearchPathDataSource`: each time a connection is borrowed, it first executes `SET search_path TO agentscope, public`, and resets it to the default before returning it. The business connection pool is completely unaware of this. Tables are pre-created via migrations; application code does not create tables.

#### 5.10.2 Run Lifecycle

```mermaid
stateDiagram-v2
  [*] --> RUNNING: resolver registers run + persists user message
  RUNNING --> COMPLETED: normal finish (conditional UPDATE)
  RUNNING --> FAILED: model/tool error (reason code persisted to run_issue)
  RUNNING --> INTERRUPTED: user stop / disconnect / reaped as stuck
  note right of RUNNING: Waiting for human confirmation (HITL) stays RUNNING, exempt from reaping
  note right of INTERRUPTED: Stuck = reaped (60s zero events / 10min stall)
```

> There are only four actual states: `RUNNING / COMPLETED / FAILED / INTERRUPTED` (`assistant_run.status`, String rather than an enum). Waiting for human confirmation is not a WAITING state—the run remains RUNNING and is only exempted from reaping; "stuck" is not a separate state either—the reaper transitions stalled runs directly to INTERRUPTED.

Key classes:

| Class | Core Method | What It Does |
|---|---|---|
| `service/RunLedgerService` | `ensureConversation` | Initial thread binding; 403 on owner mismatch; 403 if archived |
| Same as above | `registerRun` | 403 on owner/tenant mismatch for same runId; returns whether newly created; 409 on replay |
| Same as above | `persistUserRound` | Completes thread send lock + ensure + register + dual-RUNNING check + user message persistence in **a single transaction**, preventing empty-shell sessions on transient PG disconnects and concurrent dual streams |
| Same as above | `finishRun` | Conditionally updates terminal state by runId |
| `query/ConversationQueryService` | `conversationByThread` | Queries session by thread |
| `service/MessageWriteService` | `appendUserMessage` / `appendAssistantMessage` | Message persistence; assistant side passes through PII masking |
| `service/PurgeService` | `purgeUser` | Seven-table user data purge transaction; framework tables and compensation queue run outside the transaction |

> Batch 7C (2026-11-20) deleted the original 698-line `legacy/service/AssistantConversationService` in its entirety and split the responsibilities above across four new root services; `AssistantRunRecorder` remained in legacy at the time and was moved to `engine/persist/AssistantRunRecorder.java` starting in Batch 9 when the entire legacy tree was cleared out.
| `AssistantRunRecorder` | `onEvents` (L385) | Buffers text/tool/thinking segments and persists them to `assistant_message`; synchronously writes terminal state before RUN_FINISHED |
| Same as above | `finalizeBuildFailure` (L794) | Synchronously marks FAILED + refunds the turn on session creation failure, avoiding a 60-second zombie RUNNING state |

#### 5.10.3 Multi-Instance Semantics

| Mechanism | Class | Role |
|---|---|---|
| Sticky routing | `AssistantStickyHeaderFilter` | Pins the same session to the same instance by `X-Thread-Id` |
| Run ownership | `assistant_run.owner_instance` | If stop/HITL finds the run on another live instance → 409, prompting a refresh to route back |
| In-process cache | `ThreadSessionManager` / `AssistantPendingInterruptCache` / `AssistantRunStreamHub` | Single-instance memory; lost on process restart, backed by DB + recovery job as fallback |
| Recovery job | `AssistantRetentionJob` | Finalizes hanging runs, recovers stale ASKING states, and cleans up expired dangling cards |

### 5.11 Cards and Signals: HITL / Plan / Clarification / TODO / Attachment / Compaction / Heartbeat

This section answers the question: "Why does the frontend see those cards?"

| Capability | Trigger | Core Class | Frame/Event Received by Frontend |
|---|---|---|---|
| HITL confirmation | Tool permission is `ASK` | Framework interrupt + `AssistantPendingInterruptCache` | `RUN_FINISHED` with `interrupt`, not CUSTOM |
| Plan card | Model calls `submit_plan` | `PlanTools` → `AssistantPlanSignal` | `plan` CUSTOM frame |
| Plan interception | Plan pending confirmation | `AssistantPlanGateMiddleware` | `tool_denied` CUSTOM frame |
| Structured clarification | Model calls `ask_user` | `AskUserTools` → `AssistantAskUserBridge` | `ask_user` CUSTOM frame |
| TODO | Model calls `todo_write` | `TodoTools` → `AssistantTodoSignal` | `todo` CUSTOM frame |
| Attachment | Registered after frontend upload | `AssistantAttachmentService` | Tool result, no separate frame |
| Compaction | Context exceeds trigger threshold | `AssistantCompactionMiddleware` | No separate frame; writes system divider + `assistant_compaction` |
| Heartbeat | Every 20 seconds | `HeartbeatMiddleware` | `dcs-heartbeat` CUSTOM frame |
| Cost | End of turn | `AssistantCostLedger` | `cost_meta` CUSTOM frame |
| Memory | End of turn | `AssistantMemoryTurnLedger` | `memory_turn` CUSTOM frame |
| Auto-completion | End of turn | `AssistantEventEnricher` | `auto_done` CUSTOM frame |
| Stream resume truncation | attach overflow | `AssistantRunStreamHub` | `dcs-resume-truncated` CUSTOM frame |

#### 5.11.1 Actual HITL Flow

```mermaid
sequenceDiagram
  autonumber
  participant M as Model
  participant E as AgentScope Engine
  participant R as AssistantRunRecorder
  participant C as PendingInterruptCache
  participant F as Frontend
  participant U as User
  participant A as /agui/run (next)
  M->>E: Invoke write tool (permission ASK)
  E-->>R: RUN_FINISHED + interrupt payload
  R->>C: Store dangling card by thread
  E-->>F: SSE terminal event (interrupt)
  F->>F: HitlDock renders confirmation card
  U->>F: Click Confirm / Cancel
  F->>A: New run, resume array covers all interruptIds
  A->>E: Resume original thread and continue
```

Key points:

- `AssistantHitlController` **only has `GET /pending`** and is responsible for rebuilding cards from cache after a device switch or page refresh; it is **not responsible** for approving or aborting. Approving and aborting go through the `resume` field of the next `/agui/run` (the framework HITL channel).
- resume must **cover all** `interruptId`, otherwise the framework's `must-cover` rejects it; the frontend also marks undisplayed cards as `cancelled`.
- If the frontend does not include resume while pending cards exist on the thread, `AssistantResumeUnlockFilter` injects `resume=cancelled` to invalidate the old cards.

#### 5.11.2 Plan Card: Why "No Writing Without Confirmation"

`AssistantPlanGateMiddleware` does two things:

1. `onReasoning`: While a plan is pending confirmation, it **strips all write tools** from the tool list (the model cannot see their schemas at all);
2. `onActing`: If `submit_plan` + other write calls appear in the same batch, it rejects the write calls and emits `tool_denied`.

When the user clicks "Execute Directly / Modify Plan / Cancel", the frontend packs `planDecision` + `planId` into `forwardedProps` of the next request, and the resolver calls `planSignal.decide` to clear the gate. A 30-minute TTL serves as a fallback.

#### 5.11.3 Compaction: How the Trigger Threshold Is Calculated

`AssistantCompactionPolicy.deriveTriggerTokens` (L61):

```text
triggerTokens = max(4000, contextWindow − min(maxOutput, 21000) − 13000)
```

Example: 128K window / max output ≥ 21K → `128000 − 21000 − 13000 = 94000`; 200K → 166000.

It runs **micro-compaction** first: taking the smaller of 90% of the trigger threshold and "trigger threshold − 2000", it clears old tool results into placeholders (retaining the most recent 5 groups; `read_attachment`/`save_memory`/`view_skill`/`read_file` are exempt). Full summarization runs only if that is still not enough, with the tail window retaining the original text of the last 1 turn (`keepMessages=2`).

**Circuit breaker**: After 3 consecutive failures, or 3 consecutive rapid refills within 3 steps → this agent instance disables auto-compaction. The cost is that subsequent long conversations in the session may hit the provider's context window limit and fail; this is a trade-off to "prevent repeatedly burning money". What older documentation stated—"default 60000 tokens, retain 1/10 (floor 2000)"—reflects an earlier rule and is now obsolete.

### 5.12 AGUI Event Protocol: 28 Standard Types + 11 Custom Frames

#### 5.12.1 Standard Events (AgentScope 2.1.0-beta2, 28 Types Total)

| Group | Events |
|---|---|
| Run (3) | `RUN_STARTED`, `RUN_FINISHED`, `RUN_ERROR` |
| Text (4) | `TEXT_MESSAGE_START`, `TEXT_MESSAGE_CONTENT`, `TEXT_MESSAGE_END`, `TEXT_MESSAGE_CHUNK` |
| Tool (5) | `TOOL_CALL_START`, `TOOL_CALL_ARGS`, `TOOL_CALL_END`, `TOOL_CALL_RESULT`, `TOOL_CALL_CHUNK` |
| State / Activity (5) | `STATE_SNAPSHOT`, `STATE_DELTA`, `MESSAGES_SNAPSHOT`, `ACTIVITY_SNAPSHOT`, `ACTIVITY_DELTA` |
| Reasoning (7) | `REASONING_START`, `REASONING_MESSAGE_START`, `REASONING_MESSAGE_CONTENT`, `REASONING_MESSAGE_END`, `REASONING_MESSAGE_CHUNK`, `REASONING_END`, `REASONING_ENCRYPTED_VALUE` |
| Step (2) | `STEP_STARTED`, `STEP_FINISHED` |
| Raw / Custom (2) | `RAW`, `CUSTOM` |

#### 5.12.2 CUSTOM Frames Added by This Repository

| Frame Name | Emission Point | Purpose |
|---|---|---|
| `plan` | `AssistantEventEnricher.enrich` L120-135 | Plan card |
| `tool_denied` | Same as above, L139-147 | Tools rejected by the plan gate |
| `ask_user` | Same as above, L151-159; `AssistantAskUserBridge.publishNow` | Structured clarification card |
| `model_degrade` | Same as above, L163-169 | Notice of model fallback to default chain |
| `todo` | Same as above, L173-186 | Session TODO list |
| `elicitation` | Same as above, L191-200 | MCP elicitation form |
| `cost_meta` | Same as above, L210-220 | Cost/tokens for this turn |
| `memory_turn` | Same as above, L226-247 | Memory injection/update statistics |
| `auto_done` | Same as above, the "batch contains RUN_FINISHED" block at the end of `enrich` (line numbers omitted: this section changes frequently and drifted out of sync once) | Actions automatically executed in Tier 4 ("Auto-edit files"), used by the wrap-up card to list revertible items |
| `dcs-heartbeat` | `HeartbeatMiddleware` L49 | 20-second heartbeat feeding the frontend's 600-second watchdog |
| `dcs-resume-truncated` | `AssistantRunStreamHub` L52 | Stream resume retention window overflow notice |

### 5.13 Agent-Side Billing Chain

```mermaid
sequenceDiagram
  autonumber
  participant F as AssistantAgentFactory
  participant B as BillingModelDecorator
  participant S as AiBillingService
  participant L as AssistantCostLedger
  participant E as AssistantEventEnricher
  participant FE as Frontend
  F->>B: Assemble outermost decorator (with creditService / keyPool / issueRecorder)
  B->>B: Per model call — estimate cost → wallet/credit pre-check gate
  B->>B: Pass through stream; aggregate usage; estimate by chars if missing (marked est)
  B->>S: recordTransactional / recordTransactionalCredits
  S-->>B: Persist usage + deduct wallet/credits
  B->>L: accumulate(runId, tokens, yuan)
  E->>L: take(runId) before RUN_FINISHED
  E-->>FE: cost_meta CUSTOM frame
```

See 4.5 for details. The Agent side only adds two things:

1. **Pre-check gate**: Wallet-only mode requires balance ≥ `max(0.01, threshold, turnEstimate)`; the prepaid layer requires sufficient credits, with any shortfall evaluated against the available wallet balance when the balance-fallback switch is enabled (after two-tier ledger settlement, the wallet may actually be debited).
2. **Cost badge**: `AssistantCostLedger` accumulates by runId, and `cost_meta` is for display only; the frontend does not calculate pricing on its own.

### 5.14 Automation: The Bypass Path Outside AGUI

`AssistantAutomationController` manages "scheduled/triggered automated tasks", with execution entering at `AutomationRunner`:

```text
AutomationRunner.run
  → agentFactory.createReadOnly(user, threadId, selected read-only MCPs)
  → agent.call(prompt, ctx).block(RUN_TIMEOUT)
```

It **does not go through** `/agui/run`, has no SSE, and has no frontend interaction. Read-only assembly prunes interactive and write tools such as `ask_user` / `submit_plan` / `todo_write` / `save_memory`, leaving only `view_skill` / `load_skill_through_path` / `read_file` + read-only SPI + explicitly checked read-only MCPs. Because execution is unattended, confirmation cards cannot be displayed.

### 5.15 Troubleshooting Guide: Why "My Agent Lacks a Certain Capability"

Check in this order to pinpoint almost any issue:

1. **Role**: Does the user have `smartdock:assistant:use`? If not → they cannot even access the chat entry point.
2. **Tenant activation**: Is the tenant enabled in `assistant_config`? If not → 403 "Not activated".
3. **User status**: Is `assistant_user_quota` set to `disabled=1`? Has the daily turn limit or budget been exceeded?
4. **Model configuration**: Does `ai_config` have an available CHAT row, tenant ownership, CNY pricing, and enabled status? Is the user's manual selection within the allowed range?
5. **Provider Key**: Is `ai_provider_access` / the environment variable available? Is the Key pool in cooldown?
6. **Tool gate**: Is the tool set to `off` / `admin` in the `tool_gate` JSON?
7. **Skills**: The strictest of frontmatter `minRole`, the `skill:<name>` matrix, and the `disabled` mask applies.
8. **Web access**: `web_search` requires the session toggle + tenant search Key + daily quota; all three are mandatory.
9. **MCP**: Whether the server is enabled, whether the `mcp:<server>` gate allows it, and whether mounting failed (failures only log a warn and do not block the session).
10. **Cache**: Changes to models, tool gates, or skills take effect on the next request; skill bodies and thinking levels are read per request without waiting for cache expiration.

The admin page provides a dedicated diagnostic endpoint: `GET /assistant/capability/panorama` (`AssistantCapabilityPanoramaController`), which outputs the available models, tools, and toggle surface for the current tenant.

### 5.16 Master Reference of Core Classes / Core Methods (Top Three Lookup Tables)

> This is the most "reference-manual" section of the entire document, organized into three groups: "Entry & Assembly → Models & Tools → Sessions & Cards". Line numbers are based on `0a5a11a`.

#### Table A: Entry, Assembly, and Outbound Events

| Class | File:Line | One-Line Responsibility | Core Methods | What It Specifically Does | Impact If Removed |
|---|---|---|---|---|---|
| `AguiRestController` (Framework) | starter jar | AGUI HTTP entry point | `runWithAgentId` | Parses body and delegates to MVC controller; `POST /agui/run/{agentId}` | No chat endpoint |
| `AguiMvcController` (Framework) | starter jar | SSE transport | `handleInternal` | Creates `SseEmitter`, runs processor on worker thread, writes SSE frame by frame | No streaming output |
| `AguiRequestProcessor` (Framework) | starter jar | Protocol orchestration | `process` / `resolveAgentId` | Parses context → selects agentId → selects agent → builds adapter → run | Protocol cannot start |
| `AssistantRuntimeContextResolver` | `engine/core/AssistantRuntimeContextResolver.java:68` | Identity/admission/persistence gatekeeper | `resolve` | 10 gates + identity bridge + Holder + cache invalidation | No auth, no quotas, no persistence; unguarded execution burning money |
| `AssistantIdentityHolder` | `engine/core/AssistantIdentityHolder.java:30` | Same-thread identity bridge | `set` / `consumeEntry` | Single-use ThreadLocal handoff; same thread + 30s TTL; 401 if missing | Factory cannot obtain identity, session creation fails |
| `AssistantAgentConfiguration` | `engine/config/AssistantAgentConfiguration.java:31` | Registers agent factory | `assistantAgentRegistryCustomizer` | `registerFactory("smartdock-assistant", ...)` | `/agui/run/smartdock-assistant` cannot find agent |
| `AguiAgentRegistry` (Framework) | starter jar | Agent registry | `registerFactory` / `getAgent` | Prefers factory, new instance each time; otherwise singleton | No agent available to select |
| `ThreadSessionManager` (Framework) | starter jar | Session-level agent cache | `getOrCreateAgent` / `removeSession` | Creates `(user, thread)` on first use, reuses thereafter | Rebuilt every turn; both state and cost spiral out of control |
| `AssistantAgentFactory` | `engine/core/AssistantAgentFactory.java:158` | Master Agent assembly | `create` / `createFromLogin` | Model config → decorators → tools → middlewares → ReActAgent | No agent |
| `AssistantEventEnricher` | `engine/core/AssistantEventEnricher.java:68` | Event translation/enrichment | `enrich` | Persistence, CUSTOM frames, reasoning filtering, feeding replay sink | Frontend sees no plans/costs/cards; history is not persisted |
| `AssistantRunRecorder` | `engine/persist/AssistantRunRecorder.java:385` | Run/message persistence | `onEvents` / `finishRun` / `finalizeBuildFailure` | Persists text/tool/reasoning segments; writes terminal state synchronously; handles failure finalization | No message history, no terminal state, cannot refund turns |
| `AssistantRunStreamHub` | `engine/core/AssistantRunStreamHub.java:94` | Run replay sink | `accept` / `bridge` / `attach` | 4096-frame ring window; attach replays first then continues live; disconnect only drops viewer | Cannot resume stream after refresh or device switch |

#### Table B: Models, Tools, Skills, and Middlewares

| Class | File:Line | One-Line Responsibility | Core Methods | What It Specifically Does | Impact If Removed |
|---|---|---|---|---|---|
| `AssistantModelFactory` | `infrastructure/AssistantModelFactory.java:118` | Model selection + instantiation | `resolveConfig` / `resolveConfigWithUserChoice` / `buildModel` | User choice → assistant default → last used → endpoint default; builds `OpenAIChatModel` | No model available to call |
| `ThinkingTierModelDecorator` | `engine/core/ThinkingTierModelDecorator.java:26` | Thinking level translation | `stream` | `fast/balanced/deep` → `reasoning_effort` / `thinking.type` | Thinking level has no effect |
| `SkillInjectModelDecorator` | `engine/core/SkillInjectModelDecorator.java:24` | Current-turn skill injection | `stream` | Appends selected skill bodies at the end; passes visibility gate | Manually selected skills have no effect |
| `DateInjectModelDecorator` | `engine/core/DateInjectModelDecorator.java:32` | Date anchor | `stream` | Appends "Today is..." | Model does not know today's date |
| `MemoryInjectModelDecorator` | `engine/core/MemoryInjectModelDecorator.java:38` | Long-term memory injection | `stream` | Retrieves memories based on the latest query, appends system message | Memory does not take effect |
| `AssistantPiiModelDecorator` | `engine/security/AssistantPiiModelDecorator.java:23` | Outbound PII masking | `stream` | Masks names/phone numbers/IDs/emails block by block | Raw PII leaves the network |
| `BillingModelDecorator` | `infrastructure/BillingModelDecorator.java:216` | Billing | `doStream` / `record` | Pre-check balance gate; aggregates usage; posts ledger entries; accumulates cost | No charges deducted, no usage recorded |
| `ToolRegistry` | `engine/core/ToolRegistry.java:155` | Single registry for platform tools | `registerAll` / `effectiveMinRoleSingle` | Registers 21 tools by role/gate, writes permission rules in the same loop | All platform tools disappear |
| `ProviderToolRegistry` | `engine/core/ProviderToolRegistry.java:112` | SPI tool registration | `registerProviders` / `eligibleSpecs` | Collects providers, filters and bridges registration, writes ALLOW/ASK | All business tools become unavailable |
| `BizToolAgentAdapter` | `engine/core/BizToolAgentAdapter.java:32` | SPI → engine tool | `doExecute` / `checkPermissions` | Allows read-only, sets ASK for writes, auditing, progress reporting | SPI tools cannot execute |
| `AssistantSkillGateMiddleware` | `engine/core/AssistantSkillGateMiddleware.java:55` | Skill visibility authority | `filterVisible` / `visibleTo` | Disabled mask + minRole + matrix | Skills become visible to everyone |
| `AssistantSkillUsageMiddleware` | `engine/core/AssistantSkillUsageMiddleware.java:58` | Skill usage statistics | `onActing` | Increments by 1 only on successful retrieval; deduplicates manual pills | Usage count stays at 0 |
| `AssistantPlanGateMiddleware` | `engine/core/AssistantPlanGateMiddleware.java:78` | Plan-pending write gate | `onReasoning` / `onActing` | Strips write tools; rejects same-batch write calls | Writes happen without confirmation |
| `HeartbeatMiddleware` | `engine/core/HeartbeatMiddleware.java:49` | Stream-layer heartbeat | `withHeartbeat` | Emits `dcs-heartbeat` every 20 seconds | Frontend falsely detects disconnect during idle periods |
| `AssistantCompactionMiddleware` | `engine/core/AssistantCompactionMiddleware.java:82` | Auto-compaction | `onReasoning` / `microcompact` | Micro-compaction → full summary → writes divider/audit; circuit-breaks on failure | Context overflows window |

#### Table C: Sessions, HITL, Skill Repository, Billing, and Automation

| Class | File:Line | One-Line Responsibility | Core Methods | What It Specifically Does | Impact If Removed |
|---|---|---|---|---|---|
| `RunLedgerService` | `service/RunLedgerService.java:58` | Session/run persistence | `ensureConversation` / `registerRun` / `persistUserRound` / `finishRun` | Initial binding, registration, single-transaction user turn persistence, terminal state | No session history |
| `ConversationResumeService` | `service/ConversationResumeService.java:39` | Stream resume check | `prepare` | Queries latest RUNNING run; attaches if resumable, polls otherwise | attach endpoint stops working |
| `AssistantHitlController` | `controller/AssistantHitlController.java:48` | Pending card query | `pending` | Ownership check + cache rebuild; 409 across instances | Confirmation card disappears after refresh |
| `AssistantPendingInterruptCache` | `engine/persist/AssistantPendingInterruptCache.java:59` | Pending card cache | `store` / `peek` / `clear` | Stores interrupt cards by thread | Cannot recover after switching devices |
| `AssistantAskUserController` | `controller/AssistantAskUserController.java:49` | Clarification response | `answer` / `snooze` | Answers via dedicated endpoint while run stays RUNNING | Clarification card cannot be submitted |
| `AssistantStateStoreConfig` | `engine/config/AssistantStateStoreConfig.java:39` | Agent state storage | `assistantStateStore` | Wraps DataSource, `search_path=agentscope,public` | State is lost across requests |
| `AssistantSkillSource` | `engine/core/AssistantSkillSource.java:88` | Three-tier skill repository | `repositories` / `all` | Merges classpath → config → DB | Only built-in skills remain |
| `DatabaseSkillRepository` | `engine/core/DatabaseSkillRepository.java:55` | Online skill layer | `getAllSkills` / `disabledIds` | Reads tenant skill rows; 30s TTL; skips malformed rows | Skill edits in Capability Center do not take effect |
| `AiBillingService` | `../ruoyi-ai-billing/.../AiBillingService.java:156` | Billing ledger posting | `recordTransactionalUnified` / `recordTransactionalUnifiedDetail` | Idempotency → pricing → two-tier prepaid/wallet deduction → inserts usage | Charges are not posted to the ledger |
| `AutomationRunner` | `service/AutomationRunner.java:210` | Unattended execution | `run` | Read-only assembly + `agent.call().block()`, bypassing AGUI | Automation tasks do not execute |
| `AssistantExpertService` / `AssistantExpertWriteService` | `service/AssistantExpertService.java`, `service/AssistantExpertWriteService.java` | Expert read/write | `listExperts` / `detail` / `verifySnapshot`; `create` / `update` / `review` / `toggle` | Role-based visibility; state machine + optimistic lock + review log in one transaction | Expert list is empty, review fails |
| `ExpertAssemblyPolicy` | `support/ExpertAssemblyPolicy.java` | Expert assembly | `allowedToolNames` / `composeSystemPrompt` | Read-only = platform read-only retention list; custom = whitelist intersection | Selecting "Read-only" still grants all tools |

### 5.17 Experts: Session-Level Expert Configuration + Intra-Tenant Reviewed Sharing (Expert Mode Phase 1, 2026-12-21)

**What an expert is**: A reusable agent configuration—persona (system prompt), tool scope (Read-only / Custom whitelist / All), optional model configuration and thinking level, and category / tags / example prompts. Once a session binds an expert, the entire session is assembled using **the snapshot frozen at the moment of review approval** (see 5.6). It is completely separate from "sub-agents used for task delegation": experts use a dedicated API prefix `/assistant/subagent/experts` and do not enter the delegation catalog; the existing `/defs/**` only recognizes rows matching `publish_status IS NULL`.

**Data** (migration `backend/script/sql/migration/20261221_expert_autoread.sql`, repeatable; baseline kept in sync with deployment SQL):

- Reuses `assistant_subagent_def`: rows where `publish_status` is non-null are experts (`draft` / `pending` / `shared` / `rejected` / `disabled`), with 11 additional columns—`category`, `tags`, `quick_prompts`, `publish_status`, `owner_id`, `source_kind` (`manual` / `builtin`), `version` (display version, not an optimistic lock), `published_snapshot`, `snapshot_sha256`, `lock_version` (optimistic lock), and `published_at`.
- `assistant_conversation.expert_id`: the expert used for this session, written once at session creation (an empty draft with no messages sent yet can still be bound once retroactively) and immutable once chatting officially begins.
- `assistant_expert_review`: append-only review and enable/disable log (`submit` / `withdraw` / `approve` / `reject` / `enable` / `disable`, all recording the operator; the reason is present only on the "Rejected" row, and the snapshot hash at the time is present only on the "Approved" row).

**State machine** (`support/ExpertStateMachine.java`, pure function; all invalid transitions return 409 with Chinese status labels in the message):

```
draft ──submit──▶ pending ──approve──▶ shared ──disable──▶ disabled
  ▲                 │ │                                       │
  │                 │ └─reject (reason required)─▶ rejected   └─enable─▶ shared (snapshot unchanged, no re-review)
  └───withdraw──────┘                    rejected ──resubmit──▶ pending
shared / disabled ──edit & save──▶ pending (published snapshot untouched)
```

Deletion applies only to `draft` / `rejected` (soft delete).

**How a session binds an expert**:

1. The first message of a new task carries `forwardedProps.expertId`. Blank = not carried; carried but unparsable → 400 "Invalid expert parameter, please reselect an expert" (`ExpertIdParser`, never silently treated as a regular session).
2. `AssistantRuntimeContextResolver.persistUserSide` → `RunLedgerService.persistUserRound(…, expertId)` writes `expert_id` on the session row within the same transaction that persists the user message. Before binding, it passes `AssistantExpertService.bindExpert`: it must belong to the current tenant, be `shared`, not be deleted, and have a snapshot; otherwise 400 "This expert is no longer available, please select another". Session already bound to a different expert → 409 "The expert bound to this session cannot be changed, please start a new session"; a session that already has messages later carries an expert → 409 "Please start a new session before selecting an expert"; an empty draft with no messages sent yet can be bound retroactively (`ConversationDraftService.applyExpertBinding`—the row re-read when concurrent initial creation loses a race also goes through this check).
3. On every subsequent turn, `AssistantAgentFactory.create` fetches the snapshot via `expert_id` on the session row for assembly. Disabling an expert does not affect already-bound sessions (`verifySnapshot` only verifies the snapshot hash and ignores publication status); after an expert row is soft-deleted, existing sessions bound to it continue normally—if `verifySnapshot` cannot find it among non-deleted rows, it queries again including soft-deleted rows solely for historical sessions (new bindings go through `bindExpert`, which soft-deleted rows cannot pass); only when the row truly cannot be found (non-existent / different tenant) does it report "Expert configuration does not exist, unable to continue session".
**Runtime assembly**: After each message enters `AssistantRuntimeContextResolver.resolve`, passes the admission gate, deducts a daily turn, and persists the user message along with a RUNNING run, `applyExpertThinkTier` reads the bound expert's snapshot once—using it as the source of truth for the tier and passing it along for reuse by the subsequent assembly fingerprint. If reading the snapshot fails, the current run is conditionally finalized first and the daily turn is refunded before surfacing the error message to the user (the original message for business exceptions; database failures are translated into a 503 "Expert configuration is temporarily unavailable, please try again later"; if finalization itself also fails, it only logs the error and leaves the current run for the background reaper to finalize); if a database failure occurs while reading the session row, execution proceeds as if no expert were bound, keeping default session behavior unchanged. The assembly fingerprint (`currentAssemblyFingerprint`) and the factory build side (`AssistantAgentFactory.create`) share the same formula: tenant configuration + effective model window for this turn (using the expert's model if the expert pins one) + web-access availability flag + module version + expert snapshot segment (`ExpertAssemblyPolicy.assemblyKey`, extracting only the fields involved in assembly and compressing them into a sha256 digest); once the snapshot segment changes (a new version is published upon re-review approval), any session bound to it rebuilds the entire assembly on its next message. When building the agent, tools are pruned according to the snapshot (`ExpertAssemblyPolicy`); experts with a custom allowlist do not include self-service skill reading (passing false as the fifth argument to the `AssistantSkillGateMiddleware` constructor: neither registering the skill-reading tool nor appending the skill catalog).

**Who can do what**:

| Action | Endpoint | Permissions & Validation |
|---|---|---|
| List | `GET /assistant/subagent/experts` (in `AssistantSubagentController`) | `smartdock:assistant:use`; regular members only receive `shared` without owner information; users with edit permission receive all records in the current tenant |
| Detail | `GET …/experts/{id}` | `smartdock:assistant:use`; regular members can only view `shared`, with private fields such as full persona text and tool allowlist set to null; only the author and users with edit permission receive the full payload (reviewers receive the full payload in the response of the review endpoint, not from the detail endpoint) |
| Create / Enable & Disable / Batch Enable & Disable | `AssistantExpertController` | Requires only edit permission (`smartdock:assistant:subagent:edit`), regardless of creator |
| Edit / Submit / Withdraw / Delete | `AssistantExpertController` | Edit permission + ownership check: only the author or an admin can modify; preset experts can only be modified by an admin and cannot be deleted; deletion is only open to Draft / Rejected items |
| Review (Approve / Reject) | `POST …/experts/{id}/review` | `smartdock:assistant:expert:review` (granted to platform admins by default); no ownership check |
| Review History | `GET …/experts/{id}/reviews` | Visible to reviewers or the author; other members receive 403 for `shared` rows and 404 (as non-existent) for non-`shared` rows |

"Edit permission" = platform admin or holding `smartdock:assistant:subagent:edit`; "Review permission" = platform admin or holding `smartdock:assistant:expert:review`. Both represent role-level trust, so an author who also holds review permission can review an expert they submitted themselves (organizations with only a single admin do not have a second person to review). Regular members (the default "Member" role holds neither) can only view and invoke shared experts—Phase 1 does not allow members to create their own experts.

**A known boundary**: The list endpoint filters by edit permission, so users without edit permission only receive `shared`. Consequently, a custom role granted "review permission only, without edit permission" currently cannot see experts pending review (default roles are unaffected: both tenant admins and platform admins hold both permissions). Whether to support such a "pure reviewer" role remains an open question.

**Three rules on the write path** (`AssistantExpertWriteService`): Review executes "freeze snapshot + write review log + conditional update" within the same transaction; edit / review / enable & disable all perform conditional updates with `lock_version` and return 409 on mismatch; batch enable & disable executes item by item without failing unaffected items, duplicate IDs are counted only once, and failed items return per-item reasons (IDs in `ok` are strings to prevent Snowflake ID precision loss; `id` in `failed` is a Long, serialized as a string when sent down). Each of the six state actions (Submit / Withdraw / Approve / Reject / Enable / Disable) appends one row to the review log; Edit and Delete write no log by design. In the review log, `snapshot_sha256` is populated only on the "Approve" row (recording which snapshot was frozen).

**Cleanup policy**: Both expert definitions and review logs are tenant-level configuration and audit records, so they are excluded from "personal data erasure" and single-user deletion flows (following the same policy as sub-agent definitions and operation logs: a deleted author is displayed as "Unknown" in the UI); they are deleted together when the entire tenant is canceled (`TenantLifecycleService`, deleting review logs first and definitions second). `expert_id` on a session is cleared along with the session row.

**Presets**: At startup, `AssistantExpertSeedRunner` (core entry point, registered in `ModuleEntryGuardTest`) idempotently seeds 3 preset experts (Contract Review / Weekly Report Assistant / Policy Q&A) for every existing tenant: it queries before inserting by `(tenant_id, slug)`, performs inserts via `ON CONFLICT DO NOTHING`, and does not overwrite rows modified by the tenant; tenants created at runtime are lazily seeded upon their first read of the expert list (using the same implementation). Avatar colors for the three presets are assigned positionally (Contract Review orange `#d97706` / Weekly Report Assistant green `#1f8a5b` / Policy Q&A purple `#7c3aed`); color is one of the published snapshot fields, so newly seeded rows match their snapshot while existing rows do not have their colors changed by the seeder (changing a color requires editing → re-reviewing to produce a new snapshot). The preset tool allowlist is `AssistantExpertService.PRESET_TOOLS` (5 items: `read_file` / `grep_files` / `glob_files` / `list_files` + `doc_toolbox`); expert allowlist validation and the `expertTools` options of `/defs/options` use `SubagentToolCatalog.EXPERT_TOOLS` (9 items = 8 items from `SAFE_TOOLS` + `doc_toolbox`), with validation entry point `normalizeExpertAllowedTools` (accepting `doc_toolbox`); the sub-agent safety-belt list `SAFE_TOOLS` does not include `doc_toolbox`, so sub-agent `normalizeAllowedTools` still rejects it.

---

## 6. Data Plane: Table Ownership and Tenant Isolation

### 6.1 Table Ownership (by Domain)

| Domain | Primary Tables | Notes |
|---|---|---|
| Profile (profile) | `profile_event`, `profile_event_archive`, `profile_subject`, `profile_identity_link/merge`, `profile_score_dimension/rule`, `profile_score_snapshot`, `profile_score_model`, `profile_model_run/snapshot`, `profile_segment*`, `profile_review_queue`, `profile_reach_*`, `profile_engine_config`, `profile_source_config`, `profile_protocol`, `profile_schema_registry`, `profile_pii_field` | `profile_pii_field` is a global field dictionary without `tenant_id` |
| Analytics (analytics) | `analytics_session`, `analytics_daily`, `analytics_funnel`, `analytics_custom_report`, `analytics_replay_task`, `analytics_rebuild_log`, `analytics_visitor_first_seen` | Event source queries `profile_event` directly without a separate event table |
| Collection (demo mission) | `task`, `task_field`, `submission`, `audit`, `notice`, `feedback`, `dcs_changelog` | `dcs_changelog` is a global table |
| Risk Control (risk) | `risk_event`, `risk_rule`, `risk_whitelist`, `risk_action`, `profile_review`, `captcha_log`, `sensitive_word`, `word_fp_feedback` | All include `tenant_id` |
| Billing (ai-billing) | `ai_config`, `ai_model_price`, `ai_usage`, `ai_provider_access`, `ai_model_health`, `tenant_wallet`, `tenant_wallet_ledger`, `tenant_billing_mode`, `ai_credit_*`, `service_charge_rule`, `wallet_payment_order`, `wallet_alert_state`, `ai_doc_domain` | `ai_credit_plan` is a global plan table |
| File Security (file-security) | `file_review`, `file_review_config`, `file_guard_log` | All include `tenant_id` |
| System (system) | `sys_user`, `sys_role`, `sys_dept`, `sys_post`, `sys_config`, `sys_dict_*`, `sys_notice`, `sys_oss`, `sys_social`, `sys_logininfor`, `sys_oper_log`, `sys_module`, `sys_module_audit` | `sys_menu`, `sys_tenant`, `sys_tenant_package`, `sys_client`, `sys_oss_config`, `sys_deployment` (deployment mode, global single-row), and join tables are global tables |
| Assistant (assistant) | `assistant_conversation`, `assistant_folder`, `assistant_message`, `assistant_run`, `assistant_run_issue`, `assistant_favorite`, `assistant_feedback`, `assistant_memory`, `assistant_memory_pref`, `assistant_memory_auto_task`, `assistant_memory_consolidation_batch`, `assistant_skill`, `assistant_skill_usage`, `assistant_user_pref`, `assistant_user_quota`, `assistant_attachment`, `assistant_action`, `assistant_compaction`, `assistant_config`, `assistant_model_setting`, `assistant_announcement`, `mcp_server`, `mcp_call_log`, `assistant_subagent_def`, `assistant_subagent_run`, `assistant_subagent_event`, `assistant_expert_review`, `assistant_web_search_log`, `assistant_expert_package`, `assistant_expert_package_version`, `assistant_expert_package_import`, `kb_connection`, `kb_document`, `kb_call_log` | Plus three `agentscope.*` state tables; experts reuse `assistant_subagent_def` (rows where `publish_status` is non-null), see 5.17; the three `kb_*` tables cover external knowledge base connections / documents / invocation logs; the three expert-package tables cover installed packages / version snapshots / import records |
| Agent State | `agentscope.agentscope_sessions`, `agentscope.agentscope_snapshots`, `agentscope.agentscope_store` | Dedicated schema, read and written by the AgentScope framework |

> Scale basis: `backend/script/sql/baseline/` contains 157 `CREATE TABLE` entries (`01_schema.sql` 150 = public 142 + agentscope 8, `07_analytics.sql` 7; 149 tables in public and 8 in agentscope in total), among which only 1 table retains the `dcs_` prefix (`dcs_changelog`, on the data-plane allowlist). The baseline is the source of truth for DDL, while incremental changes go through `migration/*.sql`.

### 6.2 Three Rules for Tenant Isolation

1. **Business tables include `tenant_id`**: `TenantLineInnerInterceptor` in MyBatis-Plus automatically injects the filter condition.
2. **Global tables are explicitly excluded in `tenant.excludes`**: `sys_menu`, `sys_tenant`, `sys_tenant_package`, `sys_client`, `sys_oss_config`, `sys_role_menu`, `sys_user_role`, `sys_deployment`, `dcs_changelog`, etc. Newly added global tables must be synced to this list; otherwise, the plugin treats them as business tables, appends the tenant condition, and fails with a "column does not exist" error.
3. **When handwritten SQL fails due to plugin injection**: Add `@InterceptorIgnore(tenantLine = "true")` and write the tenant condition manually in the SQL. Never add a table to excludes just to bypass the error.

### 6.3 PostgreSQL Dialect Red Lines

| Prohibited | Use Instead |
|---|---|
| Backticks `` ` `` | Double quotes or unquoted |
| `LIMIT offset, n` | `LIMIT n OFFSET offset` |
| `GROUP_CONCAT` | `string_agg` |
| Auto-increment primary keys | Snowflake ID (`ASSIGN_ID`) |
| UUID primary keys | Snowflake ID (unless required by an external contract) |

### 6.4 JSONB Use Cases

| Table / Column | Stored Content | Why JSONB |
|---|---|---|
| `profile_event.props` | Event properties | Fields vary across events; lightweight schema validation |
| `task.assignee_user_ids` / `auditor_user_ids` | User ID array | Multiple users per task; avoids a join table |
| `submission.data` | Dynamic field values | Field definitions live in `task_field`; values vary with definitions |
| `assistant_config.tool_gate` | Tool toggle matrix | Tool names grow dynamically; avoids adding columns every time |
| `profile_score_model` configuration | Binning / weights | The entire model is a JSON tree |

### 6.5 DDL Discipline

- Adding a table / column / index / trigger / view: **update the corresponding baseline file + create a new migration**, and both must be idempotently re-executable (`IF NOT EXISTS` / `ON CONFLICT`).
- The baseline is the authoritative schema for "provisioning a fresh environment in one pass"; migrations are for "incremental upgrades of existing environments."
- Changing code without updating DDL = immediate deployment failure in fresh environments; this is a hard gate in this repository.

---

## 7. Cross-Cutting Capabilities: What Every Request Touches

### 7.1 Authentication and Permissions

| Item | Rule |
|---|---|
| Login session | Sa-Token, JWT simple mode |
| Token transport | `Authorization: Bearer <token>` |
| Login ID format | `userType:userId` (e.g., `"00:1"`), parsed via `LoginHelper.getUserId()` |
| Permission string | **Three-segment** `domain:resource:action`; two-segment strings fail to match super-admin `*:*:*` |
| Permission sources | Role permissions + menu permissions, aggregated by `SysPermissionServiceImpl` |
| Frontend directive | `v-hasPermi="['a:b:c']"`; removes the DOM element directly when unauthorized |

### 7.2 Tenants

- `TenantHelper.getTenantId()`: Current tenant (the dynamic tenant when a super admin switches tenants).
- `TenantHelper.dynamic(...)`: Temporarily switches the tenant, which **deletes the super admin's switched state**; save it first and restore it afterward.
- The assistant resolver cannot access the Sa-Token context on streaming threads, so the dynamic tenant must be read directly from the Redis key by `userId` (`resolveTenantId` L352).

### 7.3 Encryption Keys (Fail-Fast on Startup)

| Environment Variable | What It Protects | Rule |
|---|---|---|
| `SMARTDOCK_AI_CONFIG_KEY` | `ai_config.api_key`, `ai_provider_access.api_key` | 16/24/32-character printable ASCII; unconfigured / wrong length / legacy key → **service refuses to start** |
| `SMARTDOCK_MCP_HEADERS_KEY` | `mcp_server.headers` | Must differ from the previous key |
| `SMARTDOCK_KB_CREDENTIAL_KEY` | `kb_connection.credential_ciphertext` | All three keys must be mutually distinct; missing when enabled knowledge base connections exist → **service refuses to start** (`KbCredentialKeyStartupRunner`); allowed to start when no enabled connections exist yet, but saving a connection is rejected |

`EncryptKeyStartupRunner` / `KbCredentialKeyStartupRunner` perform startup validation; `EncryptKeyMigrationRunner` handles automatic key rotation (the legacy built-in key is used only for decryption and never for encryption; it covers only historical ciphertexts for the AI and MCP keys, as external knowledge base tables contain no legacy-key ciphertexts). `@EncryptField` on fields must specify only the placeholder `${smartdock.encrypt.*}`; literals are prohibited.

### 7.4 Idempotency and Deduplication

| Scenario | Mechanism |
|---|---|
| Event ledger | Unique `(tenant_id, source, event_uid)` + `insertIgnore` |
| In-app notifications | `dedup_key` + partial unique index |
| Duplicate form submission | `@RepeatSubmit` + Redis aspect |
| Billing | `ai_usage` idempotency key + wallet/points ledger idempotency key (note the boundary in 4.5) |
| Segmentation / scoring concurrency | Redisson lock + `advisoryXactLock` |

### 7.5 Rate Limiting, Logging, and Time Zone

| Capability | Rule |
|---|---|
| Rate limiting | `@RateLimiter` + Redis aspect; assistant additionally enforces an admission gate (dual active limits per tenant and site-wide) |
| Operation logs | `@Log` + `LogAspect` → `OperLogEvent` → asynchronously persisted to `sys_oper_log` |
| Login logs | `SaTokenListener` → `LogininforEvent` → asynchronously persisted to `sys_logininfor` |
| Time zone | Backend fixed to GMT+8 (`-Duser.timezone=GMT+8`); seed and test data follow UTC+8 wall-clock time |
| Exceptions | `GlobalExceptionHandler` uniformly converts exceptions to `R<T>`; business exceptions use `ServiceException` with a code |

---

## 8. Tests and Gates: Which Rules Are "Hard-Wired"

### 8.1 Three ArchUnit Gates

| Test | Path | What It Catches |
|---|---|---|
| `LayeringTest` | `ruoyi-admin/src/test/java/org/dromara/test/arch/LayeringTest.java` | Controllers must neither depend directly on Mappers nor borrow Services from other modules |
| `PackageHygieneTest` | Same directory as above | Whether package names and layering of new code comply; `assistant.legacy` main and test trees must have 0 occurrences of `.java` (since Batch 9) |
| `PackageMigrationGuardTest` | Same directory as above | Migration progress guard; baseline counts may only decrease, never increase |

Baseline file: `ruoyi-admin/src/test/resources/arch-baseline.json`. **Residual lines are caught by the test**, so remove the corresponding line whenever you fix a violation—never only add without removing.

### 8.2 Unit Test Distribution

| Module | Test Files | Representative Tests |
|---|---:|---|
| `ruoyi-admin` | 209 | `LayeringTest`, `PackageHygieneTest`, `P06AguiSseTest`, `D1BillingTest` |
| `ruoyi-profile-engine` | 48 | `AnalyticsSessionizerTest`, `ProfileRuleWeightsTest`, `ProfilePiiMaskerTest` |
| `ruoyi-assistant` | 108 | `AssistantTenantScopeTest`, `AssistantMcpEndpointContractTest`, `BillingModelDecoratorQuotaMapTest` |
| `ruoyi-ai-billing` | 31 | `AiBillingCalculatorUnitTest`, `ProviderKeyPoolUnitTest` |
| `ruoyi-risk` | 19 | `RiskScoreServiceUnitTest`, `CaptchaServiceUnitTest` |
| `ruoyi-file-security` | 13 | `FileGuardDecisionUnitTest`, `PdfJsScannerUnitTest` |
| `ruoyi-mission` | 4 | `StateMachineTest`, `FieldValidatorTest` |
| `ruoyi-system` | 8 | Extension marketplace: manifest validation / installation transaction / installation state / updates / provenance |
| `ruoyi-job` / `ruoyi-assistant-spi` | 0 | No `src/test` |

> Test file counts were tallied on 2026-12-15 based on `src/test/**/*.java` in each module; test case counts vary across batches, so refer to the actual command output.

### 8.3 Two Pitfalls When Running Tests

1. **The root POM defaults to `skipTests=true`**. Without explicitly passing `-DskipTests=false`, you get a false green.
2. **Surefire filters with `groups`** (`local` / `dev`). Running gate checks must include `-Dgroups=local` (or `local,dev`); otherwise, test cases under `@Tag("local")` will not execute at all. Refer to `backend/AGENTS.md` and the acceptance prompt for exact commands.

---

## 9. Known Boundaries and Unverified Items (Tiered by Evidence Level)

> This section follows the repository's evidence rules: **Confirmed by source tracing** = the execution path is provably present from reading code alone; **Confirmed by test** = backed by a failing or passing test; **Unverified** = lacking runtime conditions. Never conflate "exists in source code" with "has occurred in production."

### 9.1 Confirmed by Source Tracing (Recommended for Scheduling)

| # | Issue | Evidence | Impact | Recommendation |
|---:|---|---|---|---|
| 1 | `SearchPathDataSource.withSearchPath` leaks pooled connections when `SET search_path` fails | `AssistantStateStoreConfig.java:59-62`: `try` wraps only `stmt`, leaving `conn` neither closed nor returned | Each state read/write during PG jitter leaks one connection, potentially exhausting the Hikari pool | Add an outer try/catch; on SET failure, call `conn.close()` before rethrowing |
| 2 | Billing idempotency key guarantees a narrower scope than older docs claimed | `BillingModelDecorator.java:38-41/373`: key includes `instanceId`; replays across subscriptions or agent rebuilds generate a new key | Replay scenarios may double-charge | Update documentation wording to "deduplication within the same subscription"; add a separate business key for cross-subscription deduplication |
| 3 | Compaction circuit breaker is scoped to the agent instance and unrecoverable | `AssistantCompactionMiddleware.java:139-157` (consecutive failure counter) + `350-353` (`blocked=true`) | Once tripped, long conversations in that session may hit the provider's window limit and error out without self-healing | Switch sessions / trigger a rebuild, or add a "manual reset" entry point |
| 4 | Enricher performs inline synchronous DB queries on the hot path | `AssistantEventEnricher.java:88-107/256-279`; `AssistantRunRecorder.java:385/730` | Slow PG queries amplify SSE trailing-frame latency | Add a short-lived cache for run lookups; keep terminal-state writes synchronous (correctness first) |

### 9.2 Unverified (Requires Runtime / Environment)

| # | Issue | Why Unverified | How to Verify |
|---:|---|---|---|
| 5 | When a super admin switches tenants, the resolver's dynamic tenant key and the factory's snapshot tenant key may diverge | Requires actually switching tenants as super admin + changing tiers + inspecting logs | Observe whether `[AgentRebuild] 权限规则装回旧会话 state 失败` (failed to load permission rules back into old session state) appears |
| 6 | Whether `ProfileRiskReviewService.ensurePending` has any production call sites | Only unit test invocations found across the repository | Search globally for call sites; if none exist, confirm whether it is a reserved API |
| 7 | Whether `AiGateway` has any business consumers | Only internal billing and unit test references found | Search frontend/backend calls; confirm whether it is planned for Phase 2 |
| 8 | Whether `RiskCaptchaController` allows anonymous access | No permission annotations on the class; relies on the global login interceptor | Test with an unauthenticated request + inspect `security.excludes` |
| 9 | Concatenation format of `session_id` in `JdbcAgentStateStore` | Framework implementation lives outside this repository | Decompile / inspect AgentScope source code, or check actual rows in PG |
| 10 | No circular dependencies at the POM level, but whether hidden runtime cycles exist at the bytecode level | Full-repository bytecode analysis has not been performed | Run a full dependency analysis using `jdeps`/ArchUnit |

### 9.3 Explicitly Uninspected High-Risk Areas

- **Frontend build artifacts and CDN deployment**: This document inspects only the backend.
- **SnailJob server scheduling metadata**: Maintained by a standalone service; no DDL exists in this repository.
- **Model providers' actual billing rules**: Only this repository's accounting logic was inspected; provider invoices are not verified.
- **Multi-instance network partition / split-brain** (split-brain: instances lose contact with each other and each assumes it is the sole active worker): Only sticky routing and the `owner_instance` code path were inspected; no fault injection was performed.

---

## Appendix A: Full Controller Inventory (by Domain)

> Basis: 99 Controllers under `ruoyi-modules` (counted on 2026-12-14); method count is a rough tally of `@*Mapping` within each Controller.

### A.1 Profile — profile (15, `com.smartdock.profile.query`)

| Controller | Base Path | Methods |
|---|---|---:|
| `ProfileQueryController` | `/profile` | 8 |
| `ProfileAdminController` | `/profile` | 4 |
| `ProfileDeletionController` | `/profile/deletion` | 3 |
| `ProfileExportController` | `/profile/export` | 1 |
| `ProfileSourceConfigController` | `/profile/source-config` | 1 |
| `ProfileIdentityController` | `/profile/identity` | 2 |
| `ProfileProtocolController` | `/profile/protocol` | 5 |
| `ProfileSchemaController` | `/profile/schema` | 3 |
| `ProfileScoreModelController` | `/profile/model` | 17 |
| `ProfileRuleController` | `/profile/rule` | 12 |
| `ProfileDimensionController` | `/profile/dimension` | 8 |
| `ProfileScenarioController` | `/profile/scenario` | 5 |
| `ProfileSegmentController` | `/profile/segment` | 16 |
| `ProfileReviewController` | `/profile/review` | 7 |
| `ProfilePiiFieldController` | `/profile/pii` | 3 |

### A.2 Analytics — analytics (3)

| Controller | Base Path | Methods |
|---|---|---:|
| `AnalyticsController` | `/analytics` | 25 |
| `AnalyticsHealthController` | `/analytics/health` | 1 |
| `AnalyticsReplayController` | `/analytics/replay` | 5 |

### A.3 Data Collection Demo: mission (7)

| Controller | Base Path | Method Count |
|---|---|---:|
| `TaskController` | `/task` | 8 |
| `SubmissionController` | `/submission` | 2 |
| `AuditController` | `/audit` | 3 |
| `FeedbackController` | `/mission/feedback` | 7 |
| `NoticeController` | `/notice` | 2 |
| `ChangelogController` | `/changelog` | 5 |
| `StatsController` | `/mission/stats` | 1 |

### A.4 Risk Control: risk (8)

| Controller | Base Path | Method Count |
|---|---|---:|
| `RiskDashboardController` | `/risk` | 3 |
| `RiskEventController` | `/risk` | 2 |
| `RiskActionController` | `/risk` | 11 |
| `RiskRuleController` | `/risk` | 5 |
| `RiskWhitelistController` | `/risk` | 4 |
| `RiskContentConfigController` | `/risk/content-config` | 2 |
| `SensitiveWordController` | `/sensitive-word` | 8 |
| `RiskCaptchaController` | `/captcha` | 4 |

### A.5 Billing: ai-billing (12)

| Controller | Base Path | Method Count |
|---|---|---:|
| `AiConfigController` | `/ai-config` | 29 |
| `AiModelPriceController` | `/ai-model-price` | 7 |
| `AiPriceController` | `/ai-price` | 2 |
| `AiUsageController` | `/ai-usage` | 5 |
| `AiCreditController` | `/ai-credit` | 12 |
| `TenantWalletController` | `/tenant-wallet` | 8 |
| `TenantWalletLedgerController` | `/tenant-wallet-ledger` | 1 |
| `WalletPaymentOrderController` | `/wallet-payment-order` | 3 |
| `ServiceChargeRuleController` | `/service-charge-rule` | 5 |
| `AiDocDomainController` | `/ai-doc-domain` | 5 |
| `AiFaviconController` | `/ai/favicon` | 1 |
| `AiSearchController` | `/ai-search` | 6 |

### A.6 File Security: file-security (1)

| Controller | Base Path | Method Count |
|---|---|---:|
| `FileReviewController` | `/fileReview` | 9 |

### A.7 System Management: system (25)

| Controller | Base Path | Method Count |
|---|---|---:|
| `SysUserController` | `/system/user` | 16 |
| `SysRoleController` | `/system/role` | 15 |
| `SysMenuController` | `/system/menu` | 10 |
| `SysDeptController` | `/system/dept` | 7 |
| `SysPostController` | `/system/post` | 8 |
| `SysDictTypeController` | `/system/dict/type` | 8 |
| `SysDictDataController` | `/system/dict/data` | 7 |
| `SysConfigController` | `/system/config` | 9 |
| `SysNoticeController` | `/system/notice` | 5 |
| `SysClientController` | `/system/client` | 7 |
| `SysTenantController` | `/system/tenant` | 12 |
| `SysTenantPackageController` | `/system/tenant/package` | 8 |
| `SysOssController` | `/resource/oss` | 6 |
| `SysOssConfigController` | `/resource/oss/config` | 6 |
| `SysSocialController` | `/system/social` | 1 |
| `SysProfileController` | `/system/user/profile` | 4 |
| `SysNoticePortalController` | `/announcement` | 4 |
| `CacheController` | `/monitor/cache` | 1 |
| `SysLogininforController` | `/monitor/logininfor` | 5 |
| `SysOperLogController` | `/monitor/operlog` | 4 |
| `SysUserOnlineController` | `/monitor/online` | 4 |
| `ModuleController` | `/smartdock/module` | 4 |
| `ModuleAuditController` | `/smartdock/module` | 1 |
| `DeploymentController` | `/smartdock/deployment` | 2 |
| `ExtensionMarketController` | `/smartdock/market` | 10 |

### A.8 Assistant: assistant (37)

| Controller | Base Path | Method Count |
|---|---|---:|
| `AssistantActionController` | `/assistant` | 4 |
| `AssistantAnnouncementController` | `/assistant/announcement` | 4 |
| `AssistantAskUserController` | `/assistant` | 3 |
| `AssistantAttachmentController` | `/assistant/attachment` | 2 |
| `AssistantAutomationController` | `/assistant/automations` | 18 |
| `AssistantAutonomyController` | `/assistant/autonomy` | 1 |
| `AssistantBlockedCapabilityController` | `/assistant` | 2 |
| `AssistantCapabilityPanoramaController` | `/assistant/capability` | 1 |
| `AssistantConversationController` | `/assistant` | 17 |
| `AssistantConversationDraftController` | `/assistant/conversation` | 1 |
| `AssistantConversationFolderTaskController` | `/assistant/conversation` | 1 |
| `AssistantConversionAdminController` | `/assistant/conversion/admin` | 4 |
| `AssistantConversionController` | `/assistant/conversion` | 4 |
| `AssistantConversionInternalController` | `/assistant/conversion/internal` | 5 |
| `AssistantElicitationController` | `/assistant` | 1 |
| `AssistantExpertController` | `/assistant/subagent/experts` | 10 |
| `AssistantFavoriteController` | `/assistant/favorite` | 3 |
| `AssistantFeedbackController` | `/assistant` | 3 |
| `AssistantFolderController` | `/assistant/folder` | 7 |
| `AssistantHitlController` | `/assistant/hitl` | 1 |
| `AssistantMcpController` | `/assistant/mcp` | 6 |
| `AssistantMemoryController` | `/assistant/memory` | 9 |
| `AssistantModelSettingController` | `/assistant/model-setting` | 4 |
| `AssistantQuotaController` | `/assistant/quota` | 7 |
| `AssistantReportController` | `/assistant/report` | 1 |
| `AssistantRetentionController` | `/assistant/retention` | 6 |
| `AssistantRuntimeController` | `/assistant/admin/runtime` | 3 |
| `AssistantSandboxAdminController` | `/assistant/runtime/sandbox` | 7 |
| `AssistantSkillAdminController` | `/assistant/skill` | 13 |
| `AssistantSkillViewerController` | `/assistant/skills` | 1 |
| `AssistantStatusController` | `/assistant` | 13 |
| `AssistantSubagentController` | `/assistant/subagent` | 14 |
| `AssistantToolGateController` | `/assistant/toolgate` | 2 |
| `AssistantToolViewerController` | `/assistant/tools` | 1 |
| `AssistantUserPrefController` | `/assistant/user-pref` | 2 |
| `AssistantWorkspaceFileController` | `/assistant/workspace/file` | 14 |
| `CapabilityController` | `/ai/capability` | 4 |

### A.9 admin Itself (5)

| Controller | Base Path |
|---|---|
| `AuthController` | `/auth` |
| `BootstrapController` | `/auth/bootstrap` |
| `SysProfileEmailController` | `/system/user/profile/email` |
| `CaptchaController` | No class-level path |
| `IndexController` | No class-level path |

---

## Appendix B: Key Source Code Index (By "What I Want to See")

| I want to see… | Open |
|---|---|
| Startup entry point | `backend/ruoyi-admin/src/main/java/org/dromara/DromaraApplication.java` |
| Module dependencies | `backend/pom.xml` + `backend/ruoyi-modules/*/pom.xml` |
| Global exception handling | `backend/ruoyi-common/ruoyi-common-web/src/main/java/org/dromara/common/web/handler/GlobalExceptionHandler.java` |
| Login/permission interception | `backend/ruoyi-common/ruoyi-common-security/src/main/java/org/dromara/common/security/config/SecurityConfig.java` |
| Tenant plugin | `backend/ruoyi-common/ruoyi-common-tenant/src/main/java/org/dromara/common/tenant/config/TenantConfig.java` |
| MyBatis plugin order | `backend/ruoyi-common/ruoyi-common-mybatis/src/main/java/org/dromara/common/mybatis/config/MybatisPlusConfig.java` |
| Cross-module adapter | `backend/ruoyi-admin/src/main/java/org/dromara/web/adapter/` |
| Profile event entry point | `backend/ruoyi-modules/ruoyi-profile-engine/src/main/java/com/smartdock/profile/event/ProfileEventServiceImpl.java` |
| Scoring engine | `.../profile/engine/ProfileScoreEngine.java` |
| Session reconstruction | `.../analytics/engine/AnalyticsSessionizer.java` |
| Data collection state machine | `.../statemachine/TaskStateMachine.java` / `SubmissionStateMachine.java` |
| Risk control scoring | `.../risk/service/RiskScoreService.java` |
| Billing ledger posting | `.../ruoyi-ai-billing/.../service/support/AiBillingService.java` |
| File review | `.../ruoyi-file-security/.../listener/OssUploadedEventListener.java` |
| Agent factory | `.../ruoyi-assistant/.../assistant/engine/core/AssistantAgentFactory.java` |
| Agent gatekeeper | `.../assistant/engine/core/AssistantRuntimeContextResolver.java` |
| Agent events | `.../assistant/engine/core/AssistantEventEnricher.java` |
| Tool registration | `.../assistant/engine/core/ToolRegistry.java` / `ProviderToolRegistry.java` |
| Skill gate | `.../assistant/engine/core/AssistantSkillGateMiddleware.java` |
| Compression | `.../assistant/engine/core/AssistantCompactionPolicy.java` / `AssistantCompactionMiddleware.java` |
| State storage | `.../assistant/engine/config/AssistantStateStoreConfig.java` |
| Replay sink | `.../assistant/engine/core/AssistantRunStreamHub.java` |
| Frontend AGUI client | `frontend/src/api/smartdock/assistant/aguiClient.ts` |

---

## Appendix C: Errata Against Legacy Documentation (This Document Prevails)

| # | Legacy Doc Claim | Status | Correct Fact |
|---:|---|---|---|
| 1 | `docs/agent-engine.md` L24: `app.agui.default-agent-id` | Outdated | Configuration key is `agentscope.agui.default-agent-id` |
| 2 | `docs/agent-engine.md` L32-75: Wiring excerpt | Outdated | Decorator/tool/middleware signatures have all changed; refer to `AssistantAgentFactory.java:158-400` |
| 3 | `docs/agent-engine.md` L112-113: 4 built-in skills | Outdated | Currently 30 (see 5.9) |
| 4 | `docs/agent-engine.md` L129: Compression threshold 60000 / retain 1/10 | Outdated | Trigger threshold = `max(4000, contextWindow − min(maxOutput, 21000) − 13000)`; tail window retains the last 1 turn |
| 5 | `docs/agent-engine.md` L130: Compression can be triggered manually | Outdated | No manual trigger endpoint found; the admin page only displays compression billing records |
| 6 | `docs/agent-engine.md` L140: AgentScope 2.0.3 | Outdated | Actually `io.agentscope:agentscope-bom:2.1.0-beta2` (28 event types unchanged) |
| 7 | `docs/agent-engine.md` L152-159: 3 CUSTOM frame types | Outdated | Actually 9 types + heartbeat + resume truncation (see 5.12.2) |
| 8 | `docs/agent-engine.md` L171: `AssistantHitlController` handles approve/abort | Incorrect | It only has `GET /pending`; approve/abort goes through `resume` in the next `/agui/run` |
| 9 | `docs/architecture.md` L114: Frontend SSE uses `utils/sse.ts` | Misattributed | AGUI chat uses `frontend/src/api/smartdock/assistant/aguiClient.ts` (fetch + ReadableStream); `utils/sse.ts` is the EventSource for notification push |
| 10 | `docs/architecture.md` L115: SPI tool examples | Outdated | Actually three providers: mission (tasks/to-dos/submissions/task creation), profile (profiles/audience targeting/segmentation/review), analytics (overview/trends/funnel/retention/path/custom) |
| 11 | `docs/architecture.md` L118: Idempotency key prevents duplicate ledger posting | Overstated | Only prevents duplicate triggers within the same subscription; cross-subscription or agent reconstruction may double-post (see 4.5/9.1) |

---

*This document is the product of read-only codebase mapping + source code spot-checking; no business code was modified. If you encounter line-number drift, rely on the class/method names as authoritative, and feel free to update this document directly.*
