[中文](AGENTS.md) | **English** | [Türkçe](AGENTS.tr.md)

# AGENTS.md

This file provides guidance to AI coding agents when working with code in this repository. Its design is modeled on the file of the same name in the internal parent repository (read-only; parent repository references are recorded only in `.workshop/` internal notes and must never be committed to git) and rewritten to match the actual state of the smart-dock open-source edition.

## Project Overview

SmartDock backend — a multi-tenant platform based on RuoYi-Vue-Plus 5.6.1, positioned as a **User Profiling + AI Assistant dual-engine** system (the former data collection feature has been demoted to a built-in demo).

- Spring Boot 3.5 / Java 21 / PostgreSQL 17 / MyBatis-Plus / Sa-Token (JWT) / Redisson / Undertow
- Framework base package: `org.dromara`; in-house business package: `com.smartdock`
- Local development port: **8090** (8080/80 are reserved for other sessions and must not be taken)

## Build & Run

- **Package (skipping tests)**: Use `.workshop/tmp/package-backend.ps1` (bundles a local Maven repository + JDK 21 internally; mvn 3.6.1 on the system PATH is too old — do not use it directly)
- **Run**: `.workshop/tmp/start-backend-8090.ps1` (demo database + snapshot Redis override + `-Duser.timezone=GMT+8`; see `.workshop/` for connection parameters, never commit them to git)
- **Entry point**: `ruoyi-admin` → `org.dromara.DromaraApplication`; artifact: `ruoyi-admin/target/ruoyi-admin.jar`
- **Active profile**: `dev` (Maven profiles: local/dev/prod, injected via `@profiles.active@`)
- ⚠️ **The JAR file gets locked by a running backend — always stop the process before packaging**
- ⚠️ Do not use `-pl` to skip modules in a full package build (has a history of failures); single-module compilation is fine

## Testing

- JUnit 5, filtered by `@Tag("local"/"dev"/"prod")`; **skipTests=true by default — pass `-DskipTests=false -Dsurefire.groups=local` to run tests**
- Tests are split across `ruoyi-admin/src/test/java/org/dromara/` (system/assistant/guards) and `ruoyi-modules/ruoyi-profile-engine/src/test/java/com/smartdock/` (profiling/analytics pure functions)
- Current baseline: the full local group is all green (refer to the latest closure record for exact counts; do not cite outdated numbers) — new features must be accompanied by `@Tag("local")` pure-function unit tests (follow `AnalyticsSessionizerTest`)
- ⚠️ Pure unit tests cannot use Spring-coupled `JsonUtils` (static initialization fails); instantiate Jackson `ObjectMapper` directly
- ⚠️ Use the default Maven repository for cross-validation; a `-Dmaven.repo.local` path with spaces causes Surefire's `-javaagent` startup to fail
- ⚠️ `MapstructUtils.CONVERTER` is a one-time static final binding; when plain Mockito stubbing has no effect, retrieve the already-bound mock via reflection and stub it

## Module Architecture

```
ruoyi-admin/          # Spring Boot entry point (DromaraApplication), assembles all modules
ruoyi-common/         # 24 infrastructure submodules (core/mybatis/redis/satoken/security/tenant/web/
                      #   encrypt/sensitive/translation/excel/oss/sms/mail/social/idempotent/
                      #   ratelimiter/job/log/sse/websocket/json/doc/bom)
ruoyi-modules/        # Business modules:
  ruoyi-system          # System management (users/roles/menus/tenants/dictionaries...)
  ruoyi-profile-engine  # ★ Profile Engine + Behavioral Analytics Center (com.smartdock.profile + com.smartdock.analytics)
  ruoyi-assistant       # AI Assistant (AgentScope owns main chain; Spring AI handles background jobs only)
  ruoyi-assistant-spi   # Assistant extension interfaces
  (collection-demo-mod) # Multi-task collection demo (task/todo/audit minimal loop); module dir name contains internal codename, locate by filename search
  ruoyi-ai-billing      # AI metering & billing
  ruoyi-file-security   # File security review
  ruoyi-risk            # Risk behavior
  ruoyi-job             # SnailJob scheduled jobs
script/sql/           # baseline/ (full baseline) + migration/ (incremental, ordered by date prefix)
```

## Key Architecture Patterns

- **Auth**: Sa-Token + JWT; use `LoginHelper` statically to fetch the current user; login ID format: `userType:userId` (e.g., `"00:1"`)
- **Layering**: `controller/` + `domain/{bo,vo,dto}/` + `mapper/` + `service/{impl}/`; Entities extend `BaseEntity`; Mappers extend `BaseMapperPlus<T>`
- **Object mapping**: MapStruct-Plus (generated at compile time under `target/generated-sources/annotations/`)
- **Pagination**: `BaseMapperPlus.selectPageList(PageQuery)` → `TableDataInfo<T>`
- **Multi-tenancy**: MyBatis-Plus tenant plugin filters by `tenant_id`; use `TenantHelper` for cross-tenant operations (⚠️ `dynamic` clears the super-admin dynamic tenant switch state — save and restore it)
- **DI**: `@RequiredArgsConstructor` + `private final` (`@Autowired` is forbidden)
- **Responses**: Always `R<T>` (200 = success); `ServiceException` is translated by the global exception handler into **HTTP 200 + R.fail(code)** — clients must inspect body.code rather than relying solely on res.ok
- **Rate limiting**: `@RateLimiter` (distributed, ruoyi-common-ratelimiter); **Idempotency**: `@RepeatSubmit` (duplicate POSTs to the same endpoint within 5s are rejected; sleep ≥ 7s during verification)
- **Container**: Undertow; **Time zone**: fixed at GMT+8

## Profile Engine (`ruoyi-profile-engine`) — Core Module of This Repository

`com.smartdock.profile` (profiling) + `com.smartdock.analytics` (analytics), forming the end-to-end pipeline: "arbitrary business ingestion protocol → modeling / segmentation / review → traffic analytics".

### Subdomains

- **event/** — Event publishing implementation: schema validation (**unregistered events are always allowed through**; only required fields and types are validated) → identity resolution → `insertIgnore` idempotent write → subject registry upsert; independent transaction per record (REQUIRES_NEW, so a single malformed record does not fail the entire batch)
- **identity/** — Identity graph: `resolveAndLink` anonymous ↔ authenticated merging; switching accounts in a shared browser **must never transfer another user's identity**
- **engine/** — Scoring engine, dimension SPI, recalculation triggers (coalesced and debounced by business source), model snapshot chain (`prev_snapshot_id`)
- **model/ + operator/** — Model JSON configuration, binning/scoring operators
- **protocol/ + schema/** — Ingestion protocol manifest, Schema registry
- **segment/ + review/** — Segmentation (rule-based + static lists, member snapshots), low-score review (deduplicated to avoid repeated alerts)
- **analytics/** — Session reconstruction (explicit sessionId first / 30-minute timeout split / implicit key anchored to the first event), daily rollups, funnel / retention / custom analytics, CSV backfill

### Hard Rules for This Module (Earned from Cascading Bugs)

1. **Mappers must reside in a package ending with `.mapper`** — placing them elsewhere silently skips registration (MapperScan matches by package name)
2. **jsonb writes**: Custom SQL must explicitly include `::jsonb`; when JSON columns come back as strings, normalize them at the API layer
3. **MyBatis annotations**: Inside `<script>`, write `<` as `&lt;`; in non-script annotations, use the literal `<`
4. **Handwritten SQL throwing "column does not exist" due to tenant plugin injection**: Add `@InterceptorIgnore(tenantLine="true")` and include the `tenant_id` condition explicitly in the SQL (refer to `AnalyticsSessionMapper`)
5. **eventUid idempotency**: Duplicate `(tenant, source, event_uid)` returns false without throwing an exception; the ledger is append-only
6. **Session reconstruction lock + transaction**: The lock must wrap the transaction commit boundary (TransactionTemplate inside the lock), otherwise concurrent reconstructions collide on unique keys; shift the read window back by 30 minutes
7. **Auto-aggregation uses a 2s debounce**: Sleep ≥ 5s after writing events before verifying
8. `com.smartdock` scanning must be registered in three configuration places (bootstrap class / component scan / yarn — treat existing configuration as authoritative; do not delete)
9. PG `GROUP BY` aliases are case-sensitive: write `GROUP BY 1,2` instead of `GROUP BY dayOffset`

## Configuration Notes

- Port 8090; PostgreSQL 17; demo database and Redis connection parameters reside exclusively in `.workshop/` (gitignored)
- SQL monitoring: P6Spy; API documentation: `/api-docs`; SSE: `/resource/sse`
- Snowflake IDs (`ASSIGN_ID`); soft delete via `del_flag`; audit fields are auto-populated (createDept/createBy/createTime/updateBy/updateTime) — do not set them manually

## Frontend Companion Project

The frontend lives at `../frontend` (Vue 3 + Vite + Element Plus + TS). Whenever you modify backend endpoints, **you must inspect and sync the frontend**:

| Backend | Frontend |
|---------|----------|
| `ruoyi-profile-engine/.../query/*Controller` | `../frontend/src/api/**/core/{profile,analytics}.ts` |
| Data collection demo module `.../controller/` | `../frontend/src/api/**/core/task.ts` |
| BO/VO field changes | Form rules / table columns / TS interfaces in the corresponding page under `../frontend/src/views/**` |
| New permission string | `sys_menu` perms + frontend `v-hasPermi` (must be three-segment format) |

## Code Style

- Java 21; constructor injection via `@RequiredArgsConstructor` + `private final`
- Always return `R<T>`: `R.ok()` / `R.fail()` / `R.warn()`
- Use Jackson (ruoyi-common-json) for all new code; do not use Fastjson
- Comment style: Chinese Javadoc explaining "why" rather than "what"

## Coding Red Lines (2026-11-17, Silent-Failure Bugs Only)

Filtered empirically rule-by-rule from 56 p3c rules and the manual; formatting and naming rules are excluded across the board (already governed by the 2026-11-13 naming decision).

- **Always write `@Transactional` as `rollbackFor = Exception.class`**: By default it rolls back only on `RuntimeException`, so checked exceptions will **commit partial data**. All 112 existing occurrences include it (verified 2026-11-22: 109 imported + 3 package-qualified); do not make exceptions in new code.
- **Forbid `Executors.new*`** (except `newScheduledThreadPool` / `newSingleThreadScheduledExecutor`): Thread pools must use `ThreadPoolExecutor` with explicit parameters + a **named ThreadFactory**; under task backlog, unbounded queues enqueue indefinitely instead of rejecting, filling thread dumps with `pool-1-thread-N`. Currently 0 violations exist (Batch 11, 2026-11-22: the single former `AssistantAttachmentService.PARSE_EXECUTOR` was rewritten equivalently to `ThreadPoolExecutor(1, 1, 0L, MILLISECONDS, LinkedBlockingQueue, threadFactory)` with unchanged behavior; 4 additional usages belong to the two exempted scheduled factories). JDK 21 virtual thread factories `newVirtualThreadPerTaskExecutor` / `newThreadPerTaskExecutor` are likewise forbidden — amend this rule first if you need them.
- **Forbid `new BigDecimal(double)`**: Binary floating-point representation errors can throw off financial reconciliation by a cent; use `new BigDecimal(String)` or `BigDecimal.valueOf`.
- **Do not mutate the iterated collection inside a foreach loop**: Use `removeIf` to remove elements, or copy via `new ArrayList<>(src)` before modifying; otherwise a runtime CME will occur.
- **Do not call `variable.equals("literal")` on nullable variables**: Invert it as `"literal".equals(variable)`. **This rule is not enforced as an automated gate** (Batch 11 decision Q3=1, 2026-11-22): the initial report of "3 existing occurrences to clean up" was a false positive — `TenantHelper:200` is preceded by a `isNotBlank` guard, `AiBillingService:283` comes from `substring`, and `SvgXssScanner:68` is the return value of `toLowerCase`, none of which can be null; since text scanning cannot distinguish "potentially null" from "guaranteed non-null", this remains a code-review guideline.
- **Never use `SimpleDateFormat` as a shared static field**: Its internal Calendar is not thread-safe and corrupts dates across concurrent threads; prefer `DateTimeFormatter` in new code (currently 0 static fields and 8 local new instances, kept as-is: 3 imported usages in `DateUtils:133/146`, `AiUsageController:166`, and 5 fully-qualified `java.text.` usages in `AiCreditController:219`, `AssistantActionService:222`, `AnalyticsService:1513/1952/1955`).

Of the 6 rules above, **rules 1 / 2 / 3 / 4 / 6 are enforced as failing tests starting from Batch 11 (2026-11-22)**: `org.dromara.test.arch.CodeRedlineTest` (`@Tag("local")`, run alongside the full local group), with zero tolerance, no allowlist, and no baseline — violations fail immediately and report to `file:line`. The scan scope covers only `src/main/java` (creating temporary thread pools in test code is valid). **False negatives covered by code review**: `new BigDecimal(variable)` (text scanning cannot tell when a variable is a double), mutating a collection inside a `for (x : service.getList())` body (receiver cannot be traced), and thread pool constructor arguments (the gate only checks whether shortcut factory methods were used — `new ThreadPoolExecutor(1, 1, 0L, MS, queue)` without a named factory still passes, falling short of the "explicit parameters + named ThreadFactory" requirement above). **Known false positives**: mutating a collection inside a lambda or async task within a foreach body (actually executed later), or a local variable shadowing the iterated collection's name — if the gate triggers, check for these two cases first; the gate has no suppression comment, so rewrite the code if matched. The matcher includes a permanent self-test (invalid samples must fail, valid samples must pass), so breaking a regex immediately turns the build red.

## Package Hygiene & Layering Gates (Enforced Since 2026-11-17)

Six rules run inside unit tests of `ruoyi-admin` (`org.dromara.test.arch.*`, `@Tag("local")`; `PackageMigrationGuardTest` defaults to `@Tag("dev")`, add `-Dsurefire.groups=local,dev` to run all gates), **with the red line of "decrease only, never increase"**:

1. **New code goes exclusively into `com.smartdock.<domain>.<layer>`**; `com.smartdock.assistant.legacy` is legacy (renamed wholesale from the old root in Batch 2 on 2026-11-19; the old root is cleared — see git log for rename history), **modifications only, no new files allowed** (**Batch 9 cleared the entire tree to 0 files, and revival is forbidden** — the historical baseline section `legacyOrgAssistantFiles` was removed upon clearance; regression is prevented by the `PackageMigrationGuardTest.batch9LegacyTreeMustBeAbsentFromClasspath` whole-tree absence guard + `PackageHygieneTest` dual-tree 0-file assertion).
2. **No inline fully-qualified class names**: Source lines must not contain full package prefixes `org.dromara.` / `com.smartdock.` / `java.util.` (imports, comments, and string literals are excluded). Switch to imports; when no alternative exists, append `// arch-ignore-fqn` at the end of the line with an explanation.
3. **Controllers handle only permissions / parameters / tenant / response wrapping**: Extract to a Service once a method exceeds 40 lines; Controllers must not directly inject `*Mapper`, nor borrow `*Service` from outside the assistant module (ArchUnit checks bytecode — fields, return types, parameters, and calls all count).
4. **Endpoint outputs must not return `R<Map<String, Object>>`** (including wrapped in a List): Define strongly-typed `*Vo` classes; contracts are frozen, and field changes count as breaking changes.
5. **domain must not import upper layers** (Batch 1 Rule 7, zero tolerance): The domain package under `com.smartdock.*` must not import service / controller / infrastructure / mapper — converge cross-layer calls via `domain/gateway` interfaces and `infrastructure` implementations; foundation modules (`org.dromara.common`, etc.) do not count as upper layers.
6. **New-root service dependencies on legacy may only decrease** (Batch 1 Rule 8, cleared to zero on 2026-11-17; **inline** fully-qualified names in code lines are tracked likewise since Batch 3): Importing or inlining `com.smartdock.assistant.legacy.*` in the service package of `com.smartdock.*` fails immediately (inline usages are limited strictly to existing Batch 3 debt explicitly exempted in `PackageHygieneTest#RULE8_INLINE_ALLOWED`, tracked with exact counts and failing on both increase and stale decrease); the old root `org.dromara.assistant` was eliminated via wholesale rename in Batch 2, guarded against regression by zero-source assertions (`PackageHygieneTest` four-path count on the old root) + classpath guard (`PackageMigrationGuardTest`); all legacy dependencies must be funneled into infrastructure through gateways.

Existing violations are frozen in `backend/ruoyi-admin/src/test/resources/arch-baseline.json`. **Delete a line whenever you fix a violation** (stale entries fail the build to prevent list rot); adding new lines to the list is forbidden.

```bash
# Run gates (five test classes: coding redlines + package hygiene + layering + permission segments + rename guard; the last carries the dev tag, so include both groups)
mvn -P local -DskipTests=false -pl ruoyi-admin -am test \
  -Dtest=CodeRedlineTest,PackageHygieneTest,LayeringTest,PermSegmentGuardTest,PackageMigrationGuardTest \
  -Dsurefire.groups=local,dev -DfailIfNoTests=false -Dsurefire.failIfNoSpecifiedTests=false
# Refresh the entire baseline after a migration/cleanup (freezes all current violations — use with caution)
ARCH_BASELINE_UPDATE=1 mvn -P local -DskipTests=false -pl ruoyi-admin -am test -Dtest=PackageHygieneTest,LayeringTest
```

### Four-Layer Placement (Where New Code Goes)

| What Goes Here | Package | Allowed Imports |
|---|---|---|
| Entrypoints / permissions / response wrapping | `controller/` | service, `domain/bo`, `domain/vo` |
| Use-case orchestration | `service/` | `domain/*`, gateway interfaces, mapper (owned tables only) |
| Entities / value objects | `domain/model/` | Must not import service, controller, infrastructure (MyBatis annotations allowed) |
| Interface menu | `domain/gateway/` | Only domain types + framework types required by port contracts (e.g., `Flux` / `AguiEvent`; must not touch this module's service/mapper/legacy) |
| Menu implementation | `infrastructure/` | gateway interfaces, legacy, third-party clients |
| Table access | `mapper/` | MyBatis-Plus |

### When to Create a Gateway

- **Create**: Cross-module calls, streaming / persistent connections, external services (implementations subject to change)
- **Do not create**: Single-table CRUD on owned tables (`BaseMapper` is already an abstraction), internal methods with only a single implementation

### Engine Core (Frozen — Not Migrated by Business Line)

`core`(54) / `tools`(12) / `automation`(14) constitute the assistant engine; business-layer controller/service/mapper/bo/vo classes are evacuated incrementally on touch. Whether to move the engine packages will be decided separately in Batch 9; for the old-root rename, see Decision Board 12D (Batch 2).

### Read-Only Reference Repositories

Structural reference repositories live under `D:\Git\git-github\java-study` (local read-only). License tiers: Apache-2.0 / MIT (ArchUnit, cargotracker, dddsample, etc.) may be used for design inspiration; COLA (LGPL-2.1) and halo (GPL-3.0) are for structural reading only — **transcribing code is strictly prohibited**; JavaNote has no LICENSE — read for concepts only, no transcription. See `docs/agents/external-code-references.md` for the full inventory.

## Security Rules

- New endpoints must carry `@SaCheckPermission` (only endpoints genuinely requiring anonymous allowlisting may use `@SaIgnore` + service-layer self-checks + `@RateLimiter`; built-in framework anonymous endpoints cover only login/captcha/SSE close, etc., and business modules currently expose no anonymous endpoints)
- Permission strings **must be three-segment** (`analytics:center:query`); two-segment strings do not match the super-admin wildcard `*:*:*`
- Never log tokens / passwords / plaintext IPs
- Never trust client-supplied `createBy`/`updateBy`/`tenantId` — the framework populates them automatically
- Tenant isolation is a hard boundary: never merge data across tenants
- **Fetching user-owned resources by ID requires secondary ownership verification**: `@SaCheckPermission` checks only "whether you can call this endpoint", not "whether this record belongs to you"; after reading, verify `tenantId` + `userId` (precedents: `AssistantMemoryService#edit`, `RunLedgerService#ensureConversation`), otherwise changing the ID exposes someone else's data.
- **Mask sensitive data at the presentation layer too**: Annotate phone numbers / emails / ID numbers with `@Sensitive` (template: `SysUserVo:64,70`); **storage encryption ≠ presentation masking**.

## Database Rules

- Use Snowflake IDs `ASSIGN_ID` (auto-increment is forbidden); use soft delete `del_flag` on business tables (physical delete is forbidden)
- New tables must include `tenant_id` (unless listed in `tenant.excludes`)
- **DDL changes must be persisted**: Update the corresponding file in `script/sql/baseline/` + add an idempotent (re-runnable) migration in `script/sql/migration/`
- Batch and cap large-table operations (refer to `ProfileRetentionJob`: 10,000 rows per batch, capped at 100 rounds)
- **Uniqueness must be enforced by a DB unique index** — never "query-then-insert": concurrency will inevitably produce dirty data (canonical example: `uk_profile_event_uid` = `(tenant_id, source, event_uid)`).
- **Foreign keys and cascades are forbidden**: Handle associations in the application layer (0 foreign keys exist in the current DB — keep it that way); foreign keys block soft deletes, batched cleanup, and per-tenant database provisioning.
- **Always bind SQL parameters with `#{}`**: `${}` is allowed only for MyBatis-Plus-generated `${ew.xxx}` (all 3 existing occurrences are framework-injected); any `${}` in handwritten SQL is an injection surface.

## Menu & Navigation (Q9-1, 2026-12-16)

The `sys_menu` navigation structure has only three node types: `M` directory (expandable, may contain children), `C` page (clickable route), and `L` text divider (renders a single-line heading, non-clickable and non-expandable); `F` is a button permission point and is excluded from navigation structure checks. Gate: `org.dromara.test.system.SysMenuStructureTest` (`@Tag("local")`) scans the actual final state of `baseline/02_reference.sql` + `baseline/04_role_menu.sql` (and performs a row-by-row sync check comparing migration scripts against the baseline); any menu change must keep this gate green.

**R1–R3 Hard Rules**

- **R1 No mixed types under the same parent**: Under the same `parent_id`, `M` must not coexist with `C`/`L`; `L` may share a parent only with `C` (or stand as a group of text dividers), `M` may hold only directories/pages, and `F` may attach to either pages or directories (not counted as a navigation type).
- **R2 True `L` node contract**: `menu_type='L'` must be a real `L` row in the database (frontend `permission.ts` strips rewritten routes on `L`, and `SidebarItem.vue` renders it as a text heading), with fields fixed to `path='#'`, `component=NULL`, `query_param=NULL`, `perms=''`, `visible='0'`, `status='0'`, `module_key='core'`, `icon='#'`, and **must not have child nodes**. Grant `L` only to roles that have at least 1 visible page in that group (derived from page grants, never hardcoded by role name); roles without pages in the group do not receive `L`, preventing orphaned empty headings in the sidebar. Legacy `12071`/`12072` (`M` + `path='#'` group headings) retain temporary frontend compatibility — do not create new ones.
- **R3 Clickable depth ≤ 2**: From the sidebar root to a visible `C` page, count only true `M` directory levels (`L` and legacy `path='#'` text groups do not occupy a level); pages exceeding 2 levels of `M` (e.g., formerly Risk Control Center 9080 → Risk Control Configuration 11910(M) → Page) must be flattened and must not be bypassed via frontend tweaks. Tree building in `getRouters` requires pages to hold parent and ancestor grants; after moving or retyping nodes, backfill the ancestor chain by deriving upward from each role's existing pages.

**Five Gates (Full Dataset, Including Hidden Nodes)**

- **G1**: `order_num` must not repeat under the same parent node (across all types, including hidden nodes and `F`); reserve numbers by segment uniformly after creating or moving items.
- **G2**: No `M` directory without children may exist (hidden directories are checked as well; delete empty hidden directories directly from `sys_role_menu` + `sys_menu`).
- **G3**: Sibling types under the same parent must not mix (`M` does not share a parent with `C`/`L`; `L` shares a parent only with `C`) and every `L` row's fields must conform to R2.
- **G4**: Clickable depth to any visible `C` page via `M` directories must be ≤ 2.
- **G5**: Hidden pages (with `visible='1'` on `C`) must specify their entry point `入口菜单=<menu_id>` in `remark`, and that entry menu must exist, be `C`/`M`, be visible, be normal, and not be itself; genuinely UI-less hidden pages must be registered in test constant `TRUE_HIDDEN_PAGES` with their direct URL and TODO recorded in `remark` — blank remarks are not permitted.

**Order ranges under System (1)**: Direct pages occupy `1..9`; "Back-Office Management" is `L=10`, with pages under it in `11..19`; "Operations Monitoring" is `L=20`, with pages in `21..28`; "Support & Feedback" is `L=30`, with pages in `31..33`. Moving pages across groups must be reviewed together with role grants.
**Hidden page entry comment format**: in `remark`, write `入口菜单=<menu_id>` (literal token matched by `SysMenuStructureTest`, meaning "entry menu"; optionally with a plain-language description, e.g., `入口菜单=101 (Role Management → Assign Users)`); when modifying menus, synchronize `baseline/02_reference.sql` (within the Q3_Q9_MENU_START marker block) with the corresponding section in the new/existing `migration/*.sql` — the DML on both sides must match, as `SysMenuStructureTest` splits the baseline into its pre-migration state, applies the migrations, and compares field by field.

## API Design

- Existing conventions: GET for queries / POST for writes; DELETE exists as legacy usage in the collection demo module — new endpoints should follow the existing style; check for same-path conflicts before changing HTTP verbs
- Pagination: `PageQuery` in → `TableDataInfo<T>` out; use FastExcel (ruoyi-common-excel) for exports
- **Pagination must be capped**: `PageQuery.DEFAULT_PAGE_SIZE = Integer.MAX_VALUE` (`PageQuery.java:74`) — not passing `pageSize` is equivalent to querying the entire table; all new endpoints must use `Math.min(…, 100)` (see `AssistantActionController:65`, `ProfileQueryService:157`).
