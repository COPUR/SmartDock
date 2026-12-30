[中文](AGENTS.md) | **English** | [Türkçe](AGENTS.tr.md)

# AGENTS.md

This file provides guidance to AI coding agents when working with code in this repository. It is modeled after the file of the same name in the internal parent repository (read-only; the parent repository location is recorded only in `.workshop/` internal documentation and must never be committed to git) and adapted to reflect the actual state of the smart-dock open-source edition.

## Project Overview

SmartDock frontend — Vue 3 + Vite + Element Plus + TypeScript admin console, paired with the backend `../backend` (Spring Boot 3.5 + Java 21).

Tech stack: Vue 3 (Composition API + `<script setup>`), Vite, Element Plus, Pinia, TypeScript, UnoCSS, Axios, ECharts.

Node >= 20.19.0 required.

## Build & Run

- **Dev server**: run `npx vite --port 5188 --host` **directly** — ⚠️ do not use the npm run dev script (known to hang on this machine); **the frontend port is standardized to 5188** (there is no 5189 convention), leaving port 80 for other windows
- **Production build**: `npm run build:prod` (must pass before delivery)
- **Lint**: `npm run lint:eslint` / `lint:eslint:fix`; **Format**: `npm run prettier`
- **Unit tests**: `npm run test` (Vitest, `vitest.config.ts`) — existing tests focus on the assistant API client (`api/**/assistant/aguiClient.test.ts`) and the AI assistant component (`components/*Assistant*/*.test.ts`); prioritize adding Vitest coverage for new pure-function logic
- **Component resolution guard**: `SHOTS_PASS=<demo-account-password> npm run check:components` — logs in and sweeps through all routes, failing if "Failed to resolve component" appears in the console (includes a positive control; requires both frontend and backend to be running). **Must be run after modifying the shell, template tags, or performing batch renames**: neither `build:prod` nor unit tests catch these errors, and a section of the page simply disappears — after the Batch 9 rename, shell `layout/index.vue`'s `<smartdock-assistant />` no longer matched variable `Assistant`, and the assistant floating ball silently vanished for 6 days. Parameterized detail pages are excluded from this sweep

## Auto-Import Behavior

`unplugin-auto-import` / `unplugin-vue-components` are configured, making the following **globally available without explicit imports**:

- Vue / Vue Router / Pinia APIs (`ref`, `useRouter`, `defineStore`…)
- VueUse (full `@vueuse/core`)
- Element Plus components and `ElMessage` / `ElMessageBox` / `ElNotification` / `ElLoading`
- Element Plus icons: `<i-ep-*>` mode

Type declaration files are generated at `src/types/auto-imports.d.ts` and `src/types/components.d.ts`.

## Backend Companion Project

The backend lives at `../backend`. When modifying frontend pages, you **must cross-check against backend contracts**:

| Frontend | Backend |
|----------|---------|
| `src/api/**/core/analytics.ts` | `ruoyi-profile-engine/.../analytics/query/AnalyticsController.java` |
| `src/api/**/core/profile.ts` | `ruoyi-profile-engine/.../profile/query/*Controller.java` |
| `src/api/**/core/task.ts` | Task Controller of the collection demo module `.../controller/` |
| Form model & rules | Backend BO fields + Validation annotations |
| Table columns / TS interfaces | Backend VO fields |
| DictTag rendering | `sys_dict_data` |

**Sync checklist**: new page → matching backend Controller + menu registration; field rename → keep BO/VO synchronized across form, table, and TS types; new permission string → `sys_menu` perms + `v-hasPermi`.

## Architecture

### Routing: Backend-Driven Dynamic Routes

Sidebar menus are delivered by `GET /system/menu/getRouters`; the permission store maps components via `import.meta.glob('./../../views/**/*.vue')`. In `src/router/index.ts`, `constantRoutes` is always present (login/register/401/404/home/profile, etc.).

### Request Wrapper (`src/utils/request.ts`)

- Bearer token + `clientid` header; **never use raw axios directly**
- Duplicate POST submissions with the same URL + payload within 500ms are blocked (keep this in mind during idempotency testing)
- Response `{ code, msg, data }`: non-200 triggers `ElMessage`; 401 triggers re-login
- File downloads use the exported `download()`

### Permission System

1. Route-level: `permissions`/`roles` arrays are filtered via `auth.hasPermiOr()`
2. Element-level: `v-hasPermi="['analytics:center:edit']"` — **three-segment permission strings**, wildcard `*:*:*`; do not hand-write permission checks

### Dictionaries

Cached in the Pinia dict store; rendered with `<DictTag :options>`.

## SmartDock Module Page Quick Reference

| Page | Path | Description |
|------|------|------|
| Profile Overview / Detail | `profile/{index,detail}.vue` | Entity list / ranking / detail |
| Profile Studio | `profile/studio.vue` | Dimension / weight rule CRUD, effective immediately |
| Scoring Model (RFM) | `profile/rfm.vue` | Model configuration / snapshots |
| Segmentation | `profile/segments.vue` | Rule-based segments + static lists |
| Low-Score Review | `profile/review.vue` | Review queue |
| Analytics Center | `profile/analytics.vue` | Traffic / pages / funnels / retention / visit details / custom analytics / data import (large multi-tab page) |
| AI Assistant | AI assistant component + `assistant` page | Docked drawer + sessions |
| Collection Demo | `mission/todo` page | Minimal closed loop for tasks / to-dos |
| Changelog | `changelog/index.vue` | Database-driven (`dcs_changelog`), see hard rules below |

API files live in `src/api/**` (core/assistant/…, with subdirectories containing `index.ts` and types).

### Pinia Stores

`user` / `permission` / `dict` / `settings` / `app` / `tagsView` / `notice` / assistant sessions, etc. — before adding new global state, check whether it can live in an existing store.

## Key Patterns

- Pagination: `<Pagination>` component, query parameters `PageQuery` (pageNum/pageSize/orderByColumn/isAsc)
- Forms: `el-form` + `:rules`, aligned with backend BO constraints
- Path alias `@` → `src/`

## Hard Rules for Charts & Styling

1. **ECharts renders at 0 size in hidden tabs**: always apply `lazy` to non-initial tabs, and create/resize chart instances only after activation
2. **Always use `:style` CSS objects for SVG styling**; never bind SVG presentation attributes via Vue attributes such as `:stroke`/`:opacity` (browsers scale the numeric values incorrectly, making elements visually invisible):

```vue
<!-- ❌ Forbidden -->
<line :stroke="color" :opacity="0.65" />
<!-- ✅ Correct -->
<line :style="{ stroke: color, strokeOpacity: '0.65' }" />
```

3. **Style, chart, and layout changes require visual verification**: actual computed style values + screenshots + visual inspection + regression across at least 2 data scales; attribute value ≠ rendered value
4. Overlapping curves with identical values are a data issue, not a styling issue — inspect the data before changing styles

## Style & Component References (Visual Anchors, Not Dependencies)

- **Vercel Geist**: <https://vercel.com/geist/introduction> — visual anchor for a "clean tech aesthetic": monochrome grayscale + a single accent color, 1px hairline dividers, and restrained patterns for buttons, inputs, and tables. When spacing, font sizes, or border colors for the shell and base components don't look right, measure Geist to set exact values. **Use it strictly as a visual reference — do not introduce any Geist dependencies** (our component library remains Element Plus).
- See `.workshop/plans/20261024-shell-redesign-board.html` for the full reference list (shadcn-admin, vue-pure-admin, Soybean, TDesign, Grafana, etc., categorized by style) and finalized decisions; admin UI typography and layout rules follow the measured medians from the local taste-skill (`design-taste-frontend`) `references/app-screens.md`.

## Changelog Hard Rule (Strict User Requirement)

**Every fix commit must add a plain-language entry (≤3 items) on the Changelog page and verify that it renders properly at the top of the page (including the "Latest Update" badge).** Procedure (database-driven, effective 2026-10-23):

1. Log in as super admin → System Support → Changelog → "New Version" (or "Edit" an existing draft for the current batch);
2. Follow `vX.Y.Z` for the version number; select the item type (Added / Improved / Fixed) and describe user-perceivable changes in plain language;
3. Under target organizations, check at least the current tenant (its admins are notified upon publishing), then save and publish;
4. Refresh the changelog page to confirm the version appears first with its badge, and verify that the "Recent Updates" card on the home page reflects it.

Data is stored in `dcs_changelog` (draft → published); frontend static data files are no longer modified. Any fix commit without a changelog entry is considered incomplete.

## Multi-Window Parallelism Discipline

Other windows may be concurrently modifying shell files (`index.html` / global styles / layout / changelog / AI assistant components / `vite.wave0.config.ts`) — **only git add the files you modified, never use `git add -A`**, and do not touch others' files.

## Known E2E Pitfalls (Must-Read Before Browser Verification, Ported in Full from Parent Repo Battle-Tested Notes)

### Login & Accounts

- On the login page, you must **first check "I have read and agree to the User Agreement"** before clicking "Log In"; "Login to Specific Organization" is a dropdown, not a button
- Switch accounts via the login page UI (clear localStorage → fill out the form → click Log In); setting the token directly via setItem is unreliable
- Clear `localStorage` before switching accounts

### Playwright / Browser Automation

- **Coordinate clicks (page.mouse.click) on buttons inside EP dialogs often fail** — prefer browser_find + browser_click with standard refs; inside run_code, use getByRole
- **Locator clicks on animated pages / the login page time out indefinitely** (background animations prevent element stability checks from ever passing, and even `{force:true}` cannot save it)
- **Real mouse events (CDP Input.dispatchMouseEvent / browser_click) are required to trigger EP interactions**; JS `el.click()` has no effect on most EP components. Detailed breakdown: for EP checkbox/radio, use `input.closest('label').click()` (JS click works); **clicking the label of a table row checkbox does not work — you must use evaluate to get the center of getBoundingClientRect and perform a coordinate click**; for native buttons (login/confirm), evaluate with `btn.click()` works directly
- **el-select dropdown options can be read without opening the dropdown** — popper elements remain mounted in body, so `querySelectorAll('.el-select-dropdown__item')` reads all options directly; when multiple dropdowns coexist, distinguish popper ownership by matching unique option text; selecting a value via evaluate `opt.click()` works
- Text matching with `wait_for` can produce **false positives** — assertions must verify specific text or numeric values rather than merely waiting for an element to appear

### Element Plus Component Behavior

- **el-dialog `@opened` can fire several seconds late** (waiting for animations) — use `watch(modelValue)` for initialization; when mounted via `v-if` with visible=true initially, you must use `{ immediate: true }` and define referenced functions **before** the watch (TDZ pitfall)
- **ElMessageBox confirmation dialogs are only completed after clicking "Confirm"** — skipping the click during flow verification is equivalent to canceling
- **After pagination, table `reserve-selection` emits a selection containing only the current page** — maintain the full selected set yourself and merge per page; never trust the selection returned by EP to overwrite the full set
- **`destroy-on-close` destroys only the dialog DOM, not the component's setup state** — manually reset selected sets and page numbers when reopening a dialog
- ECharts renders at 0 size in hidden tabs: always apply `lazy` to non-initial tabs (same as the chart hard rules above)

### Responsive Verification Criteria

- Breakpoint = **992px** (finalized shell responsive breakpoint); mobile verification at 390×844 must have no horizontal overflow

## Code Style

- `<script setup lang="ts">` + Composition API; define API request/response types with TS interfaces
- `noImplicitAny: false` (loose mode) — follow the existing non-strict style; do not enable strict on your own
- ESLint flat config (`eslint.config.ts`) + Prettier
- Displaying a `</script>` string inside an SFC must be concatenated with `'</' + 'script>'`, otherwise the Vue parser breaks

## Boundary with Backend Architecture Governance (2026-11-17)

- The backend's four-layer architecture is strictly a backend concern; do not mirror it on the frontend (do not create domain/gateway directories)
- Only touchpoint: Bo/Vo field additions or removals → sync TS types in `src/api/**`; API paths and permission strings remain unchanged
- This batch (Structure Batch 1) involves zero frontend changes and requires no frontend verification
