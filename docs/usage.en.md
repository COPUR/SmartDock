[中文](usage.md) | **English** | [Türkçe](usage.tr.md)

# SmartDock User Guide

Walks through every feature entry point by following a full day across three roles.

## 0. Login

**Fresh Production Install**: There are no accounts in the database. Open `http://<host>/bootstrap` in a browser and use the
`SMARTDOCK_BOOTSTRAP_TOKEN` configured during deployment to create the first owner; a password change is enforced on first login.

Upon first login or after an administrator resets a password, you must change the password first (the password-change gate has no close button); once updated, the server revokes all sessions for that account
(including the current session) and returns the page to the login screen to sign in again.

**Demo Database** (loaded with `05_demo_data.optional.sql`) is the only environment with the demo accounts below, all using the password `admin123`:

| Account | Role | What They See |
|---|---|---|
| `admin` | Super Administrator | All menus |
| `user001` | Member (Zhang San) | To-Dos / Messages / Dashboard + AI Assistant |
| `user002` | Member (Li Si) | To-Dos / Messages / Dashboard + AI Assistant |
| `user003` | Member (Wang Wu) | To-Dos / Messages / Dashboard + AI Assistant |

### 0.1 Deployment Mode and Business Modules

Accounts with Workspace permission land on the Agent Workspace (`/agent`) by default after login, while all other accounts land on the Enterprise Console; the Workspace handles daily conversations and settings pages (`/agent/settings`), whereas the Enterprise Console serves as the sole heavy-duty admin console and specialized business portal, with one-click switching in the top-right corner of both.

- **Deployment Mode**: Solo (single user) / Shared (small team) / Org (organization), viewed and modified under Workspace Settings → Deployment Mode.
  It only controls which administrative entry points are displayed, without changing code or migrating data; upgrades can be done at any time, while downgrades run step-by-step checks (member count, tenant count, and roles other than owner—proceeding only when every check required for the target mode passes).
- **Business Modules**: Five modules—Profiling / Billing / Risk Control / Tasks / File Security—all disabled by default on fresh installs, leaving only the core.
  The owner or a Platform Administrator toggles them in the Enterprise Console under "Platform Operations → Platform Settings → Business Modules"; menus for disabled modules are hidden, and old links land on a "Feature Not Enabled" page.
  Toggles take effect immediately without deleting data, every toggle action is audited, and you can restore the combination prior to the last "Disable All" action (if modified again afterward, modules must be re-enabled manually).
  Members have read-only access and can copy a request template to send to the owner; upgrading an existing database backfills toggle states according to current entitlements.

## 1. A Day in the Life of a Publisher (Administrator / Team Lead)

### 1.1 Create and Publish a Task
1. Go to "Task Center → Task Management" → **New Task**;
2. Enter the title / description / due date; under **Target Members**, enter member userIds (for demo accounts:
   `9100000001,9100000002,9100000003`, comma-separated; invalid IDs will be rejected);
3. Add rows under **Submission Fields** as needed: field name + type (Text / Number / Date / Single Select / Multi-Select) + whether required;
   for Single Select / Multi-Select, also enter candidate values (comma-separated);
4. Click "Save Draft" → a new row appears in the list (Draft status) → **Publish** → status changes to **Collecting**, and members receive a
   `新任务` in-app notification.

### 1.2 Collection Period
- Dual-perspective stat cards on "Data Dashboard": Tasks I Published (Draft / Collecting / Closed) and My Submissions (To Complete / Pending Review / Approved / Returned);
- Process pending submissions in "Review Queue": **Approve** or **Return** (returning requires a reason); **Trail** replays past decisions along a timeline;
- As soon as a decision is made, the submitter immediately receives an in-app notification (Approved / Returned).

### 1.3 Close a Task
Click "Close" when collection finishes; if there are in-flight submissions pending review, the system blocks closure until you finish reviewing them.

## 2. A Day in the Life of a Member

1. "My To-Dos" = tasks in Collecting status that I have not submitted or that were returned; click **Fill Out**;
2. The detail page renders the form according to the field definitions (with required-field validation); once submitted, it enters **Pending Review**;
3. Returned tasks reappear in To-Dos while the original version is preserved under "My Submission History"; revise and click **Submit New Version**;
4. Check notifications (new tasks / review results) in "My Messages" and click a row to mark it as read; the top-bar bell displays the latest 8 items + unread count.

## 3. AI Assistant (Floating Ball)

- Offers suggestions tailored to the current page + role (e.g., members ask "What are my to-dos?", publishers ask "Who hasn't submitted yet?");
- Streaming responses; supports follow-up questions and bookmarking frequent prompts;
- Web search and thinking tiers can be toggled next to the input box (available once an administrator configures the API Key).

### 3.1 Runtime Environment (Running Scripts)

"Run Scripts" is disabled by default. An administrator clicks "Re-detect" under "Management → Runtime & Storage" and, once all three steps turn green, enables
"Allow Assistant to Run Scripts"; after that, users can simply ask the assistant in a session to "run ... with a script".

- Scripts execute inside a disposable sandbox: non-root, mounting only files from the current session, time-limited / memory-limited, and torn down immediately after completion;
- Isolation capabilities differ between the two routes: the local Docker route provides `--network none --read-only`, non-root execution, dropped capabilities, no privilege escalation, and a process limit of 128; the OpenSandbox service route (open-source project [OpenSandbox](https://github.com/opensandbox-group/OpenSandbox), Apache-2.0) runs non-root (via a pinned image) with zeroed system privileges, 1 CPU / 512 MiB, and a process limit of 4096, but without network disconnection or a read-only root filesystem. The "Hardening Checklist" on the page labels each route accurately, and high-risk scripts should still be reviewed manually;
- Under the default "Ask First" tier, write operations (editing files, sending messages, etc.) go through a confirmation card and require explicit approval just like standard tools; switching to the "Autonomous" tier directly allows writing / editing files, while the "Full Access" tier auto-approves only the remaining write-class tools (the 5 tools `write_file` / `edit_file` / `list_files` / `doc_toolbox` / `execute` always pop up a confirmation card in every tier; legacy tiers `fileauto` / `auto` / `once` remain compatible);
- When the toggle is on but the status is not "Available", the attempt is immediately marked as not executed and **will never fall back to local execution on the backend host**.

For deployment (Windows Docker Desktop + native backend / Linux Docker Compose), firewall rules, the six isolation walls, and troubleshooting:
see **[sandbox.md](sandbox.en.md)**.

### 3.2 Extension Marketplace and Pending Files

- **Extension Marketplace** ("Extension Marketplace" in the Workspace left sidebar): three categories—Skill Packs / Connectors / Themes. Viewing the catalog requires only Workspace permission;
  Skill Packs and Themes are installed per tenant, with install / enable-disable / update / uninstall permissions gated by extension type; Connectors are platform-level,
  installed exclusively by a Platform Super Admin, and register as an MCP service disabled by default. Uninstalling preserves data (skill usage statistics and MCP call audit logs remain intact).
- **Pending Files**: No longer shown in the Workspace left sidebar (the `/agent/review-inbox` route is retained for existing deep links, and a minimal inbox remains even when the File Security module is disabled); the full review page is in the Enterprise Console under "Risk Control Center → File Review". Files intercepted by the upload inspection gate can be approved or rejected in the minimal inbox, accessed via the file-review list permission.

### 3.3 Appearance

The Workspace uses the fixed ZCode neutral color palette (the former Warm Paper / Cool Gray palettes have been removed, and legacy values are automatically normalized to ZCode); **the color palette applies only to the Agent Workspace**,
leaving the Enterprise Console and login page unchanged. The "Appearance" section on the Workspace settings page lets you choose a theme (System / Light / Dark, defaulting to Light);
Light / Dark remains a site-wide shared toggle.

### 3.4 Projects and File Panel

A project is a shared file space: multiple tasks can be attached under the same project, all sharing the exact same set of files; new tasks can inherit the current project.

- **Selecting a Project**: A blank new task displays "Select Project ⌄" on the top bar. Open the menu to search projects, pick an existing project (starting a new task inside it),
  upload a folder to create a project and start a new task, or choose "Work outside a project (ask only)". Once inside a project task, the top bar shows the current project name and
  "View Files", and you cannot switch projects directly—to change projects, click "New Task" to select again, or open a task under another project from the left sidebar.
- **Uploading a Folder**: Click the upload entry at the bottom of the menu or `+` next to the "Projects" header in the left sidebar, then choose a local folder to open a confirmation dialog: the project name defaults to the local
  folder name (1–60 characters, editable), and a precheck summary lists how many files will be uploaded, total size, the 50 MB quota cap and remaining space, plus how many files were skipped and why
  (hidden files, deeper than 3 levels, unsupported types, single file over 10 MB, over quota, etc.); duplicate project names trigger a warning without blocking. After clicking "Create and Start Upload",
  the upload dialog can be minimized without locking the page, and progress syncs across the top bar of the input area, the project row in the left sidebar, and the right-hand file panel; failed items stay in a list
  so you can retry only the failed ones; files with the same name become a new version (v2). **Only copies are uploaded, leaving the original directory unchanged; subdirectories are flattened.** If an empty folder is chosen or all files
  are skipped, the dialog displays "No uploadable files in the project" and lists the skip reasons.
- **Shared File Panel**: In a project task, the "Files" tab in the right sidebar displays "Shared Files Project Name · N", and all tasks under the same project see the same batch of files;
  preview, download, delete, and recycle-bin restore are supported, and modified files retain version history. Files written back by the assistant (summaries, file edits, generated outputs) also land
  here.
- **Left Sidebar Project Tree**: Click a project row to expand / collapse tasks; hovering (always visible on touchscreens) reveals "More / View Files / New Task"; hovering over the project name shows an info card
  (location "Project Folder", file count, total size, last updated time); each project displays 5 tasks by default, and clicking "Show More" expands 5 more at a time.
  Archived projects support read-only playback and can be restored at any time.
- **Project Icon**: Project row "…" menu → "Change Project Icon" opens a dialog with "Emoji / Icons" tabs supporting search, reset to default, cancel, or apply;
  once selected, the icon updates synchronously across the project row, info card, and input area top bar. Icons come from Unicode emojis and open-source Lucide icons (ISC License).
- **Quotas**: 10 MB max per single file, 50 MB per project (counted only once per shared directory), and 500 MB per account (including retained versions).

### 3.5 Experts

An "Expert" is a pre-configured assistant tailored for a specific type of work: a persona (role, boundaries, output requirements), an optional model and reasoning tier,
and an allowed tool scope. Experts are created by administrators and approved by reviewers; once approved, all members in the same organization can use them. The system ships with three built-in preset experts
(Contract Review / Weekly Report Assistant / Policy Q&A): administrators can edit them, cannot delete them, and edited presets will not be overwritten by the system.

- **Entry Points**: Click "Experts" in the Workspace left sidebar to open the Expert Directory (`/agent/experts`); click "Expert" above the chat input box to open the selector popover.
- **How to Use** (three ways, all applying only to new tasks):
  1. Click "Expert" in a new task's input box, find one by category, and click it (a small badge for that expert appears on the input box; click `×` to remove it),
     then send your first message and that expert takes over the task;
  2. Hover over a card in the directory and click "Summon" (shown as "Use" for members) to return to a new task with that expert attached;
  3. Click a card to view details: summary, sample prompts (each with a copy button), and system prompt (full text visible to the author and administrators); for shared and enabled experts,
     "Summon" (shown as "Use" for members) also appears below the name in the detail view.
- **Differences Between Expert Tasks and Regular Tasks**: An expert task runs on "the configuration frozen at the moment of review approval". Editing an expert requires re-review:
  before re-approval, already open tasks are unaffected (continuing with the previous configuration); once approved, starting from the very next message, both open tasks and new tasks
  switch to the new version together (persona, tools, model, and tier update atomically without mixing old and new). Reading `AGENTS.md` in the current project folder, uploading files,
  and using projects and the file panel all work the same as in regular tasks. You cannot switch experts in an ongoing conversation: picking another expert in the selector prompts "Switching experts will start a new session".

**Who Can Do What**

| Role | Capabilities |
|---|---|
| Regular Member | View enabled experts in "Expert Center" and use them in chat; directory page shows "Member View · Read-Only Use"; cannot create, edit, or review |
| Administrator (with "Sub-agent" edit permission) | Create, edit, submit for review, withdraw, disable / enable (including batch), and delete drafts; can modify any expert in the organization, not just their own |
| Reviewer (with "Expert Review" permission) | Approve or reject under "My Experts → Pending Review"; rejections require a reason (up to 500 characters) visible to the author |

Phase 1 does not allow regular members to create custom experts. By default, both "Tenant Administrator" and "Platform Administrator" hold edit and review permissions,
while the "Member" role holds neither. A custom role granted only review permission without edit permission currently cannot see the "My Experts" entry and therefore cannot access
"Pending Review"; to review experts, grant edit permission to that role as well.

**Lifecycle & State Transitions**

- Draft → "Save and Submit for Review" → Pending Review → Reviewer clicks "Approve" → **Shared** (visible and usable by members in the directory and selector);
  Reviewer clicks "Reject" → Rejected (with reason stated; the author can revise and resubmit).
- While Pending Review, the expert's author can click "Withdraw" to return it to Draft.
- Editing and saving a Shared / Disabled expert moves it back to Pending Review: members cannot select this expert until re-approved, while tasks already running with it continue unaffected.
- Shared ↔ Disabled (directory card footer reads "Enabled · Available to Tenant" / "Disabled", and the toggle in the detail modal reads "Enabled / Disabled"):
  once disabled, members can no longer see or select it, while existing open tasks continue as normal; re-enabling does not require re-review. When an administrator clicks a disabled expert in the selector, it is automatically enabled first and then selected.
- Only Draft and Rejected experts can be deleted, and deletion is irreversible. A deleted expert disappears from the directory and selector; if it was previously published
  and tasks are already using it, those existing tasks continue as normal (using the configuration from that time), though new tasks can no longer select it.
- **Expert Badge on the Input Box When Opening an Old Task**: Displays the expert's current name and color; when the expert is no longer in the list visible to you
  (members only see Shared experts, not Disabled / revised Pending Review / Rejected / Draft ones; nobody sees deleted experts), the badge displays a generic "Expert" label while the task itself continues normally.
- **Create / Edit**: Click "+ New Expert" in the top-right corner of the directory page. Name and persona are required; category, avatar color (8 preset swatches), tags,
  sample prompts, summary, model, reasoning tier, and tool scope (All Tools / Read-Only Only / Custom Allowlist) are all optional. "Save Draft" saves without submitting
  so members cannot see it; "Save and Submit for Review" sends it to reviewers. When editing a Shared / Disabled expert, a banner at the top of the page warns
  "Saving will return this expert to Pending Review, making it temporarily unavailable to everyone until approved".
  When "Custom Allowlist" is chosen, the assistant carries only the checked tools and will not browse the skill library on its own (both the skill catalog and skill-reading tool are omitted);
  if you want the expert to work using skills, choose "All Tools" or "Read-Only Only". Compared to sub-agents, experts have one additional selectable tool—"Document Toolbox"
  (processes Word / Excel / PPT / PDF, prompting a confirmation card every time)—which comes enabled on all three built-in preset experts.

**Directory Page**: The search box finds experts by name, summary, or tags, alongside "Source (Preset / Custom)" and "Category" filters; administrators get three extra controls:
a "Status" filter, "Batch Actions ▾" (Batch Disable / Batch Enable, reporting "Succeeded: N, Failed: M" with item-by-item failure reasons),
and the "My Experts" tab (Created by Me / Pending Review). If two people edit the same expert concurrently, the second person to save sees "Someone else just made changes. Please refresh and try again"
(this is the wording inside the edit form, used across the entire "Save and Submit for Review" flow in the form; the exact backend message is "The expert has been modified by someone else. Please refresh and try again", which is shown as-is during review, enable/disable, and submit or withdraw actions in the "My Experts" list)—simply refresh and reapply your changes on top of theirs.

## 4. User Profiling and Data Analytics

Four entry points under "Profiling & Analytics" (starting from 2026-12-11 UI Batch 1: Studio / RFM / Segmentation returned to top-level navigation; Engine Operations merged into "System → Runtime Monitoring"):

| Menu | What It Does |
|---|---|
| Data Analytics | Usage Overview / Pages / Funnels / Retention / Usage Details, reading real business events |
| User Profiles | View the organization-wide member roster and profile details (latest score + historical trend per dimension, listing even users with zero recorded actions); in-page "Low-Score Review" drawer inspects subjects below the threshold to confirm / dismiss, with configurable review threshold and "Auto-Record Behavior" toggle |
| Profile Studio | Governance of dimensions / weights / coverage |
| Profile RFM / Profile Segmentation | Model execution & tiering / dynamic and static tag segmentation |

Engine Operations (data replay / retention period / identity merge, engine health inspection, and the 3-in-1 recalculation + protocol Schema / test send tool) and Compliance Center have been merged into "System → Runtime Monitoring".

Profiling and Analytics read from the same unified system of record (`profile_event.source = 'dcs'`). When integrating order, supply chain, engineering, or other systems,
business code simply emits events directly to the event protocol, and dimensions / models / segments take effect uniformly across all business events.

(Effective 2026-10-28 single-source cutover) Page-level "Business Source" switching and the "Source Management" entry have been retired: the source dropdown no longer appears on profile pages;
historical multi-source data remains retained by source and readable.

### 4.0 Integrating Profiling into Your System

See **[profile-integration.md](profile-integration.en.md)** for the full integration guide (5 steps to mount the module, event ID conventions, general 4-step design method + multi-scenario cheat sheet, and 6 common pitfalls); the built-in "Task Forwarding" demo module serves as the official reference implementation. Three key takeaways:

- Integration = inject `ProfileEventPublisher` into business code to emit events (same-repo Java module); non-Java projects backfill via CSV under "Data Analytics → Data Import", writing into the exact same event ledger;
- Once emitted, subjects appear on the User Profiles page immediately, **but scores require configuring dimensions in "Profile Studio" first**: until configured, no score is shown and subjects are labeled "Scoring rules not configured" (never faking a default score of 50)—pick one of the template cards (Activity / Completion Rate / Content Consumption / Churn Risk) to prefill with one click and swap in your own event names;
- To validate payload format first: go to "System → Runtime Monitoring → Engine Operations → Engine Management → Test Send", paste a JSON event array to send a test event, then click "View Result on Profiles Page".

## 4.1 Data Analytics Center

"Profiling & Analytics → Data Analytics": the traffic-side view of the same event ledger, where the first tab is **Data Import** and the remaining tabs are analytics views:

| Tab | What You Can View |
|---|---|
| **Data Import** | Offline CSV backfill (up to 5,000 rows, idempotent by eventUid) + global overview (direct read across business sources in the event ledger); external website tracking integration was removed on 2026-10-23 |
| Usage Overview | Visits / users / sessions / new colleagues / single-page exit rate / average duration + trends + device / browser (page-view metrics populate only for data with page-tracking instrumentation) |
| Pages & Search | Page views / users / sessions / share, top search terms, event distribution |
| Path Analysis | Page-to-page flow paths (entry / next / exit pages) and step breakdown |
| Activity Analysis | Daily active visitors and event volume trends |
| Conversion Funnels | Built-in "Visit → Search → Sign Up" funnel; create / edit / delete custom funnels; calculated by visitor sequence and time window |
| Retention | 7/14/30-day return-visit cohort heatmap grouped by first-seen date |
| Usage Details | Session list (filterable by device / browser / single-page exit) + event timeline drawer |
| Custom Analytics | Free combination of 11 dimensions × 4 metrics (page views / users / sessions / events) |
| Real-Time Dashboard | Event stream and active users over the last 5 minutes |

Demo data: after starting the frontend and backend, run `backend/script/demo/seed-internal-ops-demo.js --days 30`
(internal collaboration storyline: 30 days of logins / publishing / submissions / reviews across 4 real users; uid prefix `demo-io-`,
repeatable **within the same day** and idempotent by eventUid; before replaying across days or switching `--days`, purge old demo events by the `demo-io-`
prefix first and then rerun—otherwise uids stay identical while content drifts), then click "Data Analytics → Rebuild Rollups".
Business systems integrate via the event protocol (`ProfileEventPublisher`), while offline data uses "Data Import → CSV Backfill".

## 5. Advanced Administrator Configuration

- **AI Providers**: In the Enterprise Console under "Platform Operations → Platform Settings → AI Models & Keys", enter each provider's base_url + API Key (the first step after installing the system),
  then maintain model pricing and credit packages;
- **Changelog**: Menu "Changelog", database-driven (`dcs_changelog`). Writable by Super Admins: save as draft first,
  then click "Publish" to make it externally visible and notify administrators of target tenants; re-editing a published release notifies only newly added tenants without spamming existing ones.
  Regular roles have read-only access to releases that are "Published and include the current tenant";
- **File Security**: OSS uploads automatically pass through guards (macros / spoofing / sensitive words), sending flagged items to the "File Review" queue;
  allowlists and category exemptions are configured in the Risk Control Center;
- **Notification Idempotency**: Business notifications carry a dedup_key so duplicate events never spam users;
- **MCP External Tools**: See §5.1.

### 5.1 MCP External Tools (Integration and Demo)

**What It Is**: Tools from external MCP (Model Context Protocol) services that can be invoked inside assistant conversations;
`backend/mcp-demo/weather-server.mjs` is the built-in demo service (weather lookup + follow-up elicitation for missing city), zero npm dependencies,
requires node ≥ 18, using STDIO transport (communicating over child-process standard input/output).

**Server Configuration Properties** (application.yml, all with defaults):

| Property | Default | Description |
|------|------|------|
| `smartdock.mcp.allowed-dirs` | Empty (disables STDIO registration) | Allowed directories for STDIO scripts (absolute paths, comma-separated, prevents directory traversal) |
| `smartdock.mcp.allowed-http-hosts` | `localhost,127.0.0.1` | HTTP transport host allowlist |
| `smartdock.mcp.elicit-timeout-seconds` | 300 | Max wait time for user reply to a tool elicitation prompt (60–540, clamped = out-of-range values are capped to bounds) |
| `smartdock.mcp.tool-budget-seconds` | 120 | Per-invocation execution budget for the tool call itself (excluding elicitation wait time) |

**Registration Steps** (AI Assistant → Capability Center → MCP):

- STDIO example: select transport type STDIO, command `node`, script path
  `["<repo-root>/backend/mcp-demo/weather-server.mjs"]` (JSON array; script must reside within allowed-dirs);
- HTTP example: select transport type STREAMABLE_HTTP, service URL `http://127.0.0.1:3000/mcp`
  (host must be on the allowlist); enter authentication headers in the "Request Headers" JSON object (values are stored encrypted; list view shows key names only);
- After saving, turn on "Enable Immediately"; tool-name collisions reject the entire service.

**Demo Verification**: Ask in chat "What's the weather like in Beijing today?" → assistant invokes the weather tool → "Capability Center → Audit → Tool Call Logs"
shows CALL_OK; when the `ask_weather` tool is missing a city, it pops up an "Elicitation Card" (pick a city / add notes), and once submitted, the tool
resumes execution without interrupting the conversation; if unanswered before timeout, it closes automatically and logs ELICIT_TIMEOUT.

**Offboarding Drill**: Turning off the service's "Enabled" switch under "Capability Center → MCP" (or stopping the server process directly) = subsequent new sessions
will no longer mount it, while ongoing conversations remain unaffected; setting the `mcp:<service-name>` row to off in the tool toggle matrix disables it for the current tenant only.

**Security Boundaries**: STDIO permits only node + directory allowlist; HTTP host allowlist; request header values are persisted with AES encryption,
echoed back as key names only, and admin logs omit request bodies; the pilot accepts only read-only services (read_only is always 1), write-tool annotations
(readOnlyHint=false or write-type services) automatically route to a confirmation card; invocations are rate-limited to 30 calls/min/tenant; all actions are audit-logged
(five categories: mount/invocation/rate-limit/clarification), and audit logs are retained for 90 days before automatic cleanup.

**Known Limitations**: The STDIO runtime supports only node and does not support request headers; multiple rounds of clarification within a single invocation share the same budget;
clarification cards are lost after a page refresh (with automatic closure on timeout as a fallback); the tool toggle matrix operates at the service granularity (mcp:service-name),
not at the individual tool granularity; tools without a declared readOnlyHint annotation are allowed by default under read-only services (fixed at 1 in the pilot)
— before enabling write-type services, annotations must be verified service by service (annotations are self-declared by services, and the master safeguard against false declarations is scheduled for a future release);
the request header encryption key is published with the open-source code, with a protection scope of "obtaining the database does not expose the plaintext", and externalizing the key into configuration is already tracked as an open item.

## 6. Frequently Asked Questions

- **Login prompt indicates clientid is empty**: Log in using the built-in login page; when calling the API directly, include the same clientid request header as the frontend.
- **Uploaded attachments do not enter review**: Check the master file security switch and category configuration (see §4 of the architecture document for the evaluation order).
- **AI Assistant does not respond**: First enable at least one provider and configure its Key in the AI configuration.
