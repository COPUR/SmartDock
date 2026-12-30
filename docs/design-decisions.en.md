[中文](design-decisions.md) | **English** | [Türkçe](design-decisions.tr.md)

# Design Trade-offs

> This document answers one question: **why the system is built this way today, rather than another way.**
>
> It does not teach you how to use it (that belongs in the [User Guide](usage.en.md)), nor does it explain where the code lives (that belongs in [Architecture Design](architecture.en.md)).
> Every item here is a settled rule—changing any one of them will ripple through data pipelines or external contracts.
>
> **The code is the source of truth.** This document explains intent; if anything diverges from the implementation, defer to the code and tests, and feel free to open an issue.

---

## 1. Business Events Enter Through a Single Entry Point

**Today**: Any business module feeding data into the profiling engine calls only [`ProfileEventPublisher`](../backend/ruoyi-modules/ruoyi-profile-engine/src/main/java/com/smartdock/profile/ProfileEventPublisher.java) and never writes directly to the `profile_event` table.

**Why**: Events are the single source of truth for all profiling and analytics. If individual modules were allowed to insert into the table directly, four critical responsibilities—idempotency checks, identity merging, session reconstruction, and aggregation triggering—would be scattered across the codebase, making it impossible to trace "who wrote bad data" when something breaks. Consolidating behind a single facade ensures all four happen in one place.

**Cost**: The facade becomes a hot path, so any change to it must account for every caller; business modules also lose the freedom to insert rows however they please.

**Read before changing**: Never open a backdoor for a business module to write directly to the table, not even for performance. For batching, use `publishBatchDetailed`.

---

## 2. Duplicate Deliveries Return `false` Without Error

**Today**: When the `(tenant, source, eventUid)` triple already exists, delivering the event again **does not throw an exception** and returns `false`.

**Why**: Events originate from business systems where retries, resends, and upstream message redeliveries are the norm. If duplicates threw errors, business modules would be forced to write clunky "check-then-write" logic—and that check would not be atomic anyway. Handling idempotency inside the engine means callers only need to keep `eventUid` stable.

**Cost**: `false` means "already accepted," not "failed." Callers that treat it as an error will misinterpret the outcome.

**Read before changing**: `false` is not an exception—do not roll back business transactions because of it. When you need exact reconciliation, use `publishBatchDetailed`, which reports item by item which entries were duplicates.

---

## 3. Switching Accounts in a Shared Browser Does Not Transfer the Other User's Identity

**Today**: Anonymous IDs and logged-in principals are merged via [`ProfileIdentityService`](../backend/ruoyi-modules/ruoyi-profile-engine/src/main/java/com/smartdock/profile/identity/ProfileIdentityService.java). When user A logs in on a browser and later user B logs in on the same browser, the system only **attaches a new anonymous link** without moving A's history over to B.

**Why**: This is a baseline requirement for data correctness. Shared family computers, public office workstations, and test machines are real. Backfilling history based on "whoever is currently logged in" would cause B to inherit A's behavior out of thin air while wiping A's profile clean—corrupting both users' data irreversibly.

**Cost**: A single person's anonymous activity may not always be automatically attributed to their account (depending on whether an explicit binding occurred), but under-attribution is better than misattribution.

**Read before changing**: Analytics rules **prioritize the logged-in user**. Anonymous links serve only as a supplement and must never override an authenticated identity.

---

## 4. How Sessions Are Segmented

**Today**: When `sessionId` is explicitly passed, it takes precedence; otherwise, sessions are split after **30 minutes** of inactivity (`AnalyticsSessionizer.SESSION_GAP_MS`). An implicit session's key is **anchored to its first event**, and subsequent events never change its ownership. A bounce equals a single-page session, except **sessions involving a search do not count as bounces**, and `page_leave` does not count as "continuing a visit."

**Why**: Without anchoring to the first event, sessions would repeatedly change identity as the time window slides, shifting the same sequence of actions across different sessions and causing metrics to drift over time—one of the hardest classes of bugs to debug. Search is excluded from bounces because "searched once and left" and "glanced once and left" carry completely different product meanings.

**Cost**: Thirty minutes is a heuristic that does not fit every business scenario; callers needing a different granularity must explicitly pass `sessionId`.

**Read before changing**: Changing the window duration makes historical metrics incomparable with newly generated metrics. If you must change it, recompute the entire historical range rather than merely tweaking the constant.

---

## 5. Scoring Models Are Stored Whole as JSON, and Every Calculation Produces a Snapshot

**Today**: Metric hierarchy → binning → weights → tiers—the entire configuration is stored as JSON. Every calculation produces a snapshot, and snapshots are chained together via `prev_snapshot_id`. RFM is simply a built-in preset, not a special case.

**Why**: Scores change over time, so "how this score was calculated back then" must remain traceable. If we stored only the current score, nobody could explain a month later why a user dropped by 20 points. Storing chained snapshots lets us reconcile score changes between any two points in time.

**Cost**: Storage grows linearly with the number of calculations, and modifying a model's configuration makes old and new snapshots not directly comparable (which is precisely why model versions are recorded).

**Read before changing**: Never replace snapshots with in-place updates to the current score. Trend analysis relies on the `prev_snapshot_id` chain; once broken, it cannot be reconstructed.

---

## 6. Two Forms of Segments—Do Not Mix Them

**Today**: **Rule-based segments** (condition tree + live preview) and **static lists** (CSV / row-by-row entry) coexist. Both record snapshots whenever membership changes.

**Why**: The two address fundamentally different needs. A rule-based segment answers "who meets these criteria," so its membership changes whenever conditions change; a static list answers "I am hand-picking this exact group of people," regardless of conditions. Forcing a static list into a "condition equals full member list" rule would make it painful both to use and to explain.

**Cost**: Having two entry points in the UI makes it easy for newcomers to pick the wrong one.

**Read before changing**: Rule-based segment conditions may reference profile dimensions, but **do not** stuff raw metrics from the Analytics Center directly into the condition tree—their scales differ (profile dimensions are 0–100 normalized scores, whereas analytics metrics are raw counts).

---

## 7. Low-Score Review: Do Not Repeatedly Flag the Same Person

**Today**: Users whose scores drop below a threshold enter the review queue. Once an operator confirms or dismisses an item, no new to-do is generated for that same person **unless their score drops further**.

**Why**: The review queue is a workspace for human operators, not an alarm wall. If the same issue pops up three times in a row, operators will start bulk-clicking "Dismiss," rendering the queue useless.

**Cost**: If an operator clicks "Dismiss" by mistake, that person will not reappear until their score drops further—relying on the "continued drop" condition as the safety net.

**Read before changing**: Think carefully about trigger conditions for any re-queueing rule so it never degenerates into "re-enqueue on every calculation."

---

## 8. Only Two Paths Bring Data into the System

**Today**: Business systems call `ProfileEventPublisher` to feed events in real time; offline data enters via CSV backfill. **There is no third path.**

**Why**: Prior to 2026-10, there was an "automatic external website collection" pipeline (collection script + frontend SDK + site key). The problems it created were not technical: data definitions were uncontrollable (what got captured and how completely depended entirely on external pages), compliance boundaries were blurry, and the same dataset ended up subject to two competing attribution rules. That entire pipeline has been removed—tables, endpoints, and menus included.

**Cost**: Integrating external website data requires converting it into events outside the system before submitting. This is intentional friction.

**Read before changing**: Do not reintroduce a web-collection endpoint. CSV backfill already covers offline scenarios, and the event facade covers real-time scenarios.

---

## 9. Automatic Aggregation: Debouncing + Left-Shifted Window

**Today**: After events are written, triggers are coalesced via `debounce_ms` (**2000ms** by default), followed by session reconstruction (under a lock + independent transaction) using a read window **shifted 30 minutes to the left** to avoid slicing cross-boundary sessions in half, and finally daily summary generation.

**Why**: Events arrive as high-frequency small writes, so running a full recomputation on every write would overwhelm the database; debouncing merges a burst of writes into a single run. Left-shifting the window is necessary because sessions can straddle aggregation boundaries—looking only at events "after 00:00 today" would sever a session that started at 23:40.

**Cost**: There is a multi-second delay between event persistence and metric visibility; left-shifting the window also means each run recomputes a small slice near the boundary—an intentional redundant calculation.

**Read before changing**: Reconstruction must remain idempotent (upsert), because the same time slice will be computed multiple times.

---

## 10. Agents: Two AI Frameworks, Each Owning Its Own Segment

**Today**: AgentScope manages the **primary chain** (ReActAgent tool loop, permission context, AGUI event protocol), while Spring AI handles only **background tasks** (non-user-facing model calls).

**Why**: The primary chain requires a full suite of capabilities—tool loops, interrupt-and-resume, permission gates, and event streaming—which AgentScope provides. Background tasks only need a lightweight "call the model once and get the result" path, where Spring AI is more direct. Reversing them (Spring AI on the primary chain) would lack tool orchestration, while using AgentScope for background tasks as well would be overkill.

**Cost**: Two abstractions coexist, requiring newcomers to tell which chain a piece of code belongs to.

**Read before changing**: Never mix Spring AI invocation patterns into the primary chain; doing so bypasses the permission context and event reporting.

See [Agent Engine Deep Dive](agent-engine.en.md) for details.

---

## 11. Tool Surface: One Bean Is a Suite of Tools

**Today**: A business module implements [`BizToolProvider`](../backend/ruoyi-modules/ruoyi-assistant-spi/src/main/java/com/smartdock/assistant/spi/BizToolProvider.java) (an interface inside a pure-JDK contract package with zero framework dependencies) and registers it as a Spring Bean; the tools immediately become available to the assistant—with visible schemas and callable actions.

**Why**: This minimizes the cost of exposing business capabilities to AI. If wiring up every tool required editing config files, registering routes, and hand-writing JSON schemas, most teams would give up. Keeping the contract package dependency-free prevents business modules that import it from being dragged into AgentScope version churn.

**Cost**: As the number of tools grows, model tool-selection accuracy becomes harder to maintain and must be managed through grouping, description quality, and permission gates.

**Read before changing**: Tool permissions must **share the same source** as UI permissions—do not implement separate authorization logic inside tools. Anything a user cannot click in the UI, the assistant must not be able to invoke either.

---

## 12. Write Operations Require Human Confirmation by Default, Relaxable via Execution Modes

**Today**: Under the default "Ask First" mode, every side-effecting tool call (create, update, delete) goes through a HITL confirmation card and executes only after a human clicks "Allow." The input bar's execution mode can be switched to "Autonomous" (file writes/edits execute immediately with automatic backups and undo capability; other write operations prompt once per category and then stop asking), "Plan" (submits a plan first and executes no writes before approval), or "Full Access" (auto-approves all write-class tools except `write_file` / `edit_file` / `list_files` / `doc_toolbox` / `execute`, which always show a confirmation card; enabling requires checking a risk acknowledgment). Legacy modes `fileauto` (unblocks file writes/edits only), `once` (auto-approves after confirming once per tool name), and `auto` (same boundary as Full Access) remain compatible.

**Why**: Model outputs are not guaranteed to be correct, and write operations cannot easily be rolled back. Gating execution on prior confirmation is the only cheap way to turn "irreversible" into "cancelable." However, popping up a card on every file write during a long workflow breaks flow, so reduced-confirmation behavior is exposed as explicit opt-in modes where the user assumes the risk.

**Cost**: One extra click that can interrupt flow during long workflows; when switched to a relaxed mode, accidental file writes or write-tool actions are no longer intercepted one by one, relying instead on automatic backups and audit logs as safety nets.

**Read before changing**: Never bypass confirmation just because "this operation seems safe"—safety boundaries must be expressed through the permission system, not trust in model behavior. Relaxation must go strictly through the existing modes of `AssistantAutonomyHolder`; never add private confirmation-bypass backdoors inside individual tools.

---

## 13. Multi-Tenancy: Restore the Context After Switching

**Today**: Every business table carries `tenant_id`, and cross-tenant operations go through `TenantHelper`. When a super admin switches tenants, the semantics of `TenantHelper.dynamic` represent a **temporary** switch—it clears the switched state the super admin originally held, so callers must save the prior state first and restore it afterward.

**Why**: The default behavior of multi-tenancy must be "nobody sees anyone else's data." Every cross-tenant operation is an exception, and exceptions must be explicit, short-lived, and auditable.

**Cost**: Handwritten SQL automatically has tenant predicates injected by the tenant plugin; when encountering a "column does not exist" error, you must use `@InterceptorIgnore` and supply the tenant predicate yourself—a layer that is easy to forget.

**Read before changing**: Whenever you bypass the tenant plugin, your SQL must include its own tenant filter; omitting it creates an unauthorized cross-tenant data read.

---

## 14. Permission Strings Must Use a Three-Segment Format

**Today**: Permission identifiers are uniformly formatted as `domain:object:action` (for example, `analytics:center:edit`).

**Why**: Super admins hold the `*:*:*` wildcard. A two-segment string (`domain:action`) fails to match that wildcard, leaving super admins locked out while regular permitted users succeed—a class of bug that easily slips past testing because tests typically run against standard accounts.

**Cost**: Strings are longer and require an extra check when writing menu SQL.

**Read before changing**: When adding a permission, three places—backend `@SaCheckPermission`, frontend `v-hasPermi`, and `sys_menu.perms`—must match identically.

---

## 15. AI Framework Dependency Coordinates: Self-Published Phase Ended, Now Pinned to Official beta2

**Today**: AgentScope dependencies use official coordinates `io.agentscope:agentscope-bom:2.1.0-beta2` (resolvable from Maven Central). Between 2026-11-11 and 2026-12-12, we used self-published coordinates `io.github.ck-ys.agentscope:2.1.0-ckys3`; following the 2026-12-12 decision, we switched back to official artifacts and retired the `ckys` line (beta2 already incorporates the security fixes carried by our self-published build, with the `item_key` 2048 item directly verified inside the beta2 artifact and the other two confirmed via indirect evidence).

**Why**: While upstream 2.1.0 existed only as SNAPSHOT and unpublished BETA builds for an extended period, pinning unreleased official coordinates in the POM guaranteed build failures for anyone cloning the repo. Building, signing, and publishing upstream `main` to Maven Central ourselves was the only way to keep builds reproducible. Once official beta2 became resolvable on Central, that justification vanished, leaving self-publishing as pure maintenance debt for carrying security patches ourselves.

**Cost**: The self-publishing pipeline now sits idle; tracking official releases during the beta phase still carries the risk of breaking changes, requiring full-batch verification on every upgrade.

**Read before changing**: Upgrades should modify only the single BOM version number in the root POM (all six dependency `groupId`s are unified under `io.agentscope`), and after changing dependencies you must run `clean` when rebuilding (Maven incremental compilation ignores dependency version changes). Upgrades during the beta phase must run as dedicated batches: full `local` unit tests + frontend build + live smoke tests.

---

## 16. Tracking Upstream: Immediate for Security Fixes, Batched for Routine Changes

**Today**: We follow official releases—upgrading **immediately** for security fixes (such as dependency vulnerabilities or injection issues) and **in batches** for routine bug fixes and improvements, rather than chasing every commit or republishing self-published `ckysN` builds (retired on 2026-12-12). Official beta artifacts can now be pulled and pinned directly, so waiting for an official GA release is no longer a prerequisite for upgrading.

**Why**: Chasing upstream commit by commit turns our repo into a mirror CI for upstream with no return on cost, whereas delaying a security fix for a month is a real risk. Now that official artifacts are resolvable, self-publishing has no reason to exist and maintaining it would only accumulate debt.

**Cost**: Upstream bug fixes landed mid-window may remain unpicked in this repo for up to one batch cycle; breaking changes remain possible during beta, requiring full quality gates and live smoke tests on every upgrade.

**Read before changing**: Before upgrading, run full `local` unit tests + frontend `vite build` + live smoke tests against port 8090; submit beta-phase upgrades as standalone batch commits with the adaptation checklist and quality-gate metrics recorded in the commit message.

---

## 17. Enforce Package Hygiene with Tests, Not Mass Relocations

New code goes strictly into `com.smartdock.<domain>.<layer>`; `com.smartdock.assistant.legacy` is frozen as legacy (renamed wholesale from the old root in Batch 2—see `git log`; existing files may only be modified, never added). Rules are enforced not by code review, but by failing tests in `ruoyi-admin`: inline fully qualified names, Controllers returning `R<Map<String,Object>>`, Controllers accessing Mappers directly or borrowing Services from external modules, plus the file count under the legacy root package. Existing debt is frozen in `arch-baseline.json`—**counts may only decrease, never increase, and stale baseline entries also fail the build**.

**Why**: One Controller grew to 594 lines with a 170-line method and 97 inline fully qualified package names across the codebase because no automated check ever failed when conventions were violated—a one-off cleanup without guardrails would inevitably regress. Moving 191 files to the new root package would produce a one-to-two-week diff guaranteed to conflict across active branches for zero runtime benefit, whereas "no new additions + frozen baseline" stops the bleeding on day one. We chose ArchUnit over Spring Modulith because `controller / service / domain` in this repository are sibling subpackages of the main class; Modulith's `verify()` would treat them as mutually isolated modules and turn the entire test suite red on day one. Modulith is reserved for after true domain-based module splitting.

**Cost**: Version 1 of the baseline carries 586 inline fully qualified names, 35 Map-returning Controllers, and 183 legacy files; cleanup is long-term and ratcheted down in batches rather than reaching zero overnight. The baseline records `(file / violation type / count)` rather than line numbers so unrelated edits do not cause the entire baseline list to drift.

**Read before changing**: After making changes, run `mvn -P local -DskipTests=false -pl ruoyi-admin -am test -Dtest=PackageHygieneTest,LayeringTest` (the root POM defaults to `skipTests=true`, which produces a false green unless explicitly disabled); whenever you fix a violation, delete its corresponding line in `arch-baseline.json`, and never add new lines. Splitting the 170-line method in `AssistantStatusController` is still pending, with its current state frozen in the baseline.

---

## 18. Borrow COLA's Dependency Direction, Not Its Naming

Our layering direction borrows from COLA (dependencies point strictly inward, crossing layers via interfaces), while package names retain the `controller / service / domain / mapper / infrastructure` convention familiar to Chinese engineering teams rather than adopting COLA's `app / client / adapter / domain` naming.

**Why**: What we are borrowing is the architectural principle—"inward dependency direction + gateway interface consolidation"—and principles do not care about folder names. Renaming packages would touch roughly 600 files as pure diff noise with zero runtime benefit and guaranteed merge conflicts across parallel workstreams. COLA itself is licensed under LGPL-2.1, so we reference its structure strictly on a read-only basis and never transcribe its code.

**Cost**: Reading COLA examples requires a mental translation ("what it calls `adapter` ≈ what we call `infrastructure`"); that mapping is documented once and for all in the table above (the `backend/AGENTS.md` four-layer placement table) rather than left to guesswork.

---

## 19. Assistant File Writes: Restricted Strictly to the Current Session Folder

**Today**: Session file tools are split into two groups, both scoped exclusively to the **current session folder** (`<root>/s/<tenant>/<user>/<session>/`). The plain-text group—`write_file` / `edit_file` / `list_files`—writes `md` / `csv` / `json` / `txt` files, automatically creating backups before overwriting or editing and retaining the latest 5 versions per file for rollback. The document group (introduced on 2026-12-06 in File-Writing Master Board v1.2) provides `doc_toolbox` to inspect structure, read text, modify a column, replace text, and save copies within the backend process itself, alongside `convert_document` to hand PPT / PPTX files off to a background worker for PDF conversion; users can also upload original files into the session folder from the web UI. Whether confirmation cards appear depends on the input bar's "Execution Mode": under the default "Ask First" mode, writing, editing, listing directories, using the document toolbox, and running scripts prompt every single time; "Autonomous" mode unblocks `write_file` / `edit_file` directly (with automatic backups and undo) and asks only once per category for other write operations; "Plan" mode submits a plan first and performs no writes prior to confirmation; "Full Access" mode auto-approves all write-class tools except `write_file` / `edit_file` / `list_files` / `doc_toolbox` / `execute`, which always show a confirmation card (enabling requires checking a risk acknowledgment). Legacy modes `fileauto` / `once` / `auto` remain compatible (unblocking file writes/edits only / auto-approving after confirming once per tool name / matching Full Access boundaries).

**Why**: This lets the model persist intermediate results and deliver files without touching anything else on the server. We start by confining writable locations to a single directory, then enforce layered gates inside and out: ownership (any session not belonging to you returns 404) → path validation (forbidding absolute paths and `..`) → automatic backups → truncation (read endpoint cap, 1 MB by default and configurable; see Item 20) → MIME/type enforcement (extension allowlist and hardcoded response types) → caching (excluded from shared caches) → frontend sanitization. We evaluated the framework's built-in filesystem tool, but it allows writing to arbitrary paths, has no concept of a "current session," and its read method collided in name with the existing `read_file` in this repo—so we built our own, sharing the exact same path validation rules with `read_file`.

**Cost**: One directory per session requires quotas (10 MB per file, 50 MB per session, 500 MB per user including backups) plus automatic cleanup after 30 days of inactivity. Documents are **never modified in place**: edits via the document toolbox always save as `"<original-name>-<change-note>"`, leaving uploaded originals read-only to the assistant. The 10 MB single-file limit applies equally to conversion outputs—any converted PDF exceeding 10 MB cannot be stored in the session folder, causing the job to fail immediately without retries (re-converting the same source file would produce the same oversized result). For right-pane previews, see Item 20.

**Read before changing**:
- Keep a single source of path rules (`WorkspacePaths`) shared across write tools, read tools, and file endpoints; never duplicate path checks elsewhere, or the two will inevitably drift.
- Return an identical 404 for both "not your session" and "session does not exist" so attackers cannot probe which session IDs exist.
- Hardcode response content types by file extension and attach `X-Content-Type-Options: nosniff` so file contents never enter shared caches.
- Always sanitize file contents before rendering on the frontend (disable raw HTML in Markdown + run DOMPurify), treating all file contents as untrusted input.

---

## 20. Right-Pane Preview: Full-File Reading for Four Document Types, Backend PDF Conversion for PPT

**Today**: Clicking a file opens it in the right pane—PDFs paginate page by page, Word documents render with layout formatting, Excel sheets render as tables (100 rows per page), and PPT presentations are first converted to PDF by the backend before rendering, with a banner at the top stating "Displayed as converted PDF; original file unchanged." The right pane can be dragged wider (400px by default, capped so the main content retains at least 360px), with the chosen width persisted locally; on mobile viewports it collapses into a drawer that closes when tapping the backdrop. Plain text / Markdown / CSV / JSON continue to preview as before, with the read limit governed by `assistant.workspace.preview-limit-bytes` (1 MB by default, configurable via environment variable).

**Why**:
- **PPT is not rendered on the frontend**. Available frontend PPT rendering libraries all come with licensing pitfalls (commercial or AGPL), and browser-side PPT rendering requires full support for fonts, slide masters, and animations; converting once to PDF via LibreOffice on the backend lets the frontend deal exclusively with PDF, keeping both code and licensing simple.
- **Preview is not a full-text reader**. Although the single-file quota in a session folder is 10 MB, text preview exists for quick inspection; making the cap configurable rather than hardcoded accounts for wide variation in server specs and network conditions across deployments—operators can raise the limit via configuration without touching code.
- **Large files degrade gracefully before formatting**. Parsing an entire Markdown document into DOM nodes or building a component tree for an entire JSON payload carries linear overhead; payloads exceeding 512 KB of characters render as plain text first so files never freeze the UI upon opening.

**Cost**: Pulls in three frontend libraries (`pdfjs-dist` Apache-2.0, `@vue-office/docx` MIT, `@vue-office/excel` MIT) loaded on demand; PPT preview depends on the conversion worker, degrading to original-file download when no worker is available. Conversion of the same PPT is deduplicated by `(tenant + session + source file + target format)`; if a job record says completed but the output file is missing (due to container rebuild or cleanup), clicking again re-queues the conversion instead of handing a 404 URL to the UI.

**Read before changing**:
- Bundle the PDF worker as a standalone chunk via Vite's `?worker`; do not revert to pointing `workerSrc` at `.mjs`—many static file servers serve `.mjs` as `application/octet-stream`, causing browsers to block loading.
- Compute the drag-resize upper bound from the actual width of `.main` rather than the viewport; when the file pane is open, reserve layout space only for the file pane itself without stacking the stats panel's reserved width on top of it.
- Keep the document "content" endpoint returning metadata only (version, byte size, whether it is the current version) while streaming full raw bytes from the download endpoint; never serialize binary payloads out as UTF-8 text.

---

## 21. Document Conversion: The Database Is the Single Source of Truth, the Queue Is Just a Doorbell
**Current state**: Conversion task records, statuses, leases, and result paths are all written to the `assistant_conversion_task` table; Redis Stream (or database polling) is only responsible for the "new task available" wake-up knock. Workers claim tasks via `FOR UPDATE SKIP LOCKED` with a 120-second lease renewed by a 10-second heartbeat; upon completion, writing the result is conditioned on "status is still RUNNING and I am still the lease holder," preventing late workers from writing over it. If the queue fails, a 5-second catch-up sweep acts as a fallback.

**Why**: Message queues excel at "notification," not at tracking "who is working on it, how far along it is, or whether it failed." Keeping the source of truth in the database ensures that process crashes, lost queues, or multi-instance contention never result in "vanished tasks" or "two workers converting the same file and overwriting each other." The idempotency key is (tenant + session + source file + target format); duplicate submissions return the same task record.

**Trade-offs**: Every claim is a database write; the 5-second catch-up sweep runs empty at small scale. Phase 1 skips RocketMQ adaptation (leaving only `provider=redis|db`) and does not introduce a second client.

**Read before modifying**: Completion write-backs must carry the `lease_owner` condition; user cleanup / rebuild flows must not touch the transaction boundaries of the conversion table; container recreation wipes container-local session folders, so "task is DONE but result file is missing" is a normal state that must self-heal by re-running the conversion (see Item 20).

---

## 22. Script Execution: Disabled by Default; Local Docker Route Requires Admins to Manually Add Two Lines

**Current state**: The assistant's "execution environment" (which lets the assistant run scripts inside a disposable mini-container, hereafter called a sandbox container) is disabled by default, and only a super administrator can enable it—merely holding the `smartdock:assistant:runtime` permission string is not enough: the endpoint itself explicitly verifies super-admin status a second time, so even if that permission string is someday granted to another role, it still cannot be enabled. There are two routes: when a sandbox service is configured (both address and key are non-empty), it takes the OpenSandbox route, where the backend only sends HTTP requests and delegates health checks and script execution to the standalone OpenSandbox service without needing `docker.sock` mounted on the backend; when unconfigured, it takes the local Docker route, where the backend invokes the `docker` command directly. Enabling it first runs a three-step check (the OpenSandbox route tests "service is reachable / can provision a sandbox container from the pinned image / sandbox container runs and completes a file round-trip"; the local route tests "`docker` command is found / Docker service is reachable / can actually spin up a hardened sandbox container")—it is only truly enabled if all three steps pass; thereafter, it re-checks daily after midnight and probes once more before each use (if unresponsive, that run is skipped and files remain untouched). The one-click deployment orchestration file (`deploy/docker-compose.yml`) **does not by default** mount the host's Docker control channel (`/var/run/docker.sock`) into the backend container; when the local route is not connected, the admin console states the reason and shows the exact two lines to add, offering only "Copy," "Open Docs," and "Re-check" on the page—with no button that installs or executes anything on the administrator's behalf.

**Why**: The control channel is equivalent to highest privileges on the host—any process that can issue commands to Docker can launch a container with the host's root directory mounted inside. Leaving it absent by default keeps deployments with the execution environment disabled identical to before; administrators who genuinely want it enabled add the two lines themselves, with the cost stated right alongside those two lines, while the OpenSandbox route isolates the control channel inside a separate server so the backend still never touches it. Requiring a three-step check rather than treating a flipped toggle as "enabled" is because failure modes like "command exists, but directory paths do not match" were encountered on real Linux machines—having the toggle on while execution is broken is worse than leaving it off (see Item 23).

**Trade-offs**: The local Docker route requires mounting the control channel, and once attached, a compromise of the backend means the entire machine is compromised—the backend's own login, secrets, and permission gates become the security boundary of the host; on the OpenSandbox route, the backend does not mount the control channel, but the standalone OpenSandbox service holds `docker.sock` (host-root equivalent) and must still be protected as an independent service. Under both routes, "run script" is unavailable whenever disabled or when the liveness probe fails (spreadsheets and documents can still be edited as usual).

**Read before modifying**:
- Do not add the control channel to the default orchestration file for convenience; changing the default requires an explicit sign-off decision first.
- Hardening parameters for sandbox containers live in `RuntimeExecTool` and `OpenSandboxClient`, and capabilities differ across the two routes: the local Docker route enforces `--network none --read-only`, non-root (65534), 512 MB memory, 1 core, 128 processes, dropped capabilities, no privilege escalation, 120-second default timeout, and 4-hour maximum; the OpenSandbox route lacks network isolation and a read-only root filesystem, has a process limit of 4096 (measured), only caps 1 CPU / 512 MiB, and relies on the digest-pinned image itself for non-root execution and dropped capabilities. The page's "Hardening Checklist" must mark each item truthfully rather than claiming all routes enforce network isolation and read-only root; relaxing any rule requires a failing red test first.
- Commands pass through three gates: allowlist (anything not listed is rejected outright without prompting the user) → dangerous-command blocklist (rejected before the confirmation card appears, and logged for audit) → per-run confirmation. Container hardening is a safety net, not a substitute.
- When collecting files returned from a sandbox container, never follow symbolic links—checking type, checking size, and reading content must all avoid following symlinks. Reason: symlinks created by a script point to paths on the backend machine, so following them effectively copies backend-readable files into the session folder as "results" (reproduced on a real machine on 2026-12-06: an older version returned the backend process's environment variable file as a "result file").
- A single run returns at most 200 result files, and the list of unreturned files shows at most 50 entries with a trailing count of how many more remain. When a script writes thousands of files, we must neither move them all into the session folder nor stuff the entire list into the model.
- Sandbox containers on the local Docker route always carry the fixed label `smartdock.sandbox=1`, and cleanup matches strictly on this label without scanning other containers by name or time range; when the backend is forcefully killed, `--rm` may not finish cleanup in time, so the final step of the three-step health check tears down labeled sandbox containers that have been running for over 5 hours (4-hour command limit + 1-hour buffer; 15 minutes prior to 2026-12-09), leaving alone any container whose start time cannot be queried. The OpenSandbox route falls back on creation-time TTL and `sweepOrphans` filtering by the `smartdock-runtime=1` label.
- When the thread waiting for a sandbox container to finish is interrupted by `Thread.interrupt()` (for example, while the backend process is shutting down), the container must be forcefully removed and no result files returned for that run—half-finished files from an interrupted script must not be treated as results. Clicking "Stop" in the UI **does not** fall into this category: stopping merely prevents the current round from continuing further, while the currently executing script runs to completion or timeout and returns its result files as usual (2026-12-07 correction: this originally read "when the conversation round is stopped," but inspecting the actual agent framework jar in use confirmed that stopping does not interrupt the thread).

---

## 23. Session Directory for Script Execution: Must Share the Exact Same Path on Host and Backend Container

**Current state**: To enable the execution environment, the orchestration file must mount the session folder directory into the backend container at the **exact same absolute path**—the right side is the in-container directory (following `assistant.compaction.workspace-dir`, defaulting to `/app/data/assistant-workspace`), and the left side must match character for character. Step 3 of the check performs a real round-trip: the backend places a marker in the session directory, and the check passes only if the sandbox container reads it and writes it back intact; if paths do not match, the check turns red and specifies which line to add.

**Why**: Sandbox containers are started by the host's Docker daemon, which only recognizes paths on the host. If `/app/data/…` inside the backend container lives at a different location on the host, `docker run -v` throws no error—the sandbox container simply sees an empty directory and scripts cannot read session files; worse, a non-existent path on the host will be **created on the host** by the Docker daemon (reproduced on a real Linux machine on 2026-12-06: running an older version once left a chain of `/app/data/…` directories on the host). Earlier checks failed to catch this bug too: mounting only the control channel without mounting the directory still showed all three steps green. That is why we enforce identical paths backed by a real file round-trip check rather than relying on people reading docs.

**Trade-offs**: The person deploying writes one extra mount line; the in-container directory name cannot be changed casually without updating the host side to match. When paths mismatch, "run script" is unavailable, and the error explicitly states that it is a mount problem, this run did not execute, and no files were modified.

**Read before modifying**: Do not use symbolic links or relative paths to "work around" the identical-path requirement; do not weaken step 3's round-trip check to "pass if directory exists"; sandbox containers are deleted immediately after use, and stragglers left behind when the backend is forcefully killed are reclaimed by label during the cleanup phase of the three-step health check (see Item 22)—do not change this to deleting by name prefix.

---

## 24. Internal Endpoints Outside the Login Flow: Verify Token Before Reading the Request Body

**Current state**: Internal endpoints for document conversion workers (claim job, heartbeat, submit result, report failure, fetch source file) must all carry `X-Converter-Token`; the token is injected exclusively from environment variable `SMARTDOCK_CONVERTER_TOKEN`, and leaving it unconfigured rejects all requests. Verification sits in an early Servlet filter (`ConverterTokenFilter`): an invalid token immediately returns 401 without reading the request body. Only one filter ahead of it can read the request body—the platform's API decryption filter (already fixed at the very front of the chain and immovable), which decides whether to read based on whether the request header carries an encryption key, while the encryption public key is public; therefore, a separate cap was added on that path: it reads at most 1 MB of the request body before returning 413 (`DecryptRequestBodyWrapper.MAX_BODY_BYTES`). Callers without a token can make the backend read at most 1 MB. The check inside the controller methods is kept intact as a second line of defense.

**Why**: These endpoints sit outside the user login system (workers are not users) and are reachable from the public internet via the gateway. Although the first line of each controller method body also checks the token, by the time it runs the framework has already prepared the method arguments—"submit PDF" is an upload request, so the Web container must first receive the entire request body and write it to a temporary directory; an unauthenticated caller could force the backend to ingest a massive payload in vain before getting a 401 (measured on a real machine on 2026-12-06 before installing the filter: the backend ingested an entire 80 MB request body and grew the temp directory by 131 MB before responding). With the filter installed, the same request returns 401 in 4–7 ms and grows the temp directory by zero bytes. Paths encoding characters as `%XX` are also covered by it (evaluated against the decoded path).

**Trade-offs**: Workers configure one extra environment variable; comparison logic must exist in only one place (`ConverterTokens`) shared by both the filter and controllers—do not duplicate it. Connecting a browser directly to the backend port yields no human-readable prompt (the connection is closed directly); deployments in this repository all go through the gateway and are unaffected.

**Read before modifying**:
- Unconfigured token = never passes; do not add any fallback that allows empty tokens through, and use constant-time `MessageDigest.isEqual` for comparison.
- Before adding a new endpoint outside the login flow, ask first whether it accepts a request body: if it does, mount it under a path covered by this filter, or write an equivalent "verify-before-reading" guard modeled after it.
- The 1 MB cap on API decryption must neither be removed nor casually raised. It is not a threshold for encrypted endpoints (whose request bodies are small JSON payloads of a few KB), but rather blocks the path where anyone sending a decryptable request header to any URL could force the backend to read the entire request body into memory first (caught in round 3 of multi-review on 2026-12-06). The token guard sits behind it and relies on this cap.
- The same principle applies to the session file upload endpoint (`WorkspaceUploadSizeFilter`: compare `Content-Length` first and return 413 immediately if exceeded). However, if the Web container's own upload limit is lower than this gate's threshold, the container severs the request before it reaches any filter and the user sees only a "network error"—so startup cross-checks both limits and logs an explicit message if they are inverted.

---

## 25. Appearance Color Palette Applies Only to the Agent Workbench; Enterprise Admin Console and Login Page Stay Unchanged

**Current state**: The Agent Workbench permanently uses the ZCode neutral color palette, activated via an attribute on the page root node (`<html data-palette="zcode">`) that is attached only on Agent Workbench routes (`/agent` and its subpages) and removed when entering the admin console, login page, or any other page (`paletteAttrFor`, in `frontend/src/utils/theme.ts`). Because the Enterprise Admin Console and login page do not see this attribute, they use the pre-migration color variables directly, with no separate "admin color scheme" written. The "Appearance" section on the Workbench settings page retains only the three-option theme selector (Follow System / Light / Dark, defaulting to Light); legacy warm / cool palette values and theme packs no longer change the Workbench palette (legacy values normalize to ZCode, while backend fields are kept for compatibility). Light / Dark mode remains a site-wide shared toggle and is not governed by the palette.

**Why**: The Enterprise Admin Console is the sole heavy-duty management console and specialized business portal, whereas the Workbench is the default home page and settings page; the Workbench adopts the ZCode palette while the Enterprise Admin Console preserves its original look and feel. The first version placed the attribute on the site-wide root node with a warm-paper default, causing the admin console and login page to change colors along with it (pointed out on a real machine on 2026-12-14). Palette tokens now live under `theme-palettes.scss`, while the legacy admin console / login page / legacy session pages continue using the original `theme-framed.scss` tokens; rules for always-light pages and legacy drawers use `:where(html:not([data-palette='zcode']))` to retain their original specificity, excluding the Workbench without overriding component-scoped primary colors. The shared Composer's new Q4 context structure renders only in the `agentWorkspace` host, while legacy `/ai/assistant` and legacy admin drawers retain their original structure.

**Trade-offs**:
- Palette styles must be written strictly with the attribute prefix; global styles attached to the bare root node will bleed across boundaries. New pages outside the Workbench must not reference attribute-prefixed variables.
- When switching pages between the Workbench and the Enterprise Admin Console, toggling the attribute must wait until the old page exits and before the new page enters, or the exiting page will flash colors once; if the enter transition hook does not fire, a 2.5-second fallback applies it.
- Pages inside the Workbench that define their own local color variables (settings page `/agent/settings`, deployment mode page `/agent/deployment`, Capability Center, Automation, Extension Marketplace, Pending Review Inbox) must be wired to the palette page by page—they do not follow automatically just because the attribute is attached; management pages in the Enterprise Admin Console such as Business Modules retain their original appearance.
- The Q9 default-password banner component remains shared by the Workbench and the legacy admin console `AppMain`: its dismiss interaction and settings toggle are behavioral changes that do not alter either side's colors; clicking × in the legacy admin console also shows inline confirmation.

**Read before modifying**:
- "The palette belongs exclusively to the Workbench" is pinned down by tests (`frontend/src/utils/themePaletteScope.test.ts`): only one place in the entire repository may write this attribute, and legacy page rules must exclude `data-palette='zcode'`.
- To bring additional pages onto the palette, update product alignment first and then modify `paletteAttrFor`; do not add unprefixed rules in stylesheets to make them "take effect along the way."
- Dark-mode visibility fixes (inverted brand logo, subtle modal borders) are not part of the palette and apply to dark mode in the admin console as well—do not remove them if rolling back the palette.

---

## 26. Business Modules Toggle at Runtime Without Splitting the Installation Package

**Conclusion**: All five business modules—Profiling / Billing / Risk Control / Tasks / File Security—are packaged into the same installation bundle, with availability controlled by switches in `sys_module` (five rows per tenant). Fresh installations turn all five rows off by default, leaving only the core; toggling only changes state without dropping tables, deleting grants, or loading/unloading jars.

**Current state**: State is read directly from the database per request with no local cache (`ModuleGateImpl`); HTTP endpoints register module ownership one by one at `ModuleEndpointRegistry` startup—business packages map ownership by package name, while layer-first legacy packages must explicitly annotate `@ModuleEndpoint`, and the service refuses to start if ownership cannot be resolved; `ModuleGateInterceptor` runs ahead of Sa-Token, and when a module is disabled the endpoint returns `body.code=403`, `errorCode=MODULE_DISABLED`. Background entry points without a request thread use `@ModuleEntry` + an explicit call to `ModuleGate` (`ModuleEntryGuardTest` inspects source code). Menus filter out disabled modules when `SysMenuServiceImpl` generates routes; the assistant side recomputes its tool surface by module version number. The sole write entry point for toggles is `ModuleSwitchService`: transaction-level advisory lock + dependency closure + same-transaction audit logging + version auto-increment, plus two bundle presets and a restore point to "restore to before the last disable-all." Upgrades on existing databases backfill state via migration based on existing grants.

**Why**: Splitting into optional jars or separate installers would multiply deployment, upgrade, licensing, and documentation overhead by the number of modules, whereas "not using a given business module" in most scenarios just means hiding entry points and blocking endpoint calls. A runtime gate also blocks callers hitting endpoints directly—including super admins—so disabled modules are not merely hidden via menus.

**Trade-offs**:
- Every request to a business-module endpoint incurs an extra query to `sys_module`; state-read failures must fail closed (HTTP entry points return 503, and the tool surface treats the module as disabled) rather than silently allowing traffic through.
- Newly added business endpoints must have resolvable module ownership; startup self-checks force missing annotations to be added rather than letting "nobody calls it anyway" slip by.
- Dependencies among the five modules are hardcoded in `ModuleRegistry`: Tasks depends on Profiling, and File Security depends on Risk Control, so disabling an upstream module cascades to disable downstream dependents; adding new dependencies requires updating the registry and its tests together.
- Defaulting all modules to off means a fresh installation shows only the core; enabling business capabilities requires deliberate action by the owner or platform administrator—an intentional trade-off.

**Read before modifying**: Do not bypass `ModuleGate` to query `sys_module` directly; do not cache toggles and forget invalidation; "disabling a module" does not equal deleting data, so no cleanup logic may ever be attached to the disable path.

---

## 27. Three Deployment Modes + Division of Responsibilities Between Workbench and Enterprise Admin Console

**Conclusion**: There are only three deployment modes—Solo (individual) / Shared (small team) / Org (organization)—stored in a single row in `sys_deployment`, determining strictly which administrative entry points are shown without swapping code, changing tables, or migrating data. The product structure divides duties between the Workbench and the Enterprise Admin Console: the Agent Workbench is the default home page (`/agent`), daily chat workspace, and settings page (`/agent/settings`, five personal + six agent settings sections); the Enterprise Admin Console is the sole heavy-duty management console and specialized business portal (users, roles, tenants, AI models & keys, billing, business modules, system parameters). A one-click switcher in the top-right corner of both interfaces toggles between them; administrative entry points stay consolidated in the Enterprise Admin Console, where the "System Settings" menu under "System" lands on the standalone deployment mode page (`/agent/deployment`, redirected from `SettingsGateway`) rather than duplicating a second set of forms.

**Current state**: Allowed mode values live in `DeploymentModes` (`solo` / `shared` / `org`); fresh installations preselect Solo, confirmed during the first-run wizard; only the owner or a platform super admin can change it (`DeploymentService.changeMode`). Upgrading is allowed anytime, while downgrading must proceed one tier at a time and passes only after checking member count, tenant count, and non-owner roles against the target mode (the checks listed in `downgradeOf`). Existing-database migrations infer mode via "multiple tenants or multiple enabled accounts → org, otherwise solo," picking the first enabled super admin as owner (or the smallest `user_id` if none exists). Post-login landing uses `landingPath`: users who can access the Workbench land on `/agent`, otherwise falling back to the Enterprise Admin Console. The Workbench left sidebar retains only agent entry points (Experts / Automation / Capability Center / Extension Marketplace; "Experts" was added in Expert Mode Phase 1 on 2026-12-22, see Item 33), returning administrative entry points—Business Modules, Pending Review Files, Models & Keys, Members, Tenants, Plans, Permission Matrix, etc.—to the Enterprise Admin Console (realigned on 2026-12-15); the Business Modules menu lives under "Platform Operations → Platform Settings → Business Modules" in the Enterprise Admin Console. The Workbench settings page retains only the five personal sections (General / Appearance / Memory / Account & Security / Usage & Cost) and six agent sections (Subagents / Behavior & Tools / Skills / Tools / MCP / Sandbox Environment), keeping administrative configuration consolidated in the Enterprise Admin Console. The Enterprise Admin Console home page features a permission-aware 4-step "Getting Started" guide (Business Modules / AI Models & Keys / Invite or Manage Members / Deployment Mode), showing "Ask an administrator / Contact owner" when permissions are lacking. For appearance color palette rules, see Item 25.

**Why**: The real difference across the three scales lies in "who needs to see how many administrative entry points," not in "whether features exist." Maintaining three branches or three installers for three scales costs far more than consolidating the differences into a single mode table and a set of navigation rules; keeping heavy-duty management in the Enterprise Admin Console also spares existing users from having to relearn established menus.

**Trade-offs**:
- Deployment mode is not a security boundary: permission points, roles, and module gates still take effect independently; using deployment mode as authorization causes privilege escalation.
- In Solo / Shared modes, only a single owner can modify platform configuration; if the owner account becomes unavailable, configuration operations are blocked and require operations intervention.
- Downgrading has prerequisites (checking member count / tenant count / non-owner roles against the target mode), requiring cleanup before downgrading if unmet; this protects existing data from becoming "invisible after downgrade."
- Splitting duties between the Workbench and the Enterprise Admin Console means interface switching still exists; newly added pages must clearly belong to either the Workbench or the Enterprise Admin Console, with all administrative entry points going into the Enterprise Admin Console.

---

## 28. Fresh Installations Ship Without Any Pre-Seeded Demo Accounts

**Conclusion**: The production baseline does not create default accounts like `admin/admin123`. The very first account on a brand-new database must be created by operations on the `/bootstrap` page using a bootstrap secret from an environment variable; that account becomes the owner and is forced to change its password on first login.

**Current state**: `01..04 + 06/07` in the baseline SQL contains no demo accounts, while `05_demo_data.optional.sql` holds optional demo data; Docker deployment's initdb mounts only 00–04, 06/07, and 08, while `05` is mounted separately at `/opt/smartdock/demo/` so you can manually run `psql -f` when a demo is needed. First-run bootstrap endpoints `/auth/bootstrap/status` and `POST /auth/bootstrap` allow anonymous access but are rate-limited by IP; the secret is read from config property `smartdock.bootstrap.token` (compatible with environment variable `SMARTDOCK_BOOTSTRAP_TOKEN`), values shorter than 16 characters are treated as unconfigured, and an empty secret never passes (`BootstrapTokens`). Before creation, the deployment row is locked and super admins are recounted, rejecting the request if any already exist; the created account is bound to the super-admin role, writes `pwd_change_required='1'`, and sets the deployment row's owner to point to it. When the login page detects that "there is no owner yet," it guides the user to `/bootstrap` if the secret is configured or displays a one-line deployment instruction if not; the `/bootstrap` page disables its form when no secret is configured.

**Why**: Default accounts in an open-source repository are equivalent to public passwords; having operations prove "this machine is under my control" via an environment variable is more reliable than writing "please remember to change your password" in docs. The bootstrap secret is never written to disk or logged—logs record only configured=true/false.

**Trade-offs**:
- Operations must configure `smartdock.bootstrap.token` (or `SMARTDOCK_BOOTSTRAP_TOKEN`) prior to first startup; if unconfigured, the backend still starts, but the first account cannot be created (`deploy.sh` emits a warning).
- Because the bootstrap endpoints are anonymously reachable, rate limiting and constant-time comparison serve as the safeguard; secret strength is the responsibility of operations.
- Demos, screenshots, and seed scripts must manually load `05` first; documentation must consistently state clearly that "production has no default accounts."
- Upgrading an existing database that already has accounts neither needs to nor should go through `/bootstrap` again.

---

## 29. Extension Marketplace Distributes Only Manifests, Never Credentials

**Conclusion**: The Extension Marketplace accepts only three types of extensions—skill packs (`SKILL_PACK`), connectors (`CONNECTOR`), and themes (`THEME`); account passwords, tokens, or request headers are never allowed inside manifests. Connectors can only be installed by platform super admins, creating a disabled-by-default MCP service entry whose credentials are filled in separately afterward in MCP configuration.

**Current state**: The official manifest lives on the classpath (`backend/ruoyi-admin/src/main/resources/market/official-catalog.json`), while custom sources have a super admin paste manifest JSON directly—the server never fetches URLs (zero SSRF surface). `ExtensionManifestValidator` performs unified validation: `kind` restricted to three allowed values, `ext_key` regex format, length caps on skill description and body, connector URLs restricted to http/https with no `user:password@host` and no query parameters, and no request headers permitted in the manifest; validation failures return human-readable error messages. Installing a connector requires super-admin status + MCP configuration permission; MCP request header tokens still flow through `McpServerConfigService` and are encrypted at rest by `SMARTDOCK_MCP_HEADERS_KEY`. Uninstalling preserves data (skill usage statistics and MCP invocation audit logs remain untouched).

**Why**: Manifests get copied, pasted, committed to repositories, or sent to others, so carrying credentials inside them causes secondary leaks; separating "what to install" from "which identity to connect with" allows marketplace manifests to be public while credentials remain exclusively in local encrypted configuration. Not fetching remote URLs eliminates the SSRF surface outright.

**Trade-offs**:
- Connectors require manually filling in request headers after installation and cannot be "ready in one click."
- Custom sources only support pasting and cannot subscribe to remote manifests; updating a manifest requires pasting it again.
- The validator must evolve in lockstep with the three handlers; adding a new extension type requires updating allowed values, validation rules, and installation permissions together.

---

## 30. Sensitive Write Endpoints in Solo / Shared Modes Recognize Only the Owner

**Conclusion**: Under Solo and Shared modes, platform-level sensitive write endpoints allow invocation only by the owner; Org mode follows role permissions (platform super admin or `platform_admin`). Checks inspect only `sys_deployment.mode` and `owner_user_id`, never inferring ownership backward from role names or permission strings.
**Current state**: `DeploymentModes.isOwnerOnly` explicitly specifies true for Solo / Shared and false for Org; `DeploymentService.canManageModules` guards the business module toggles. Other sensitive write endpoints are uniformly gated via the `@OwnerOnly` annotation (on class or method) + `OwnerOnlyInterceptor`: the interceptor runs after the mandatory password-change gate and before Sa-Token, accepting only `owner_user_id` in Solo / Shared (super-admin status is not exempt), allowing Org through unblocked, and unconditionally rejecting any missing deployment-mode row or unrecognized value (fail-closed). Currently 21 write methods are gated: models and keys 9, MCP 3, tool gate 1, assistant tenant configuration 1, assistant model settings 1, and member management 7 (including enable/disable); GET endpoints are never annotated. The rejection response body has the same shape as the module gate: HTTP 200 + `code=403` + `data.errorCode=OWNER_ONLY`. `OwnerOnlyCoverageTest` enumerates endpoints by family: every non-GET method within the manifest must either carry the annotation or enter the allowlist (with a reason documented per entry; dead entries fail the test), and any annotation appearing in source code outside the manifest also fails the test. Additionally, the owner created on initial setup is automatically granted permissions and menus as a platform administrator (account 1 and the deployment owner share the same criterion), without relying on manual role assignment. Switching the deployment mode itself still permits either the owner or a platform super-admin (`DeploymentService.changeMode`) and is outside the scope of this write gate.

**Why**: Single-user and small-team deployments typically do not have a "Platform Administrator" role, and building a parallel RBAC setup just for a few toggles costs more in configuration overhead than it is worth; the owner is the person who created the account on initial setup, leaving a clear boundary of responsibility. Org deployments have multiple administrators and must rely on role-based permissions rather than tying the entire organization to a single account.

**Trade-offs**:
- Under Solo / Shared, platform-level toggles such as business modules accept only the owner; if the owner account becomes unavailable, configuration operations are blocked and require operations intervention (deployment-mode switching still has the platform super-admin as a fallback).
- "Sensitive write endpoints" must be explicitly gated one by one, so new endpoints could be missed; tests must be added per endpoint family rather than testing only the module toggle.
- The criterion is "deployment mode + owner" rather than a permission string; when troubleshooting, do not look only at roles—check `sys_deployment` first.

---

## 31. Security Baseline Without a Sandbox (Three Tiers)

**Conclusion**: Whether the runtime environment (the "sandbox" that lets the assistant run scripts inside disposable small containers) is enabled or not, the assistant enforces the same security baseline, clearly divided into three tiers—documented in writing and pinned down by guard tests (effective 2026-12-17).

**Current state**:
- **Tier 1: "Never Do Under Any Circumstances"** (7 rules):
  1. Never run code written on the fly by the assistant inside the backend's own process (neither running scripts directly nor smuggling scripts into fixed actions for disguised execution).
  2. Never touch any directory outside the session folder.
  3. Never touch real files on the user's computer (accept only uploaded copies).
  4. Never let the assistant install dependencies.
  5. Never modify copies uploaded by the user.
  6. Always prompt with a confirmation card for any write / modify / delete operation.
  7. State plainly when the runtime environment is disabled rather than trying workarounds.
- **Tier 2: "Allowed, but Every Item Carries Limits and Confirmation"**: Delete / rename / move / create folder (restricted to the session folder, with deletions sent to the recycle bin and recoverable for 30 days; backend HTTP endpoints are ready, file-panel buttons are wired in frontend Batch 2, and none enter the model tool registry); archive extraction (uncompressed size and file count must be capped to prevent "zip bombs"; self-extraction inside scripts is likewise constrained by sandbox quotas and the disk watchdog); batch actions (capped per execution—for example, a script can return at most 200 files in a single run).
- **Tier 3: "Sandbox Only"**: Arbitrary scripts, installing dependencies, batch formatting, splitting and merging, OCR on image-based PDFs, formula recalculation / macros / external links, and long-running services. None of these are performed in the backend's own process; long-running services (such as `python -m http.server` and `tail -f`) are rejected right at the command-screening stage; when the runtime environment is disabled, the document toolbox provides only 6 fixed actions (inspect structure / read text / modify a column / replace text / save as / Markdown to Word) and does not pretend to be a full document skill.
- **Sandbox outputs treated as untrusted**: Any file / script / hook / configuration leaving the sandbox is treated as untrusted data. Files are accepted strictly against the session folder's existing file-type allowlist (`.sh` / `.bat` / `.exe` / `.html`, etc. are rejected and logged item by item in the skipped list); scripts or hooks returned from the sandbox are never executed automatically (returning them merely writes raw bytes into the session folder; running them must go separately through `execute` with a confirmation card every time); uploaded originals are never overwritten (originals are read-only; if a sandbox copy modifies a file with the same name as an original, it is skipped and logged, leaving the original bytes unchanged); symlinks are not returned, files exceeding the per-file limit are not read into memory, and at most 200 files are returned per run.

**Why**: These baseline rules were previously scattered across code comments, prompts, and three guard tests, with no single complete checklist for humans and code reviewers. Consolidating them into a three-tier document and pairing each rule with a test that genuinely turns red when violated aligns with this repository's convention of "mechanism-level prevention rather than hoping people are careful next time." Among the seven Tier 1 rules, "not smuggling scripts into fixed actions" cannot be expressed as an automated test and relies on code review; all remaining rules are enforced by guard tests.

**Trade-offs**:
- When adding a new tool or relaxing any cap, the corresponding guard tests must be updated in sync; otherwise the CI gate turns red.
- "Never let the assistant install dependencies" is enforced by the command allowlist before a confirmation card ever appears (none of `pip` / `pip3` / `npm` / `apt` / `apt-get` / `yum` / `dnf` / `brew` are on the allowlist); forms piggybacked onto allowlisted interpreters (such as `python -m pip install` and `node -e`) can pass screening, though in practice they still execute inside a disposable sandbox and fall under Tier 3. If dependency installation must be prohibited inside the sandbox as well, a separate policy and additional pattern checks will be required.
- Tier 2's "limits + confirmation" are enforced by each tool's existing caps and confirmation cards; test coverage for the new recycle-bin endpoints lives in the session-file test suite rather than this guard test.

**Read before modifying**:
- Relaxing any Tier 1 rule requires starting with a failing (red) test; rules that cannot be expressed as tests must go through code review—never delete checklist items.
- Guard test mapping (all run as part of the `local` group):
  - ① No running assistant-authored code in-process: `BareAgentSandboxProbeTest.assistantBytecodeCarriesNoSandboxContextOutsideTheRuntimePackage` (within `com/smartdock/assistant` bytecode, the sandbox implementation itself and `ShellExecuteTool` may appear only in `engine/runtime/`), `ToolRegistryGuardTest.executeRegistersWhenRuntimeReadyWithoutBuildingRules`; added `SandboxSafetyFloorGuardTest.floor1ToolAndWorkspaceBytecodeNeverLaunchesProcessesOrScriptEngines` (tool / workspace / core bytecode never directly spawns processes or script engines).
  - ② Touch only the session folder: path rules in `WorkspacePaths.normalize` and `SessionFilesystem.resolve`, `WorkspacePathsTest.hostileIdsCannotClimbOutOfTheirOwnFolder`, `WorkspaceReadToolsTest.rejectsEscapesAndInvalidTargets` / `rejectsAFileLinkThatLeadsOutside` / `refusesWhenTheSessionFolderItselfWasSwappedForALink`, `WorkspaceWriteToolsTest.rejectsAbsolutePathsWithoutWritingAnything` / `rejectsParentTraversalIncludingBackupDir` / `rejectsSymlinkEscape` / `rejectsReservedSystemDirAndWhitelistExtensions`; added `SandboxSafetyFloorGuardTest.floor2SessionFolderBoundaryRejectsTraversalAndHostAbsolutePaths`.
  - ③ Accept only uploaded copies: `AssistantWorkspaceFileController.upload` accepts only `MultipartFile` (never reads from server-local paths), upload boundary cases in `WorkspaceFileEndpointTest`; added `SandboxSafetyFloorGuardTest.floor3UploadOnlyTakesMultipartBytesAndNoHostFileParameters` (no controller method accepts parameters of type `Path` / `File` / `InputStream`).
  - ④ No dependency installation: allowlist and dangerous-command list in `CommandScreening`, `CommandScreeningTest.dangerousCommandsAreHardRefused` / `commandsOutsideWhitelistAreRefused` / `escapeProneCommandsStayOutsideAndTheDangerListIsUntouched`; added `SandboxSafetyFloorGuardTest.floor4DependencyInstallCommandsAreRefusedBeforeTheCard`.
  - ⑤ Never modify originals: `WorkspaceStore.markOriginal` / `requireNotOriginal`, `WorkspaceDocumentStoreTest.uploadedOriginalsAreReadOnlyForWrites` / `theOwnerCanPutAnOldUploadBackAndItStaysReadOnlyForTheAssistant` / `theReadOnlyMarkSurvivesARestart`; added `SandboxSafetyFloorGuardTest.floor5UploadedOriginalsStayReadOnlyForTheAssistant`.
  - ⑥ Confirmation card for write / modify / delete: `ToolRegistryGuardTest.memberSeesDefaultToolsExceptHighRiskAndAdminSeesAll` / `askRosterIsExactlyTheWriteTools` / `writeToolsLandInAskRulesOnly` / `writeToolsStayAskUnderFullAuto`; added `SandboxSafetyFloorGuardTest.floor6WriteEditAreConfirmGatedAndNoDeleteRenameModelToolsExist` (delete / rename / move / create folder go exclusively through web HTTP endpoints and are absent from the model tool registry).
  - ⑦ Report disabled when disabled: `AssistantRuntimeGate.ready()` and `ToolRegistry`'s `execute` / `job_output` gates, `ToolRegistryGuardTest.runtimeGatedToolsStayUnregisteredByDefault`, `BareAgentSandboxProbeTest.noCommandExecutionToolIsRegisteredWhenTheRuntimeIsOff`; added `SandboxSafetyFloorGuardTest.floor7RuntimeOffHidesExecuteAndNoAlternativeExecutorIsRegistered`.
  - Sandbox outputs treated as untrusted: `RuntimeExecTool.copyBack` (symlink skipping, extension allowlist, per-file size limit, skipping originals and recording `originalsKept`, max 200 files per run); `RuntimeExecToolTest.aSymlinkMadeInsideTheSandboxIsNotFollowedWhenResultsComeBack` / `onlyTheFirstTwoHundredResultFilesComeBackAndTheRestAreCounted` / `aZipWrittenByTheScriptComesBackIntoTheSessionFolder` / `oneUnreadableResultFileDoesNotAbortTheWholeCopyBack`; added `SandboxSafetyFloorGuardTest.c5SandboxArtifactsAreUntrustedDataOnlyByExtensionAndNeverAutoExecuted`.

---

## 32. Brand and Logo: One "Berth D", Three Colors, Synchronized Across Four Places

**Current state**: SmartDock's logomark is "Berth D"—a D-shaped dock basin with a circular notch carved out of its right shoulder and an orange dot (the agent dot) resting at the center of the notch, symbolizing "berthing." The three brand colors are Ink Black `#111418`, Signal Orange `#F25A1E`, and Cream White `#F7F3E8`. The same contour geometry (on a 64-unit grid) appears in four places, and changing one requires updating the other three in lockstep: the in-app mark `frontend/src/components/BrandMark.vue` (workbench top bar; Ink Black on light backgrounds and Cream White on dark backgrounds, switched via `--brand-ink` across the two dark themes), the browser tab icon `frontend/public/favicon.ico` (on an Ink Black rounded-square backing in four sizes: 16 / 32 / 48 / 64), the documentation page icon `docs/images/brand-mark.svg` (vector version with the same rounded-square backing), and the wordmark `docs/images/wordmark.svg` (Space Grotesk 700 converted to outlines as a single path).

**Why**: In the previous version ("an S-slit milled inside a D with a coral block resting on the corner"), scaling down to 16px reduced the S-slit to fewer than 2 pixels, forcing a separate simplified variant; meanwhile, the browser tab icon used a near-black square backing that was barely visible against dark tab bars. Per the 2026-12-20 sign-off receipt (Q1-1 / Q2-1 / Q3-1 / Q4-1), we switched to "one bold shape + one bright accent": a single drawing across all sizes without size-based switching; contrast ratios reach 5.5:1 between Signal Orange and Ink Black, 3.0:1 against Cream White, and at least 12.8:1 for the primary shape on dark backgrounds.

**Trade-offs**:
- Against light canvases the orange dot achieves only 2.8–3.2:1, serving as an accent rather than the primary shape: surfaces requiring recognition at a glance (browser tab icons, community avatars) always use the Ink Black rounded-square backing.
- The three brand colors are restricted to brand assets and do not enter the UI color palette: primary colors and chart colors in the workbench and enterprise admin console do not change with them.
- Because the wordmark is an outlined path, changing text or kerning requires re-exporting the artwork; the font file itself (Space Grotesk by Florian Karsten, SIL Open Font License 1.1) is not distributed with the repository.

**Read before modifying**:
- Synchronization across the four locations and values across the two dark themes are pinned by `frontend/src/assets/styles/brandInk.test.ts`: contours, fallback colors, `--brand-ink`, and the content fingerprint of the browser tab icon—updating one while missing another turns the test red.
- The corner radius of the rounded-square backing is 23% of its side length (14.72 on the 64-unit grid); mark-to-backing scale is 75% for browser tab and documentation icons, and 68% for community avatars.
- The logo slots in the top-left corner of the five official README diagrams (`docs/diagrams-src/formal/*.html` exported to `docs/images/*.png`) reference `docs/images/brand-mark.svg` directly rather than storing a duplicate contour: after updating the logo, simply re-export the PNG files (`node build-formal.mjs`); this reference is likewise pinned by tests.

---

## 33. Experts: Frozen Only Upon Approval, Only the Frozen Snapshot Is Honored

**Conclusion**: An "Expert" is a session configuration with a publishing workflow—covering persona, optional model and reasoning tier, and tool scope. An administrator creates a draft, and once someone with review permission approves it, members of the same tenant can select it in chat to start new tasks. Experts share the same table (`assistant_subagent_def`) as "delegated sub-agents," distinguished by whether `publish_status` is null/empty; an expert neither dispatches sub-tasks nor spins up a separate service—it simply swaps the assembly of the main session.

**Current state**:
- There are only five states along a single workflow track: Draft → Pending Review → (approve) Shared / (reject, reason required) Rejected; Pending Review can be withdrawn; Shared ↔ Disabled; only Draft and Rejected can be deleted. At the exact moment review is "approved," the configuration is frozen into a snapshot (canonical JSON + sha256, stored in `published_snapshot` / `snapshot_sha256`, incrementing `version` by +1).
- Invocation honors only the frozen snapshot: on the first message of a new task, the session records `expert_id`, and every subsequent turn assembles from that snapshot while verifying its sha256. If the expert is later edited or disabled, active tasks are unaffected; the same applies if it is later deleted (only Draft and Rejected experts can be deleted; a previously published expert must first be edited and rejected, or edited and withdrawn back to Draft, before deletion), and older tasks continue running against that snapshot.
- Saving edits to a Shared / Disabled expert transitions it back to Pending Review: before approval, members cannot select it (it disappears from the roster and picker) while active tasks remain unaffected; once approved, both new tasks and already-open tasks switch to the new version starting from their next message—swapping persona, tools, model, and reasoning tier together as a whole unit (the snapshot segment is part of the assembly fingerprint; see "Read before modifying"). The database retains only the latest snapshot rather than pinning older tasks to historical versions indefinitely. Disabling and re-enabling do not require re-approval.
- Edit access reuses `smartdock:assistant:subagent:edit` without introducing a new role; only one new permission string `smartdock:assistant:expert:review` is added. Anyone with edit permission can modify any expert in their tenant, not just ones they created; review performs no ownership check, so an author who also holds review permission can approve their own submission (see Trade-offs). Regular members have read-only + invocation access; self-service creation by members is not open in Phase 1.
- Three preset experts (Contract Review / Weekly Report Assistant / Policy Q&A) are idempotently seeded via `(tenant_id, slug)` without overwriting rows modified by the tenant; tenants created at runtime are seeded upon their first read of the expert list.
- Expert sessions read `AGENTS.md` from the session folder as usual with no toggle (following ZCode's approach, `injectConventions` governs only delegated sub-sessions). Tool scope has three tiers: All / Read-Only (a static allowlist rather than relying on risk levels in tool metadata) / Custom Allowlist; the final toolset is "snapshot allowlist ∩ registered tools pruned by role and tenant gates," strictly subtractive and never additive. Custom allowlists omit self-service skill reading (removing both the skill catalog in the system prompt and the skill-reading tool)—that skill-reading tool is registered dynamically by the framework whenever it assembles a prompt and does not appear in the selectable roster, so including it would effectively bypass the allowlist.
- The same state is intentionally labeled four different ways across four surfaces: the bottom of roster cards reads "Enabled · Available within tenant" (telling members whether they can use it), the toggle inside the detail modal reads "Enabled / Disabled", the badge in the "My Experts" list and the footer of the detail view read "Shared", and error messages plus the state machine use "Published" (referring to the publishing action).
- Because Snowflake IDs exceed JavaScript's safe integer limit, expert IDs are always serialized and compared as strings (frontend type `number | string`, looked up uniformly via `String(id)`).

**Why**: Experts are shared tenant-level configurations where a broken edit by one person affects everyone using that expert, so modifications require review gatekeeping; meanwhile, "an active task should not change personality mid-conversation" is a user's most basic expectation of a reusable assistant, so runtime execution honors only the frozen snapshot. No new role is introduced because default tenant administrators and platform administrators already hold both edit and review permissions, and adding another role would only impose an extra configuration step on small teams.

**Trade-offs**:
- Authors can approve their own submissions: organizations with a single administrator have no second person to review, so this path is intentionally left open for them; enforcing separation of duties requires custom roles and not granting "review permission" to everyone.
- Custom roles with "review permission only and no edit permission" currently cannot see experts pending review (the list filters by edit permission), so a "pure reviewer" role is not supported yet.
- Once deleted, an expert can no longer be selected for new tasks, but rows that were previously published and bound to existing tasks cannot be physically purged: every turn of those tasks still reads its frozen snapshot (which is why soft-deleted rows are kept). Only when a row truly cannot be found (nonexistent or belonging to another tenant) does the system report "Expert configuration does not exist; unable to continue session," never downgrading to a regular session.
- Editing a Shared expert temporarily removes it from members' view (returning it to Pending Review), so even minor fixes like renaming must wait for review; to "let members keep using the current one while preparing changes," create a separate expert instead. Once a revision is approved, all active tasks using it switch to the new version on their next message; keeping older tasks permanently on an older version would require recording the bound version per session and retaining historical snapshots (a separate topic).
- The snapshot records only the model configuration ID without copying keys: if the model specified by an expert is later disabled, deleted, or its key becomes invalid, tasks using that expert fail directly with an error rather than silently switching to another model (regular tasks fall back to the default model when the chosen model fails, whereas expert tasks have no such fallback).
- When opening an older task, the expert tag on the input box displays that expert's current name and color. When the expert is no longer on the list visible to the current account (members see only Shared experts, not Disabled / revision Pending Review / Rejected / Draft ones, and nobody sees deleted experts), the tag shows a generic "Expert" label while the task itself runs normally. Showing the original name in that scenario would require returning the expert's display name from the session endpoint (querying soft-deleted rows included), which is a separate topic.
- Expert definitions and review logs are tenant-level configuration and audit data, excluded from "personal data erasure" and single-user deletion workflows; they are deleted together when the tenant is closed. Deleted authors appear as "Unknown" in the pending-review list.

**Read before modifying**:
- All state-machine rules live in `support/ExpertStateMachine.java`, and any illegal transition returns 409; write paths live in `service/AssistantExpertWriteService.java`, where edit / review / enable-disable all carry conditional updates on `lock_version` and return 409 "This expert has been modified by someone else; please refresh and try again" on mismatch (displayed in the edit form as "Someone just modified this; please refresh and try again," including the submit step of "Save and Submit for Review" in the form; review, enable/disable, and submit/withdraw in the "My Experts" list show the backend message verbatim).
- The frozen field set, canonical JSON, and sha256 logic live in `support/ExpertSnapshotCodec.java`: adding a field to the snapshot requires updating both canonicalize and `ExpertSnapshotCodecTest` simultaneously, or existing snapshot verification will fail.
- Which tools are granted by "Read-Only" is defined by a static list in `AssistantAgentFactory` (`PLATFORM_READ_ONLY_TOOLS` / `expertReadOnlyToolNames`): when adding a new read-only tool, update both that list and `AssistantAgentFactoryExpertToolsTest`—do not change it to derive dynamically from risk levels.
- Expert rows must never leak into the task-dispatch catalog: `JdbcSubagentDefCatalog` and sub-agent listings filter by whether `publish_status` is null/empty (legacy write-path SQL includes `AND publish_status IS NULL`), guarded by `AssistantSubagentDefExpertGuardTest` / `SubagentSqlContractTest`.
- Binding validation (same tenant + Shared + has snapshot) lives in `AssistantExpertService.bindExpert`; runtime validation lives in `verifySnapshot`. Failure at either check throws an exception rather than silently downgrading to a regular session—quietly swapping back to the regular assistant after a user explicitly picked an expert is the hardest kind of bug to spot. When `verifySnapshot` misses among non-deleted rows, it queries again including soft-deleted rows solely so historical sessions can continue (new bindings go through `bindExpert`, which rejects soft-deleted rows); guarded by `ExpertSnapshotCodecTest.服务校验快照_专家已删除但冻结快照完好_历史会话继续按快照运行`.
- Avatar color `color` is a request-body field (persisted to the database only after the 2026-12-22 final review; previously clicking in the form only updated the preview): it accepts only `#rrggbb` and converts to lowercase; omitting it uses default blue on create and keeps the original color on edit; any other format returns 400. The three presets take positional colors (Contract Review orange `#d97706` / Weekly Report Assistant green `#1f8a5b` / Policy Q&A purple `#7c3aed`). Before rendering an avatar, the frontend validates the value (falling back to expert default blue `#2f5fd0` if invalid, not a theme color token) and automatically darkens it for white-text contrast ≥ 4.5:1 (`expertAvatarSafeColor`, preserving hue, up to 60%); the second gradient stop mixes 28% toward pure black (never mixing the theme text color `--app-text`, so light and dark themes render identically with white-text contrast ≥ 4.5:1 in both)—the database and snapshot always store the raw color value, and form swatches render with the same rule.
- Clicking "Save and Submit for Review" on a Shared / Disabled expert invokes only save on the frontend—saving alone transitions it back to Pending Review, and firing an extra submit would trigger a 409. Only Draft / Rejected / newly created experts run the two-step "save + submit."
- Both ends of the assembly fingerprint must share the same derivation: the factory build side (`AssistantAgentFactory.create`) and comparison side (`AssistantRuntimeContextResolver.currentAssemblyFingerprint`) use the same formula—tenant configuration + effective model window for the current turn + web-access availability bit + module version + expert snapshot segment (`ExpertAssemblyPolicy.assemblyKey`: extracting only fields that participate in assembly into a sha256 digest, excluding raw persona text). When an expert pins a model, compute using the expert's model—do not revert to the user's default chain (which would mismatch and rebuild on every message); changing assembly-relevant fields in the snapshot requires updating `assemblyKey` in sync.
- Fetching the expert snapshot each turn (`applyExpertThinkTier`) runs after "deducting daily turn quota + persisting user message / RUNNING run": any failure must conditionally finalize the current run and refund the turn before throwing—do not move it outside compensation; business exceptions are rethrown verbatim, while database failures map to a generic 503 "Expert configuration is temporarily unavailable; please try again later" without leaking raw database errors to the frontend. Database failures while reading the session row proceed as unbound (preserving default session behavior), whereas sessions genuinely bound to an expert terminate fail-closed at the agent-construction step.
- The self-service skill-reading toggle is `ExpertAssemblyPolicy.skillSelfService`, applied via the fifth constructor parameter of `AssistantSkillGateMiddleware` (off = neither registers the skill-reading tool nor appends the skill catalog). It defaults to on, leaving regular sessions unaffected.
- Batch enable/disable deduplicates `ids` (preserving order), so the same ID never appears in both `ok` and `failed`.
- Models specified by an expert are resolved by ID and throw immediately when invalid (`AssistantModelFactory.resolveConfigById`): do not change this to fall back to the default chain.
- DDL and permission seeds: `backend/script/sql/baseline/01_schema.sql` (tables and columns), `02_reference.sql` (permission key `smartdock:assistant:expert:review`), `03_identity.sql` (built-in sub-agent seeds with source markers), `04_role_menu.sql` (role grants), and incremental migration `migration/20261221_expert_autoread.sql`; table changes must update both `deploy/sql/initdb/` and `deploy/sql/verify-schema.sql` in sync (pinned by `DeploySqlSyncTest`).
- The form has no "Inject Workspace Conventions" toggle: that field has no effect on expert sessions and is omitted from the UI.

---

## Going Deeper

| What You Want to Explore | Where to Go |
|---|---|
| Code structure and module boundaries | [Architecture Design](architecture.en.md) |
| Data model and integration protocol of the Profile Engine | [Profile Engine Deep Dive](profile-engine.en.md) |
| Agent assembly chain and event protocol | [Agent Engine Deep Dive](agent-engine.en.md) |
| Options considered and trade-offs for specific decisions | [Decision Record Index](decisions/README.en.md) |
| What comes next and explicit non-goals | [Roadmap](roadmap.en.md) |
