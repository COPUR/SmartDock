[中文](AGENTS.md) | **English** | [Türkçe](AGENTS.tr.md)

# AGENTS.md

This document governs how AI coding agents work in the smart-dock project, aiming to reduce common AI coding mistakes. Its design draws extensively from the file of the same name in the internal parent repository (the parent repository's location and read-only usage rules are recorded solely in `.workshop/` internal materials—never commit them to git, and never alter a single character), adapted for the open-source edition's positioning. Project-specific rules may be added here over time.
Trade-off note: These rules favor caution and verifiability over raw speed. For very small, simple tasks, streamline the workflow pragmatically.

## Startup Checklist (Mandatory Before Any New Session / Model Switch)

1. Read this file AGENTS.md; also read `backend/AGENTS.md` before modifying the backend, and `frontend/AGENTS.md` before modifying the frontend
2. Read the set of plans in `.workshop/plans/` with the latest embedded filename date (read all files if multiple exist for the same date; use `ls -t .workshop/plans/ | head` to assist in locating them); the authoritative Phase 2 plan is `phase2-development-plan.html`
3. Align with the latest anchor via `git log --oneline -10`—completion status is strictly determined by git log; never infer current status from outdated documents or snapshots
4. Read the last two sections of `.workshop/logs/phase2-profile-analytics.md` (what was done recently / next steps)
5. Use grep to verify that the methods / files to be modified in the current phase actually exist
6. If this is a new requirement or new batch: confirm that the **sign-off HTML has been produced and passed self-check** (see §6 Prerequisite Iron Rules and Three Content Gates for criteria)—**no sign-off page, no work**; if the sign-off page has not been produced yet, produce it first
7. Report: "Finished reading X, ready to do Y, confirmed Z exists"

---

## Workspace Directory Structure

```
D:\Git\git-gitee\smart-dock\   # Monorepo: frontend + backend (open source)
├── backend/                  # Backend (Spring Boot 3.5 + Java 21 + PostgreSQL 18, RuoYi-Vue-Plus 5.6.1 base)
│   └── AGENTS.md             # Detailed backend rules <- must read before changing backend
├── frontend/                 # Frontend (Vue 3 + Vite + Element Plus + TypeScript, Node>=20.19)
│   └── AGENTS.md             # Detailed frontend rules <- must read before changing frontend
├── .workshop/                # Session workspace (fully gitignored; internal materials never enter git)
│   ├── plans/                #   Plan HTML/MD, decision boards, acceptance prompts, design docs
│   ├── logs/                 #   Human-readable work logs (what/why/how verified)
│   ├── tmp/                  #   Temporary scripts/projects/logs — delete this directory to clean all
│   ├── scripts/              #   Persistent ops scripts (start/stop/package/reset)
│   ├── evidence/  shots/     #   Evidence screenshots / demo data seeds
│   └── BLUEPRINT.md / BOOT_PROMPT.md / HANDOFF_PROMPT.md ...  # Historical workshop docs
├── docs/                     # Public documentation (README suite, architecture/usage/deploy)
└── README.md
```

---

## Artifact Placement Iron Rules (Explicit User Requirement — Violations Require Rework)

**All agent artifacts must be placed exclusively in dedicated subdirectories under `.workshop/` in this repository; scattering files elsewhere is strictly prohibited.**

| Artifact Type | Canonical Path | Notes |
|---------|---------|------|
| Plan HTML / Plan MD / Sign-off pages / Acceptance prompts / Design docs / Decision records | `.workshop/plans/` | gitignored, do not commit |
| Plain-language work log | `.workshop/logs/` | Must append at every batch closeout |
| Temporary scripts, scratch projects (node/playwright, etc.), command logs, verification outputs | `.workshop/tmp/` | Include date + purpose in names; delete immediately after use |
| Permanent ops scripts (start-stop/packaging/reset) | `.workshop/scripts/` | |
| Evidence screenshots, reconciliation snapshots | `.workshop/evidence/` | |
| Demo data seeds | `.workshop/shots/` | |
| Session visualization HTML (sign-off pages / before-and-after comparisons) | **Write ONLY to** `.workshop/plans/` (single source of truth) | Do not write to the session visualization directory / home directory / anywhere on the C: drive; to preview, use `file://` to open the in-repo file (rule updated by user on 2026-11-19, abolishing "dual-write") |
| Playwright `take_screenshot` default output | `frontend/.playwright-mcp/` | gitignored, do not commit |

### Prohibited Actions

- ❌ Writing to system `/tmp` (including `C:\Users\<user>\AppData\Local\Temp`), the home directory, other drive roots, or any location outside the repository—**including the ZCode session visualization directory `C:\Users\<user>\.zcode\cli\artifacts\…`** (although provided by the host, it is not an artifact directory of this repository; never write HTML into it; added on 2026-11-19 after explicit user callout)
- ❌ Dumping artifacts flat in the repository root or `.workshop/` root—when no corresponding directory exists for a new artifact type, **create a dedicated subdirectory** under `.workshop/`
- ❌ Committing `.workshop/` internal materials to git
- ❌ Writing sign-off pages / before-and-after comparison pages into the session visualization directory or home directory (only `.workshop/plans/` is recognized; links provided to the user must always use in-repo paths)
- ❌ Writing intranet IPs, passwords, or real personal/company/school names or email addresses into any git-tracked file (including this file)

### External Visibility (Added 2026-11-02)

- **Keep `.workshop/` completely gitignored, with zero exceptions for "pushing only a subset."** Leaks cannot simply be deleted in git: `git rm` only deletes from the working tree while `git log -S` can still dig them up (example in this repo: intranet IP in `docs/decisions/20261027-style-direction-board.html`—content scrubbed, history remains). True deletion requires `filter-repo` + force push, whose cost far outweighs the benefit.
- **To communicate "what's next / what we explicitly won't do" → edit only the single page `docs/roadmap.md`**, using text badges for status (Completed / In Progress / Queued / Under Discussion / Explicitly Out of Scope). Do not push raw unfinished plan files.
- **To communicate "why it is designed this way" → edit only `docs/design-decisions.md`** (organized by topic, not chronologically).
- **Archiving curated decision boards**: Only when a conclusion holds long-term reference value should it be sanitized and placed into `docs/decisions/`, adding an index line in `docs/decisions/README.md`. Sanitization = stripping intranet addresses, local machine paths, internal codenames (including names carried over from legacy systems), and internal collaboration context.
- **Permitted content**: Real code identifiers (runnable table names / agentId / config keys) are not internal codenames; starting from Batch 9 (2026-11-21), dcs has been eliminated across all six layers, and new code must never use the dcs prefix—for intentionally retained exceptions, see the data-plane allowlist under "Code Placement and Structural Gates."
- **Mandatory at every batch closeout**: Refresh `docs/roadmap.md` (status changes ≤5 lines).

---

## Before Starting Any Work: Must Read First

1. **Business positioning** → `README.md` (User Profiling + AI Assistant dual engines; multi-task collection serves only as a built-in demo)
2. **Current phase plan** → latest set in `.workshop/plans/` (Phase 2 authoritative plan: `phase2-development-plan.html`)
3. **Backend changes** → `backend/AGENTS.md`
4. **Frontend changes** → `frontend/AGENTS.md`
5. **Commands / environment / verification criteria** → `.workshop/plans/acceptance-prompt-*.md` (includes the five-tool fallback kit and service start/stop; sensitive info such as connection strings stays strictly inside .workshop and never enters git)

---

## Project Overview

**SmartDock** — Open-source adaptation of an internal data collection system, built on RuoYi-Vue-Plus 5.6.1.
Positioning: A general-purpose platform powered by **User Profiling + AI Assistant dual engines**; the original multi-level task forwarding and collection capability is retained solely as a built-in demo.

Core subsystems:
- **Profiling Engine** (in `ruoyi-profile-engine`, `com.smartdock.profile`): Universal Event Protocol v1 → Identity Graph → Scoring Models / RFM / Segmentation / Low-Score Review, with a traceable snapshot chain
- **Behavioral Analytics Center** (`com.smartdock.analytics`): Session reconstruction, daily aggregation, traffic/page/funnel/retention/custom analytics, CSV backfill (public ingestion endpoints and SDK for external websites were removed on 2026-10-23)
- **AI Assistant** (`ruoyi-assistant` + `ruoyi-assistant-spi`): AgentScope handles the primary chain; Spring AI handles background tasks only
- **Multi-Task Collection Demo** (built-in demo module): Retains a minimal closed loop of tasks, to-dos, and auditing

Tech stack: Spring Boot 3.5 / Java 21 / PostgreSQL 18 / MyBatis-Plus / Sa-Token / Redisson + Vue 3 / Vite / Element Plus / Pinia / TypeScript.

## SmartDock Domain Concepts Quick Reference (Preventing Repeat Mistakes in New Sessions)

> Review this before modifying profiling, analytics, or collection. Wrong definitions mean all statistical numbers will be wrong.

| Concept | One-Line Definition |
|------|-----------|
| Event Envelope | `ProfileEventBo`: eventName/eventUid/subject/session/context/properties; all business event ingestion goes exclusively through the `ProfileEventPublisher` facade |
| eventUid Idempotency | Duplicate delivery of (tenant, source, event_uid) returns false without error; in-transaction calls return true = accepted (persisted only after commit, where duplicates are also evaluated), use `publishBatchDetailed` for exact reconciliation; event ledger is append-only and can be backfilled via replay |
| Identity Graph | Anonymous ID ↔ authenticated subject merged via `resolveAndLink`; switching accounts on a shared browser only rebinds the anonymous link and **never hijacks the other user's identity**; analytics prioritizes the authenticated user |
| Session Definition | Explicit sessionId takes precedence, otherwise split after 30 minutes of inactivity; implicit session keys **anchor to the first event**; new visitor = first session from that source; bounce = single-page session (sessions with search are not bounces; page_leave does not count as "continuing") |
| Scoring Model | Metrics → binning → weights → tiers, configured as a complete JSON payload; every calculation produces a snapshot, with `prev_snapshot_id` linking the trend chain; RFM is merely a built-in preset |
| Segmentation | Two types: rule-based segments (condition tree + preview) and static lists (CSV / line-by-line); membership snapshots are traceable |
| Low-Score Review | Scores below threshold enter the queue; once confirmed or dismissed, no repeat alerts unless the score drops further |
| Data Ingestion | External website integration (public ingestion endpoint / SDK / siteKey) was removed on 2026-10-23; only two paths bring data into the system: business systems via `ProfileEventPublisher`, and offline data via CSV backfill |
| Auto-Aggregation | Event write → 2s debounce → session reconstruction (lock + transaction, read window shifted back 30 minutes) → daily aggregation |
| Demo Baseline | Internal collaboration story baseline (effective from Slice E of the single-source refactoring on 2026-10-28; legacy six visitor metrics 531/135/316/40/29.63%/2.34 are obsolete): events ~292 / users 4 / sessions 81 / single-page exit 28.4% / WAU 4 / new teammate 1 first-week activation 100% / two-step onboarding 100%—**restore to these numbers after testing** (active self-monitoring causes minor natural drift; within ±10% counts as restored; seed=seed-internal-ops-demo.js, uid prefix demo-io-) |

## DDL and Deployment Criteria

Under `backend/script/sql/`:
- `baseline/01..07_*.sql` — Full baseline (01 schema is the authoritative structure; 07 is the analytics center)
- `migration/*.sql` — Incremental migrations (executed chronologically by filename date)

**Adding tables, columns, indexes, triggers, or views requires updating DDL in sync**: update the corresponding baseline file + create a new migration file (idempotent: IF NOT EXISTS / ON CONFLICT), otherwise fresh environment deployments will fail.

## Historical Completion Statement

The completion status of any historical phase **is strictly governed by `git log` and the `.workshop/` archives**; this file does not maintain a historical inventory. Never infer current status from outdated documents or snapshots.

---

## Cross-Repository (Frontend & Backend) Collaboration Rules

Whenever any of the following apply, **both frontend and backend must be updated together**:

| Trigger Condition | Backend Changes | Frontend Changes |
|---------|---------|---------|
| New API endpoint | Controller + Service + BO/VO | Corresponding domain directory in `src/api/**` + TypeScript types |
| BO field added/removed/renamed | BO class + Validation annotations | Form model + rules |
| VO field added/removed/renamed | VO class | Table column definitions + TS interfaces |
| New permission string | `@SaCheckPermission("a:b:c")` | `sys_menu` table perms + `v-hasPermi="['a:b:c']"` |
| New menu/page | `sys_menu` SQL (sync baseline + migration) | Backend-driven dynamic routing; no manual registration needed |
| New table/column | Entity + Mapper + DDL persistence | — |

### Key Backend-to-Frontend Path Mapping

| Backend | Frontend |
|------|------|
| `analytics/query/AnalyticsController.java` | `profile/analytics.vue` + `core/analytics.ts` |
| `profile/query/ProfileQueryController / ProfileDimensionController` | `profile/{index,studio,detail}.vue` + `core/profile.ts` |
| `profile/query/ProfileScoreModelController` | `profile/rfm.vue` |
| `profile/query/ProfileSegmentController` | `profile/segments.vue` |
| `profile/query/ProfileReviewController` | `profile/review/ReviewPanel.vue` |
| `profile/protocol/ProfileProtocol|SchemaController` | "Protocol & Schema" tab on the Profiling Management page (`profile/ops/AdminPane.vue`) |
| Collection demo task Controller (inside demo module) | `mission/todo` page + `core/task.ts` |

---

## Cross-Stack General Architectural Constraints

1. **Use Snowflake IDs** — `ASSIGN_ID`; do not use auto-increment or UUID
2. **PostgreSQL dialect** — backticks / `LIMIT offset,n` / `GROUP_CONCAT` are prohibited; use `string_agg`
3. **Sa-Token login ID format**: `userType:userId` (e.g., `"00:1"`), parsed via `LoginHelper.getUserId()`
4. **Frontend API calls must go through `src/utils/request.ts`** — never use raw axios
5. **Frontend permissions use `v-hasPermi`** — permission strings must follow a **three-segment format** (e.g., `analytics:center:edit`); two-segment strings fail to match super-admin `*:*:*`
6. **Multi-tenancy**: Business tables include `tenant_id`; cross-tenant operations use `TenantHelper` (note that `TenantHelper.dynamic` clears the super-admin tenant-switch state, so save and restore it); when handwritten SQL triggers a "column does not exist" error due to tenant-plugin injection, add `@InterceptorIgnore(tenantLine="true")` and include the tenant filter explicitly inside the SQL
7. **Schema changes must be persisted in DDL** (see "DDL and Deployment Criteria" above)
8. **Time zone iron rule**: Backend is fixed to GMT+8 (startup flag `-Duser.timezone=GMT+8`); seed and test data must be generated using UTC+8 wall-clock time
9. **Security key iron rule (2026-11-02 key remediation; external YAML supported since 2026-12-19)**: Real encryption keys must never be written into tracked repository files (source code / classpath yml / SQL / seeds / doc examples); local machines or trusted servers may place a gitignored external YAML file (template `backend/config.example.yml`; for a fresh empty database, run `backend/script/bin/init-backend-config.sh` or Windows-native `backend/script/bin/init-backend-config.ps1` to generate it, copy it to the sibling path backend/config/smartdock.yml, and startup scripts will load it automatically), or continue using environment variables
   - Configuration items `smartdock.encrypt.ai-config-key` / `smartdock.encrypt.kb-credential-key` / `smartdock.bootstrap.token` can also be overridden by the external YAML; environment variables `SMARTDOCK_AI_CONFIG_KEY` / `SMARTDOCK_MCP_HEADERS_KEY` / `SMARTDOCK_KB_CREDENTIAL_KEY` / `SMARTDOCK_BOOTSTRAP_TOKEN` remain compatible
   - `smartdock.encrypt.ai-config-key` → protects `ai_config.api_key`, `ai_provider_access.api_key` (table names carried the `dcs_` prefix prior to Batch 9)
   - `smartdock.encrypt.mcp-headers-key` → protects `mcp_server.headers` (third-party MCP request header tokens)
   - `smartdock.encrypt.kb-credential-key` → protects `kb_connection.credential_ciphertext` (external knowledge base API Key); must be configured before setting up an external knowledge base connection; if missing while enabled knowledge base connections exist, startup is refused (`KbCredentialKeyStartupRunner`); when no enabled connections exist, startup succeeds but saving a connection is rejected
   - All three keys must be distinct and 16/24/32 printable ASCII characters long; if the AI / MCP keys are unconfigured, have invalid lengths, or still use legacy built-in keys → the service **refuses to start** (`EncryptKeyStartupRunner`)
   - In `@EncryptField`, password must only contain the placeholder `${smartdock.encrypt.*}`, resolved by the framework at runtime; handle newly added encrypted fields the same way—string literals are prohibited
   - Legacy AI / MCP ciphertexts protected by old built-in keys are automatically re-keyed at startup by `EncryptKeyMigrationRunner` (legacy keys are used solely for decryption, never encryption); migration runs via native SQL to bypass the MyBatis encryption/decryption interceptor. The external knowledge base table has no legacy built-in-key ciphertexts and does not participate in this migration
   - Rotation procedure: After changing environment variables, old AI / MCP ciphertexts are not automatically re-encrypted—you must re-save the corresponding Keys / tokens in the UI; external knowledge base connections must also have their API Key re-saved → then rotate the corresponding Keys / tokens in the provider console as well (if an old key was exposed publicly, rotation is mandatory; scrubbing git history is ineffective)

---

## Code Placement and Structural Gates (Effective 2026-11-17)

- New code goes exclusively into `com.smartdock.<domain>.<layer>`; `com.smartdock.assistant.legacy` is legacy (renamed wholesale from the old root in Batch 2 on 2026-11-19; see git log for rename history)—modifications are permitted, adding new files is prohibited
- Four layers in one line: controller acts solely as gatekeeper / service orchestrates / domain holds entities and interfaces / infrastructure holds implementations
- Create a gateway only at three types of boundaries: cross-module calls, streaming long-lived connections, and external services; do not create one for internal single-table CRUD
- Read "Package Hygiene and Layering Gates" in `backend/AGENTS.md` before changing structure; run `PackageHygieneTest` + `LayeringTest` at closeout
- **Starting from Batch 9 (2026-11-21), dcs is eliminated across all six layers, and dcs must never appear in new code**: never write `Dcs*` class names, `com.smartdock.dcs` packages, `dcs_` tables, `/dcs` paths, `dcs:` permission strings, `dcs-assistant` agentId, or `dcs.*` config keys (use three-segment permissions like `smartdock:`, and bare domain config keys like `assistant.*`). **Data-plane allowlist exceptions** (intentionally retained, neither renamed nor migrated): tables `dcs_changelog` / `dcs_mid` / `dcs_assistant_conversation_title_bak_*`, profiling source `'dcs'` (`ProfileSources.UNIFIED`, historical data not migrated), hardcoded key names `DcsAiCfgEncKey16` / `DcsMcpHeadersK16` (used by `EncryptKey*Runner` to recognize legacy keys), pre-migration legacy full names pinned in `PackageMigrationGuardTest`, historical notes in comments containing the "named ... prior to Batch 9" phrasing, and `backend/script/sql/migration/` historical migration files (uniformly rewritten in Batch 9 to use new table names and permission strings, with originals preserved in git history—ensuring "new baseline + full migration replay" remains self-consistent; existing legacy databases upgrade via 2026-11-21_b9_strip_dcs_prefix.sql). Guards: `PackageMigrationGuardTest.batch9LegacyTreeMustBeAbsentFromClasspath` (absent across entire classpath tree) + `PackageHygieneTest` (0 files across both legacy trees)
- **Frontend `.dcs-*` class names and `--dcs-*` design tokens: unchanged in this batch, deferred as a whole to the visual batch (Batch 10 sign-off Q3 on 2026-11-22)**. Documenting rationale and boundaries clearly to prevent repeat debates: 357 class occurrences across 75 files + 1,094 token occurrences across 82 files constitute a **design-system rename**, not a simple text replacement. **Measured binding surface (verified item-by-item by the boundary review seat in Batch 10; three previous false reports corrected on 2026-11-22)**:
  - **JS class selectors: 11 occurrences across 6 files**: 9 via `querySelector*` (including 3 TS generic usages `querySelectorAll<HTMLElement>(` omitted in previous counts) — `AssistantDrawer.vue:1129`, `AssistantWorkspace.vue:762`, `MsgFlow.vue:266/288/962`, `StatPanel.vue:442/461`, `TurnBlock.vue:943`, `util.ts:27`; 2 via `closest` — `ConfirmCard.vue:449`, `MsgFlow.vue:948`. **Plus 1 attribute selector** (in `TurnBlock.vue:1735`, `[data-dcs-link]`)—attribute names and class names are separate mechanisms so class renames do not affect it, though if `data-dcs-*` is cleaned up together it must be handled in the same batch.
  - **Only 1 frontend test file performs string matching on class names**: `components/Assistant/md.test.ts:153/207` (asserts `class="dcs-link"` / `class="dcs-chart"`). **It fails loudly and is not a silent landmine**—missing it during a rename guarantees a red test (Batch 10 empirical test: in `md.ts`, changing `dcs-link` to `sd-link` → 1 red, 40 green in that file).
  - **Only the JS selector half fails silently in both `vite build` and `vitest`** (Batch 10 empirical test: renaming the `HitlDock.vue` class while leaving the `util.ts:27` selector untouched → build EXIT=0, vitest 278/278 all green, yet the pending-confirmation dock area silently breaks).
  - **`tokens.test.ts` never inspects token names** (Batch 10 multi-review empirical test disproved the old claim): its check is `if (/^\d/.test(v) && !FONT_OK.has(v))`—since `var(--any-name)` does not start with a digit, it always passes. What actually pins `--dcs-` is the allow key in `tokens-baseline.json`, which matches **`.scss` file paths** (such as `src/assets/styles/dcs-ui-kit.scss|radius|0`): **renaming a `.scss` file turns red, whereas renaming token variable names does not**.
  
  When renaming in the visual batch, you must: ① first add a **"`.dcs-*` eliminated" gate (red before rename → green after rename)**, plus a 1-to-1 pairing assertion requiring that "every renamed class has its selectors updated in the same batch"—**do not write an assertion that is "green both before and after,"** as that has zero detection capability for missed renames; ② update JS selectors and screenshot scripts in the same batch; ③ execute the full "style changes require visual acceptance" suite (DOM assertions + screenshots + native image inspection + ≥2 data scales). **Until then, new code may continue using `.dcs-*` and `--dcs-*`** (note: this exemption has no automated gate backing it, so the rename surface will only grow; implement ① first before kicking off the visual batch).

---

## Data-Plane Guidelines (PG / Redis)

> This repository ships with two built-in data-plane MCP servers: `dock-pg` / `dock-redis` (server source resides in `tools/mcp/`, open-sourced with the repo).
> Connection details must only ever be written to the gitignored `.zcode/config.json`, never to any git-tracked file;
> for live environment addresses and credentials, see `.workshop/plans/acceptance-prompt-*.md` (gitignored).

**First-time setup (when not yet configured by the user, follow this exact sequence without skipping steps):**

1. Check whether `.zcode/config.json` already exists and contains `dock-pg`/`dock-redis`, and whether `tools/mcp/*/dist/` is already built. If all exist, use them directly and skip this procedure.
2. **Ask the user for connection details before taking action**—every item is required: PG host/port/database/username/password; Redis host/port/db index/password (optional). Guessing addresses or borrowing connections from other projects is prohibited.
3. Once obtained, proceed in order: if `dist/` is missing, enter the corresponding directory and run `npm install && npm run build` (Node ≥ 20.19) → write `.zcode/config.json` following the templates in both packages' READMEs (using absolute repository paths) → remind the user to restart the session for changes to take effect.
4. Smoke-test after installation: on `pg_query` run `select current_database()`, and on `redis_command` run `PING`, confirming they connect to the databases provided by the user.

**Daily usage guidelines:**

1. There is no PG on 5432 and no Redis on 6379 on the local machine; `127.0.0.1` in yml is a template default, so starting the backend requires override parameters (see the acceptance prompt iron rules).
2. Always query this repository's data plane **exclusively via `dock-pg` / `dock-redis`**; if other PG/Redis tools pointing to default databases outside this project are mounted in the session, never use them.
3. Database division of labor (local dev environment, finalized 2026-11-25): **Primary DB = `smartdock_shots`** (used for backend 8090, demos, screenshots, and acceptance; see "SmartDock Domain Concepts Quick Reference" for profiling/analytics queries and demo baselines); **Experimental DB = `smartdock_scratch`** (rebuild and destructive tests run only here). Reading or writing any database on the same instance without the `smartdock_` prefix is strictly prohibited.
4. MCP discipline: list tables first, inspect column definitions second, write SQL last; execute one statement per `pg_query` call with parameters bound via `$1/$2`; before any DDL/DML, run a SELECT with identical conditions to verify the blast radius and wait for user confirmation; row-count estimates do not count—use `count(*)` for exact counts.

**Primary database protection (signed off 2026-11-25, hardcoded to prevent repeat incidents):**

- `smartdock_shots` is the **sole primary database**: `DROP`, rebuilding, wiping, or re-initializing from baseline is strictly prohibited; schema changes must go exclusively through `backend/script/sql/migration/*.sql` incremental migrations. On 2026-11-21 (Batch 9), a "clean-slate rebuild from the new baseline" wiped all model configurations in the database—keep that lesson on record.
- Back up to `.workshop/evidence/db-backups/` (gitignored) before touching the production database: export at least the three tables `ai_config` / `ai_provider_access` / `assistant_model_setting`, or perform a full database dump whenever possible.
- On 2026-11-25, **23 model configurations (10 undeleted) + 4 provider integrations + 1 default model setting** were restored from the remote legacy database; the 4 historical snapshot databases (`smartdock_baseline_check` / `smartdock_baseline_test` / `smartdock_gate_20261023b` / `smartdock_replay_20261018`) were backed up and deleted.
- The key ciphertexts from the remote legacy database do not match the local `SMARTDOCK_AI_CONFIG_KEY`; after restoration, re-enter the 4 provider keys (DeepSeek / MiniMax / OpenCode / OpenRouter) under "AI Models & Keys → Key Management". The model configurations themselves do not need to be reconfigured.
- Never touch anything related to dcs: the two databases `dcs_mid` and `dcs_server`, as well as whitelisted tables such as `dcs_changelog` inside the production database.

---

## Branching and Commit Strategy

### Roles and Permissions

| Role | Docs / Typos / Version Numbers | Code / APIs / DB / Config |
|------|--------------------|------------------------|
| Maintainer (the user) | May commit directly to `master` | Short-lived branch + self-reviewed PR recommended; hotfixes may be pushed directly with a follow-up note |
| AI Agent (subject of this document) | May push directly only when the user explicitly says "commit to master" | Always use a short-lived branch or worktree; produce diff + verification evidence, **merging is decided by the user** |
| External Contributor | fork + PR | fork + PR (see `CONTRIBUTING.md` for workflow) |

### Hard Rules

1. `master` must always remain releasable; run `git branch --show-current` first to verify when starting a new session.
2. **AI agents must never push or merge without explicit user authorization**; remarks like "finish editing", "continue", or "take a look" do not count as authorization.
3. Cut branches from the latest `origin/master` using the naming pattern `<type>/<short-topic>` (where type is a Conventional Commits type); **delete immediately upon merging—do not keep long-lived branches**.
4. **Worktree**: One branch per task; run `git switch -c <type>/<topic>` before committing (cannot commit directly on a detached HEAD); never check out `master` inside a worktree; delete both the branch and the worktree after merging.
5. Format commit messages with **Conventional Commits** (`feat|fix|docs|chore|test|refactor|perf|ci`), split commits by logical business batch, and write a clear plain-language subject.
6. **Multi-window parallel discipline**: Only `git add` files you modified yourself; `git add -A` / `git add .` are forbidden; before pushing, self-check with `git diff --cached` that only files from the current batch are included; do not touch files currently being modified by others (such as the frontend shell index.html / layout / changelog / AI assistant components / vite config).
7. Never use `force push` and never rewrite pushed history; the jar file is locked while the backend is running, so **stop the process before packaging**.

## AI Collaboration Rules

### 1. Think Before Coding
Do not pretend to understand, and do not hide uncertainties. Write down assumptions explicitly; if unsure, ask. When a requirement has multiple interpretations, list all of them instead of quietly picking one. Proactively point out simpler approaches when they exist. Push back when pushback is warranted.

### 2. Simplicity First
Write only the minimum code needed to solve the current problem, without speculative extensions. Do not add features the user did not request; do not design abstraction layers for single-use code; if 200 lines can be rewritten in 50, go back and simplify. Self-check: Would a senior engineer look at this and call it overengineered? If yes, trim it down.

### 3. Surgical Changes
Touch only what must be modified, and clean up only issues you introduced yourself. Do not opportunistically "optimize" adjacent code, comments, or formatting; do not refactor unbroken parts; match the project's existing style. If you notice unrelated dead code, you may mention it, but do not delete it directly. Check standard: Every changed line must trace directly back to this request.

### 4. Goal-Driven Execution
Turn tasks into verifiable goals, then iterate until verification passes. "Add validation" → "Write invalid-input tests first, then make them pass"; "Fix a bug" → "Write a test reproducing the bug first, then fix it until the test passes"; for multi-step tasks, write a brief plan first: `step -> verification`. **Bug fixes must complete the red-green closed loop: reliably red before the fix (the same test fails 2 times in a row) → green under the exact same conditions after the fix → red again when reverting the fix (temporarily restore the modified file in the working tree solely to capture evidence, restore the fix immediately after running, and never include the revert in a commit)**—without this step, you cannot tell "actually fixed" apart from "this test was never testing it in the first place." For purely visual fixes or fixes where a test cannot be written, use the DOM assertions or live assertions in §5 as an equivalent "red" (running once before the fix must fail), and add them to the comparison page per the "Frontend Fix Full Workflow".

### 5. Quality Gates (mandatory before closing every batch; full version ported from parent repo QUALITY_GATES.md)

**Four Red Lines (Bottom Line):**

1. Backend build + unit tests all green (new features must include `@Tag("local")` pure-function unit tests; refer to `AnalyticsSessionizerTest`)
2. Frontend `vite build` passes
3. **Live verification**: Start the service and test against the running app—assuming "API works = UI works" is forbidden; test permissions in a real browser from **dual perspectives** (super admin + regular user); clear localStorage before switching accounts
4. Use an isolated eventUid prefix for test data, delete and rebuild after verification, and **restore metrics to the demo baseline (see that row in the quick-reference table)**; statistical assertions must verify exact numbers—"looks like data is present" is forbidden

**Supporting Rules:**

- **Style changes require visual acceptance**: When modifying CSS/styles/charts/colors/layouts, run DOM assertions after coding (actual values via `getComputedStyle`; attribute value ≠ rendered value) → take screenshots → **have the current model visually inspect the image directly via Read** (do not invoke a vision MCP when the model supports image input) → run regressions across at least 2 different data scales—none of these steps may be omitted. Fall back to a vision MCP only when the model does not support image input or the user explicitly requests it. SVG styles must always use `:style` CSS objects (see the iron rule in frontend/AGENTS.md)
- **Anti-rework acceptance / Dual-perspective matrix**: For every step written into the delivery acceptance checklist (which account → which page → what to click → what should appear), walk through the **exact same steps** yourself before delivery and visually confirm every "what should appear"; changes involving permissions/visibility/state must be verified from at least two perspectives (super admin + regular user)—testing only super admin means testing only half; also walk the **first-time path** (cold start after clearing cache)
- **Refresh README screenshots whenever the UI changes**: Whenever user-visible UI is modified (shell/home/profiles/analytics/assistant), run `cd frontend && node scripts/readme-screenshots.mjs` before closing the batch to retake all 6 captures (4 core-action GIFs + 2 static images, 1440×900 light theme) and update the caption version numbers; refresh the demo database via `backend/script/demo/seed-internal-ops-demo.js --days 30` + "Data Analytics → Rebuild Summary" (internal collaboration story, uid prefix demo-io-), purging old data by the `demo-io-` prefix before replaying across days or with changed parameters so metrics return to the new baseline (see the "Domain Concept Quick Reference · Demo Baseline" row). The legacy seed-analytics-demo.js is the retired visitor-story version, kept strictly for archival and no longer used as a baseline
- **Replacing a familiar, well-worn UI must satisfy five criteria**: zero-action default value / no regression of existing capabilities / ≤2 clicks on core paths / usable by real people / parallel canary transition—if not met, do not replace it
- Fix commits must add plain-language entries on the changelog page (≤3 entries, type = Added/Improved/Fixed) and verify the badge on the top entry; starting 2026-10-23, the changelog is database-driven (`dcs_changelog`, draft → publish → notify)—see "Changelog Iron Rules" in `frontend/AGENTS.md` for operational procedures
- Append plain-language logs to `.workshop/logs/`; always build an HTML decision page for multiple-choice questions (archived under `.workshop/plans/`, never written to the session directory), with **the sole valid answer channel = the user stating it explicitly in conversation**
- **If you modify `deploy/converter/worker.py` (conversion worker), manually run its tests**: `cd deploy/converter && python -m unittest discover -s tests`—it is Python, outside every Maven / vitest gate, and there is no CI in the repository to run it for you. On Windows, the "process-group kill" test is skipped by design; when changes touch it, re-run the suite on a Linux machine

**Evidence Collection and Conclusion Standards (applicable to review reports / subagent deliverables / defect classification; minor UI and copy tweaks exempt):**

- **Defect classification requires four-way cross-verification—reading code firsthand + git log + existing data + runtime verification; conclusions are graded into four evidence tiers**: ① Confirmed by test (attach a test that fails on the current main branch) ② Refuted by test (a valid deliverable; record it in the report as well) ③ Confirmed by source tracing (explain why a test cannot be written) ④ Unverified (state the exact missing conditions; vague excuses like "needs environment" are forbidden). Never jump tiers: static reasoning can only claim "this path exists," tests can only claim "given this input, it fails," and **only runtime logs can prove "it actually occurred in production, how frequently, and at what scale."** Review reports (multi-seat reviews / subagents) are **leads, not conclusions**—never fix an unverified lead as a confirmed bug, and never misreport an unreproduced issue as fixed.
- **Evidence tiers must be documented in writing; unlabeled = unverified**: Every defect conclusion and every fix commit must record which of the four tiers applies + the red-green closed-loop result in the plain-language log / review report. The "Unverified" list accumulated across reviews is the test-infrastructure backlog—never brush it off as "AI capability limitations."
- **"No issue" conclusions must be auditable**: When writing "no issue / confirmed safe," list in the same entry the inspected paths (with line numbers) and **explicitly uninspected high-risk areas** (if none, write "no known uncovered areas"—leaving it blank or substituting vague phrasing like "looks fine" is forbidden and constitutes another form of false reporting); for security conclusions regarding privilege escalation / injection / data corruption, also explain why the most obvious counterexample does not hold.
- **Multi-seat consensus ≠ correctness**: Multiple review seats reading the same diff while lacking the same context will make the exact same mistake—an "N-seat consensus" reflects overlap, not validity, so every item must still be verified individually against the four tiers above. The systemic safeguard is **assigning each seat a checklist with a distinct perspective** (one seat each for concurrency / contracts / transactions / privilege escalation); running multiple models on the same question can serve as cross-validation, never as a final verification stamp.
- **Review reports must state two things clearly**: ① **Which exact code was reviewed**—record the base commit hash at the beginning (or note "includes uncommitted working-tree changes"), attach actual commands and outputs executed on the real branch for repository-state assertions (what is tracked / whether committed / whether conflicts exist), and verify locally with a three-way diff before reviewing since web PR diffs show only partial changes; ② **Whether retrieval degraded**—if indexing failed and fell back to grep, or conclusions were drawn after reading only partial files, state this in the report (this is retrieval degradation, distinct from tool fallback in the "Common Commands" section).
- **Green tests ≠ problem solved**: Modifying assertions, replacing dependencies with always-succeeding stubs, or skipping test cases all **alter the verification scope**—you must document the rationale and coverage change, and **verify the fix with at least one additional analogous input / scenario** (or explain why this is the only occurrence across the repository) to confirm you fixed a class of problems rather than a single case. Passing tests prove only that behavior holds within the given environment and assertions; they imply neither prior production occurrence nor overall system correctness.

### 6. Decision Page and Plan Document Standards (Two-Tier Master/Sub Structure + End-to-End Visibility, Mandatory User Requirement)

**Two-tier documentation**:
- **Master Decision HTML + Master Plan MD** (one set per workstream, e.g., `20261021-ability2-master-plan.md`, `phase2-master-plan.md`): cross-batch roadmap and single master ledger. **Closing each batch requires updating the master plan status (checkmarks + commit anchors)**—updating only the decision page/logs while forgetting the master ledger is an offense equal to missing code delivery (lesson on record from 2026-10-22 when two master ledgers stopped updating and were caught by the user).
- **Multiple Sub-Decision HTMLs + Sub-Plan MDs** (produce one set before starting each batch; write strictly to `.workshop/plans/`, never to the session viz directory).

**Prerequisite Iron Rule (added by user on 2026-10-27)**: **Every time you develop a new requirement, produce a decision HTML before writing any code**—no decision page, no work; every question on the page (including pure backend questions) must **brainstorm 2–3 options** and compare them to recommend the best one, rather than offering options only for UI questions. Tiny fixes are exempt, but "new requirements / new batches / metric changes / interaction changes" are never exempt.

**Hard Rules for Sub-Decision Pages (missing any item requires rework):**
1. Brainstorm **2–3 options + ★ Recommendation + plain-language why/risk** for every question; single-option recommendations are forbidden (caught and remediated on 2026-10-22 when 4 questions on a condensed page had only one option). **Applies equally to backend questions**: API design / table schema / concurrency strategy / migration path must all compare candidate options and state each option's cost and risk before recommending one.
2. **Zero jargon**: Use plain everyday language for everything user-facing; either omit technical terms or explain them immediately in parentheses in plain language. Question lists, flowcharts, and table cells must all pass this check.
3. Before generating the page, **research a styling skill first** (such as design-taste-frontend) and lay out the page according to its rules: zero horizontal overflow on mobile viewports, text badges for statuses, and **native model image inspection** (opening screenshots via Read) before publishing.
4. **Frontend-related questions must include a "Before vs. After Mock UI" comparison** (hand-coded HTML/CSS mocks are acceptable; label them "Mockup illustration; replace with live screenshots after implementation").
5. Include a revision log at the bottom of the page (when additions/changes were made and why).
6. **Mandatory page structure (added by user on 2026-10-27)**: ① **Execution Workflow section** (in what order this batch will be done and how each step is verified); ② **Clickable Question Checklist** (anchor navigation jumping directly from a question number in the list to its section, with easy return after answering); ③ Text badges making question numbers, conclusions, and fixed statuses clear at a glance.
7. **Always number options with Arabic numerals 1 / 2 / 3 (updated by user on 2026-11-10)**: Do not use traditional ordinal stems or letter labels (like A/B/C)—numerals are easy to read aloud in conversation and unambiguous in decision replies (`Q1-3`, `change Q2 to 2`). Use text badges for states like Decided or Deprecated (`Decided · Expert`, `Dropped`) without consuming option numbers.
8. **Every option must have its own realistic UI visual (updated by user on 2026-11-10)**: Never draw visuals only for the recommended option while describing other options in text alone. Use the same dataset and dimensions (1440×900) across all options of the same question so readers can compare side by side which feels better; state clearly in the body text which lines differ instead of making the reader hunt. When including at least one "Current / As-Is" baseline option, explicitly label it "Not Recommended".
9. **In-session popover/overlay proposals must prove volume adequacy**: List-style entry points must not display just 3–4 demo items—populate them to realistic data volume (this repo's demo baseline is 8 experts + General) with search/grouping, so item counts can be counted directly in the screenshot.
10. **Follow `docs/agents/board-skeleton.md` for the decision page HTML skeleton** (header / 01 Before & After Comparison / … / 10 Revision History / footer reply string, with all images clickable to open the full-size original); draw diagrams with a real graphing library (Rule 12), and pass all gates (Rule 11).
11. **Decision-page gate (mandatory every time; keep script at `.workshop/tmp/`)**: `scrollWidth == innerWidth` at both 1440 and 390 viewports, per-element right-edge scan `bad=[]`, all `#q0..#qN` + `#qlist` anchors present, all `<img>` satisfy `naturalWidth>0`, and `pageerror`/console error empty; then take section screenshots of modified sections and review them via **native model Read**. Publish the page only after all gates are green; write the file **exclusively to `.workshop/plans/`** (do not write to the session viz directory, do not dual-write, and do not verify md5 copies); add a "Superseded by vX" banner at the top of old pages and retain them for archival only without accepting new replies.
12. **Flowcharts must be drawn with a real graphing library—never cobbled together with text nodes (added by user on 2026-11-19)**: `drawio-skill` is installed locally (mermaid is also available); export all execution flowcharts and call-chain diagrams in each batch's evidence section as embedded SVGs (`<img>` pointing to `.workshop/plans/assets-*/x.svg`), and **visually inspect the SVG/PNG via native Read** after drawing; stacking arrows with `<div class="fnode">` counts only as a rough draft, never as a deliverable.

**Three Content Gates for New Requirements (added 2026-12-14; distilled after live-testing four product skills):**

> **Why we only mandate outputs**: On 2026-12-14, we live-tested `before-you-build` / `opportunity-solution-tree` / `write-spec` / `strategy-red-team` on a real 7-question decision page (single model, single requirement)—following the skills **did not uncover additional defects**, and the only extra value they produced was the three items below originally missing from the page. Therefore, the table mandates the outputs while treating the skills merely as reference templates: if a skill is not installed or fails to invoke, simply follow the "Required Output" column. These three gates govern only drafting the page, publishing the page, and writing the sub-plan—not coding, review, or acceptance; tiny fixes remain exempt per the prerequisite iron rule. Proven effective: running this exact method once on that old page caught 14 of 17 issues determinable simply by reading the text—issues that layout gates could never catch either.

| Stage | Required Output | Reference Skill |
|------|---------|-------------|
| **When drafting the page** | ① Add a short subsection at the top titled **"What Counts as Done"**: 1–3 measurable numbers (current value → target value → when to measure); if truly unmeasurable, explain why and substitute a measurable proxy. ② Under `.risk` of each question's ★ option, add three lines: **the assumption most likely to fail first**, **the cheapest way to verify it** (doable within half a day: read code / run a probe / query data), and **the threshold at which to abort or switch options** | `write-spec` (①); `strategy-red-team` (②); `before-you-build` is a subset of red-teaming—do not use standalone |
| **Before publishing the page** (critique and revise the page first, then run Hard Rule 11's layout gate—the gate validates the revised page) | Run **one round of critique** against all ★ options on the page: first make the strongest possible case for the recommended option (no strawmanning), then specify "under what conditions it fails." Check three categories: internal contradictions across the page, omissions (permissions / multi-tenancy / concurrency / cost / cleanup / reconciliation against "Explicitly Out of Scope" in `docs/roadmap.md`), and conflicts with code facts or git log. Fix anything determinable from reading the source text immediately; put items requiring a test run into the question list tagged "Pending Live Test"; log all changes in the bottom revision history | `strategy-red-team`; when invoking, **explicitly specify "plain everyday Chinese throughout"**—its template carries English labels that will otherwise leak verbatim into the output and violate Hard Rule 2 |
| **Writing the sub-plan after decision reply** | Include all three sections: **Success Metrics** (copied from the numbers at the top of the page), **Out-of-Scope List** ("Explicitly Out of Scope" on the page + items newly cut during the reply), and **Open Questions** (for each item: who answers it and whether it blocks kickoff). Copy Success Metrics into `acceptance-prompt-*.md` as well, verify numbers item by item when closing the batch, and if measurement time has not arrived yet, state the scheduled measurement date. Do not copy the entire output into a full PRD—the remaining sections duplicate the sub-plan / engineering breakdown / acceptance prompt | `write-spec`; it instructs you to "ask conversational follow-up questions"—fold all follow-ups into the page's Open Questions rather than prompting separately |

When a question asks "is it worth doing / which piece to build first," add two more items when drafting the page: one measurable outcome (current → desired) and one small experiment with a pre-agreed threshold for "what metric value counts as success" (`opportunity-solution-tree`); if you lack usage data or interviews, explicitly mark it "This is an assumption."

Fill in the outputs of the three gates using this template (one item per line; missing any item counts as undone):

```
When publishing a decision board, put at the top:
Now: <metric> = <current> | Target: <X> within <N> days after launch | Measurement: <which table / page / SQL>
Add three lines for the recommended option:
Most likely assumption to fail: <one sentence> | Cheapest check: <one concrete half-day test> | Stop criterion: <when to stop pushing it>
Pre-publish checklist (check every box):
[ ] Internal contradictions  [ ] Missing items (auth/tenant/concurrency/cost/cleanup/roadmap sync)  [ ] Conflicts with code facts or git log
```

### Hard Rules for UI Decision Pages, Mock Comparisons, and Rework Prevention

1. **Information architecture before data architecture**: For pages involving page structure / navigation, write user tasks first (where to find it, how many clicks, what appears, who is affected after changes); put data scope, permissions, and table schemas strictly into the rationale section. Never turn non-existent internal entities into UI navigation, and never map backend concepts directly into the left sidebar.
2. **One topic per page, ≤8 questions; reviews belong only in the appendix**: Beyond 8 questions, split the page or open sub-pages first; translate P0–P2 checklists from multi-seat reviews / OCR into single plain-language lines in the appendix / backlog—never dump class names or line numbers into question prompts, and never bloat the page by appending extra question numbers.
3. **Keep only one primary active decision page at a time**: When a new page goes out, mark all other pages "Queued / Deferred / Superseded"; add a top banner on superseded old pages, keep only current conclusions in the body, and move old commentary, review trails, and version history into the revision log or collapsible sections; keep the header lede ≤5 lines, leading with conclusions and recommendations. Having two pages simultaneously say "Awaiting Reply" so the user and agent have to guess is forbidden.
4. **Must deliver an "Integrated Overall UI Adopting All Recommendations"**: Alongside per-question option visuals, provide at least 1× 1440 + 1× 390 integrated prototype walked through across 5 real tasks (locate → enter → modify → save → switch back) with ≤2 clicks per step; do not publish the page without a full integrated proposal.
5. **Five rules for Before/After mockups**:
   - **Use live screenshots for "Before", never hand-drawn mocks**; pure mockups are allowed only for brand-new pages and must be labeled "Mockup illustration; replace with live screenshots after implementation."
   - **Same dimensions, same data, same component specs**: Draw based on real components / styles / tokens, and never draw effects current components cannot produce; if a new component is required, list it in the breakdown.
   - **Mockups illustrate proposals and never pose as acceptance evidence**: After implementation, replace them with live 1440 / 390 (admin + member) screenshots; on the comparison page, specify which lines changed and how many clicks each step takes instead of showing just two images.
   - **Cover key states**: Include at least one each of normal / empty / loading / failed / unauthorized states—never draw only the attractive populated state.
   - **Data and actions must match real APIs / permissions**: Buttons, fields, and states in the visual must map to real endpoints and permissions; if it cannot be wired up for real, do not draw it.
6. **Subjective visuals require an early live preview for the user**: For page-structure changes or major revisions spanning more than 3 questions, after receiving the decision reply, first produce a 1-page restatement ("Final Approach + Pages Modified + What Stays Unchanged") and build a vertical-slice prototype on one real section (real components + real APIs + 1440/390 screenshots) for the user to inspect; roll out in bulk only after confirmation. Never finish everything before letting the user see the live app for the first time.
7. **Restate the user's exact words first as "I understand you want X, not Y"**: For remarks easily over-amplified when taken literally—such as "keep only personal settings"—write explicit counterexamples on the page; when a new page conflicts with an old page, update the old page's status and note the superseding relationship so two conflicting conclusions never coexist.
8. **Reply and scope discipline**: "Go with recommended" applies strictly to questions explicitly listed on the page—off-page topics or newly surfaced review findings are not build orders; log newly discovered issues to the backlog rather than slipping them into the current batch; restate the batch scope and out-of-scope list in a single sentence before starting implementation.
9. **At least one success metric must be an experience outcome**: Metrics cannot consist solely of "API returns X / left sidebar has N items / 0 overflow"; include outcomes like "all tasks complete end-to-end, no nested legacy panels, no duplicate info cards, no 'Go to XX Management' dead ends," checking off the user's original wording item by item when closing the batch.
10. **Anything that can be written as a gate must be automated as a gate**: The decision-page gate checks question count, integrated prototype, mockup labels, and banned words; the implementation gate checks real routes / real component screenshots / dual-role dual-viewport / empty and error states. Keep rule files strictly generic without case filenames, dated incidents, or long paths (keep case studies in `.workshop/logs/`) to avoid filling up the context window in every session.

**UI Element Authorization and Reconciliation Iron Rule (Mandatory User Requirement):**

1. **Only two valid sources exist**: an explicit request from the user in the current conversation turn, or question prompts / option text itemized line-by-line in the decision HTML. Any visible UI not itemized on the page (buttons, switches, badges, corner counters, chips, tags, icons/logos, group headings, extra explanatory copy, tabs, menu items, toasts) must never be added. Existing legacy code, reference products (ZCode, etc.), old mocks / old screenshots, ad-hoc breakdowns added in execution plans, or template placeholders—**none of these constitute authorization**.
2. **"As Recommended" does not grant blanket authorization**: It applies only to the approach explicitly stated under the question number and selected option on the decision board, and does not authorize shipping legacy page elements, old baseline components, or unlisted details that slipped into mockups; out-of-board findings = log to backlog only, never squeeze into the current batch. UI elements the user previously ordered removed must not reappear under excuses like "still in the old baseline / modeled after X / 1:1 replica"; re-adding them requires an explicit user order in the current round.
3. **Write a "Visible Element Source Table" before implementation**: Annotate the source item by item for every user-visible element added or modified in this batch (board question # + option / user's exact words / existing baseline approved by the user to retain); if no source can be found, delete it or stop and ask—never build first and ask later. Reconcile the execution plan against the decision board item by item; any new UI surfacing in the plan must go back to the board for confirmation first.
4. **Keep backend concepts off the UI**: Backend concepts such as scope (personal / current tenant / platform-level / tenant), permission strings, and table / field names must not be unilaterally turned into page badges, corner tags, title chips, left-sidebar groups, or helper copy; the UI must use user-task language only (aligned with Rule 1 of this section). Do not add unconfirmed role / scope / read-only badges next to titles (status indicators like "Read-only" must be rendered strictly as written on the board, without stacking extra chips).
5. **Dual reconciliation at closeout (anything that can be codified as a gate must be a gate)**: Perform an item-by-item "element ↔ source" reconciliation on templates added/modified in `git diff`, then double-check for sourceless elements using live DOM assertions + 1440/390 screenshots + model-native Read image inspection; if extras are found, delete them first, re-verify, and log them under pitfalls. Turn key constraints (e.g., no scope badges in the left sidebar, no unauthorized toggles in the toolbar) into source-wiring guard tests so any regression inevitably fails red.

**End-to-end visibility for frontend fixes (all three steps mandatory; hard closeout gate):**
① Provide before/after **mock UI** comparison during the decision/planning phase → ② Capture a **live pre-fix** screenshot and save it to `.workshop/evidence/` before touching code → ③ Capture a **live post-fix** screenshot after fixing, generate a **before/after comparison HTML** (saved to `.workshop/plans/`) + a plain-language description of what changed. **The fix closeout checklist must include a "Comparison page generated" item**—on 2026-10-27, a five-pass review missed the comparison page and the user called it out for retaking, a lesson on record; for backend-only fixes with no UI changes, explain them on the comparison page using unit-test / live-assertion anchors.

**Pitfall logging and recurrence prevention:**
- Log every pitfall (omission / false green / silent failure / stale docs) in the "Pitfalls" section of the plain-language log with a **mechanism-level safeguard** (hard gate / assertion / checklist item); "be careful next time" is not accepted.
- Examples of codified lessons: stale master ledger → add "Refresh master plan" to closeout checklist; single-option questions / missing mocks → hard rules 1/4 of this section; deliverables promised at closeout (such as PR links) checked off item by item against the sub-plan to prevent verbal omissions; double-counted test count (478) → always use the deduplicated true count (239) and never cite the old number; sudden spike in vitest duration = infinite-loop detector; five-pass review missing comparison page → add "Before/after comparison page" to closeout checklist; **the `@Tag("p0probe")` probe group is not in any regular gate** (the default groups for both profiles in `backend/pom.xml` only include `local` / `dev`, so `-Dsurefire.groups=p0probe` must be specified explicitly to run it) → probe tests can stay red for a long time unnoticed (the 3 stale assertions in `Au03ThinkingTierTest` measured in Batch 10 were fixed in `c310075`, re-ran 6/6 green on 2026-12-11, and no longer count as active defects); **every batch closeout must explicitly run the `p0probe` group once**, and diff the failure list against `.workshop/plans/20261212-p0probe-known-red.md` (the known environmental red baseline of 47 items categorized by cause)—any newly added reds must be explained item by item, and closeout must never be declared just because `local` / `dev` are green.

### 7. Subagent Cadence Discipline (2026-12-16 User Rule)

1. Unless the user explicitly asks in the conversation to "follow up / rush delivery / check progress," the main agent must not proactively send any nudging, rushing, or scope-cutting messages to subagents—including variations like "progress sync," "please report progress," "please submit final report," "immediately," "as soon as possible," "do not expand further," or "how much longer."
2. While waiting, the main agent does only two things: independently advance work that does not depend on the subagent, or infer status from file changes, processes, and task notifications; do not poll repeatedly or send messages every few minutes.
3. Reply only when a subagent proactively asks a question or reports a blocker; only answer the question and provide decisions, without slipping in any rushing.
4. Prevent drift at dispatch time by clearly specifying the scope, acceptance criteria, mandatory gates, and "submit the final report directly upon completion; no interim progress reports needed," rather than cutting scope mid-flight.
5. If a rushing message is sent by mistake, retract it immediately and explicitly tell the subagent: "Complete the task to the original quality bar; do not skip steps just to turn it in."
6. End every dispatch prompt with this fixed sentence: "Submit the final report only after completing the full implementation, red-green/revert verification, and gates per the original ticket; no interim progress reports are needed."

---

## Common Commands and Tooling


> For environment variables, backend build/start/stop, unit tests, frontend commands, test accounts, and connection strings, see
> `.workshop/plans/acceptance-prompt-*.md` (gitignored; sensitive info stays strictly inside .workshop).
> **Ironclad Port Rule (local machine, tightened by user on 2026-10-24)**: Frontend **always 5188**, backend **always 8090**—
> **no other ports may be opened under any circumstances** (all port-hopping/fallback allowances such as 5189/5190/5192/5193 are revoked);
> always launch the frontend directly via `npx vite --port 5188 --host --strictPort` (strictPort: error out and clean up if the port is occupied; auto-hopping is forbidden);
> before restarting the frontend, confirm the old instance process has exited (on Windows, npx vite child processes can linger on the port and cause new instances to hop);
> the backend is likewise fixed to a single instance on 8090. Any docs/prompts/acceptance steps referencing ports must list only 5188 / 8090.
> **Ironclad Process Hygiene Rule (added after user follow-up on 2026-11-01)**: Every session/subagent opened by ZCode spawns a set of
> `cmd → npx → node` MCP servers (vision/z_ai/playwright/context7/dcs-pg/dcs-ssh), and on Windows
> the wrapper does not always reap them when a subagent exits; running many multi-seat reviews/workflows can pile up hundreds of orphan processes.
> At every batch closeout / end of a long session, you must run `.workshop/scripts/cleanup-stale-mcp.ps1 -Hours 6`
> (by default cleans only npx-based processes while preserving the current session; add `-IncludeDcs` to also clean old dcs-pg/dcs-ssh processes),
> and run `netstat` to verify no project listeners exist outside 5188/8090.
> **Never** use temporary static servers such as `python -m http.server` to view decision board pages—open them directly via `file://`,
> and use `page.goto('file:///...')` in Playwright; such servers both violate the Ironclad Port Rule and leave behind orphan processes.
> High-frequency entry points: `.workshop/tmp/package-backend.ps1` (mvn package, internally configured with local repo + JDK21),
> `.workshop/tmp/start-backend-8090.ps1`, and direct frontend startup via `npx vite --port 5188 --host`.
> Documentation consistency gate: after modifying this file or README screenshot conventions, run `cd frontend && npm run check:agents`
> (mechanically verifies the AgentScope version anchor, screenshot count, and whether file paths referenced in docs actually exist; red = stale description).
> Tool fallback (assuming no MCP/skill by default): database via node+pg or psql (`PGCLIENTENCODING=UTF8`), HTTP via curl/node fetch,
> browser via playwright MCP first or custom script in .workshop/tmp otherwise, research by fetching official doc sites; record tool choices in the plain-language log.
> **Ironclad Image-Reading Rule**: When the current model supports image input, inspect screenshots directly by opening PNG/JPG files with `Read`—never detour through a vision MCP by default; invoke a vision MCP only when the model does not support images or the user explicitly requests it.

## Recommended Common Skills (by Scenario, Battle-Tested First)

> Usage: Invoke by name via the Skill tool; this list covers "common + recommended" skills rather than an exhaustive catalog. Items marked with ★ are hard user requirements or high-frequency must-uses in this project.

| Scenario | Recommended Skill | One-Line Description |
|------|-----------|-----------|
| ★ Modify frontend UI / build decision board | `design-taste-frontend` | Hard user rule: mandatory reading before every wave of frontend UI changes (admin console uses app-screens mode: quiet borders / small labels, no gradient glow) |
| Write/modify Element Plus components | `el-dialog` `el-form` `el-table` `el-select` `el-date-picker` `el-drawer` `el-upload` `el-tabs` `el-message-box` | One pitfall guide per widget (silent props fallback / teleport styling / empty string treated as null, etc.—all pitfalls hit in this repo) |
| EP theme & design language | `element-plus-design-color` / `-typography` / `-layout` / `-border` / `element-plus-theming` | Review before touching theme tokens / font-size tiers to prevent half-pixel font sizes from creeping back |
| Vue code quality | `vue-best-practices` `vue-pinia-best-practices` `vue-router-best-practices` | Skim before modifying stores/routes/components to avoid detours |
| Debug tricky Vue issues | `vue-debug-guides` | Check here first before diving into bizarre reactivity/lifecycle issues |
| ★ Brainstorm before building decision board | `brainstorming` | Source material for 2-3 options per question; pair with §6 board-authoring specs |
| ★ Draft board for new requirements / critique before publishing | `strategy-red-team` (`before-you-build` is a subset; do not use standalone) | See §6 "Three Content Gates for New Requirements" for workflow and required outputs; explicitly specify "plain Chinese throughout" when invoking, as its template carries English labels |
| ★ Write sub-plan after decision reply | `write-spec` | Borrow only three sections (Success Metrics / Non-Goals / Open Questions & Owners); fold its follow-up questions into the board's open questions instead of prompting separately |
| Whether it's worth doing / what to prioritize | `opportunity-solution-tree` | Measurable outcomes + a small experiment with a pre-agreed success threshold; explicitly label as a hypothesis when usage data is absent |
| ★ Self-grill / self-review | `grill-me` `grilling` `grill-with-docs` | Interrogate your own design and diff with these three lenses before closeout (explicitly mandated by user) |
| Code review collaboration | `requesting-code-review` `receiving-code-review` `review-agent` | Protocol when dispatching reviewers / handling review reports (reports are leads, not verdicts) |
| E2E / live verification | `webapp-testing` | Playbook for Playwright walkthroughs, assertions, and screenshots |
| Debug systematic issues | `systematic-debugging` `verification-before-completion` | Reproduce before fixing; verify item by item before declaring done instead of going by gut feel |
| Planning & execution | `writing-plans` `executing-plans` `planning-with-files-zh` | Use for batch planning and cross-session continuation |
| Screenshot to code | `image-to-code` | Reconstruct pages from design mockups or competitor screenshots |
| In-session visualization | `visualize` | Generate HTML visual cards (comparison pages / diagrams), saved to `.workshop/plans/` |
| ★ Draw proper flowcharts / architecture diagrams | `drawio-skill` | User rule added 2026-11-19: flowcharts must be drawn with a diagramming library (export SVG from drawio and embed in the board), never cobbled together with text nodes; mermaid is also available |
| Document collaboration | `documents:docx` `doc-coauthoring` | Deliver Word-style documents and materials |
| Workflow orchestration | `dynamic-workflows` (read skill before writing scripts) `dispatching-parallel-agents` `subagent-driven-development` | For multi-seat parallel reviews / batch runs; workflows may only be launched when explicitly requested by the user |
| Tooling creation | `skill-creator` (build new skills) `mcp-builder` (build MCP tools) | When codifying reusable capabilities |
| Visual assets | `imagegen` `banner-design` `brand` | README banners / icons |

**Discipline**: A skill is reference input, not a shield—conclusions must still be grounded in the triad of "computed-style assertions + screenshots + native image reading"; which skills were invoked and which recommendations were adopted or rejected must be recorded in the plain-language log.

---

## External Agent Source Reference Repositories (Local Read-Only)

> Moved to `docs/agents/external-code-references.md`: all 11 reference repositories under local `D:\Git\git-github\`, their version anchors, how each maps to this repository, task-based quick lookup, and the "Excluded" list are all on that page.
> The three rules (**read-only**, **license tiering**, **versions for reference only**) moved with that page and remain unchanged: repositories under AGPL-3.0 / GPL-3.0 / Open WebUI custom licenses are strictly read-only—**transcribing their code into this repository is strictly forbidden** (this repository is Apache-2.0).
> Read that page before modifying the AI assistant, agent engine, conversation UI, or model channels; skip if the directory does not exist, and never hardcode it into CI / scripts / pom.

---

## 🔥 Current Entry Points (Read First in New Sessions)

- Single workspace: `D:\Git\git-gitee\smart-dock`; default development branch: `master`; maintainers may commit directly, while AI agents use short-lived branches/drafts and leave merging to the user (see "Branching & Commit Policy")
- Phase 2 plan entry point: `.workshop/plans/phase2-development-plan.html` (Batches 7-12 + Phase 1 backlog clearance table)
- Recent activity: `git log --oneline -10` + tail of `.workshop/logs/phase2-profile-analytics.md`
- Build a decision board before starting each batch (put multiple-choice questions into HTML—no interactive Q&A prompts, no guessing; see §6 for board-authoring specs and the three content gates); Batches 7-12: Collection Quality → Analysis Depth → Profile Operationalization → Multi-Instance → Security & Compliance → Experience Delivery

---

---

## Naming and Token Rules (2026-11-13 Decision Q1–Q4, All Approved as Recommended)

> The original wording and candidate options for the four questions are in Q1–Q4 of `.workshop/plans/20261113-naming-visual-board.html`. The decisions are finalized and the implementation rules are documented here; any conflicting legacy conventions are superseded by this section.

### Package Names and Directories: Domain-First

- **Backend** (Q1=1, Q2=1): New code goes exclusively into `com.smartdock.<domain>.<layer>`.
  - Domains: `profile` / `analytics` / `aibilling` / `filesecurity` / `assistant` / `shared`
  - Layers: `controller` / `service` / `mapper` / `domain/bo` / `domain/vo` / `config` / `query` / `protocol` / `engine` / `tools` / `support`
  - **No new layer-first packages**: `com.smartdock.controller.*`, `com.smartdock.service.*`, `com.smartdock.mapper.*`, and `com.smartdock.domain.*` are historical artifacts of ai-billing / file-security and are **frozen**—do not add new files or move other domains into them.
- **Isolation of the two root packages** (Q2=1): `org.dromara.*` houses the core platform and assistant mainline—**do not relocate legacy code; modify it only where necessary**; new domain code goes into `com.smartdock.*`. Do not perform a massive 600-file migration just for the sake of "unification."
- **Frontend**: `views/<domain>/<page>.vue`, `api/<domain>/<resource>.ts`; cross-page reusable components go into `components/`, while domain-specific components stay inside their domain directory.

### Input / Output Suffixes: The Four-Piece Set

(Q3=1) `*Bo` for inbound (API request payloads), `*Vo` for outbound (API responses), `*DTO` for cross-module transfer, and `*Query` for query criteria.
Do not introduce any new `*Request` / `*Response` / `*Command` classes; leave existing filenames untouched (renaming yields zero benefit at the cost of breaking imports across the board).

### Tokens: Six Font-Size Tiers and Four Border-Radius Tiers, Now Enforced by Tests

(Q4=1) The rules live across three files, all mandatory:

- Definitions: `frontend/src/assets/styles/dcs-tokens.scss` (font sizes 12/13/14/15/20/26; border radii 2/4/8/12, pill 999px)
- **Gate**: `frontend/src/assets/styles/tokens.test.ts` — scans `src/**/*.vue` for `<style>` and `*.scss`, failing and reporting `file:line` on any off-tier **literal px** match (`var(--dcs-*)` token syntax is allowed)
- Legacy exemptions: `frontend/src/assets/styles/tokens-baseline.json`, **shrink-only**—remove a line each time an occurrence is fixed (stale lines are caught by the second test case); **new code must never be added here**

### Visual Rollout Scope (Q6=1)

This round touches only the **three standalone workbench pages** (`/agent`, `/agent/settings`, `/agent/automation`) and the Memory section of the Settings page; the `/ai/*` business shell is out of scope (leave its visuals completely untouched aside from the brand logo and global primary color).

### Tool / Skill / MCP Permissions (Q12=1)

Stop at the three layers of "API + Role + Tenant"—**do not build per-user toggles**: API layer via `@SaCheckPermission`, runtime layer via three-tier `ToolIdentity` + tenant `tool_gate` (3 enforcement points: `AssistantSkillGateMiddleware` / `AssistantSkillUsageMiddleware` / `AssistantMcpController`). To tighten capabilities, adjust role permissions or tenant gates; never carve out per-individual exceptions.

## Fallback Reminders

- When switching to a weaker model, hard constraints are already structured as checklists / numbered lists so they are hard to miss
- Write user preferences / project memory into the ZCode memory directory (feedback and project types)
- Reflect major decisions in commit messages as well, rather than leaving them only in conversation history
- **Three Guiding Judgments** (quoted on 2026-11-10 from Meituan Engineering Team's *"AI Coding Practices and Boundaries in Distributed Storage"*): AI shifts the bottleneck from "writing" to "verification"; most AI errors lie not inside the code, but outside it (ops workflows, design decisions, team conventions); fluency is not evidence, consistency is not correctness, and turning green is not resolution—the latter two have been codified as §5 rules.
