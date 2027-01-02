[中文](README.md) | **English** | [Türkçe](README.tr.md)

# Decision Record Index

This directory holds **design-phase decision snapshots**: why a change was made, what options were on the table at the time, what each option cost, and which one was ultimately chosen.

## First, What This Is and What It Isn't

- **What it is**: A working record that compares multiple options side by side before implementing a UI, interaction, or convention. Includes before-and-after visuals.
- **What it isn't**: Requirements docs, API documentation, or user guides. Current behavior is always governed by the codebase and the [Roadmap](../roadmap.en.md).
- **Why only these few**: Draft plans, temporary scripts, and internal environment details from day-to-day development do not enter the repository (they contain intranet addresses and local machine paths). Only decisions whose **conclusions have long-term reference value** are sanitized and archived here.

To understand "why a given convention works this way" rather than "which versions were discussed at the time," read [Design Trade-offs](../design-decisions.en.md).

## Index

| Date | Decision | Scope |
|---|---|---|
| 2026-10-26 | [Audit Wrap-up: How to Fix Missing Business Flows and Menu Items](20261026-audit-closeout-board.en.html) (8 questions, with 12 live screenshots) | Invite registration, OSS toggle permissions, role binding, demo data, schema validation |
| 2026-10-26 | [Fine-Tuning Inspection: What to Fix and How](20261026-polish-board.en.html) (9 questions) | Site-wide visual details: icon hit areas, chart whitespace, modal footers, table conventions |
| 2026-10-27 | [Making "Already-Live Capabilities" Visible to Readers](20261027-presentation-r2-board.en.html) (6 questions) | README presentation layer: capability inventory, screenshot selection, copy fact-checking |
| 2026-10-27 | [UI Style Direction + Six Detail Questions](20261027-style-direction-board.en.html) | App shell: sidebar active state, parent groups, card border radius, outer frame gaps, coloring key numbers |
| 2026-10-28 | [Capabilities Page "Still Feels Cluttered": Four Root Causes + Five Multiple-Choice Questions](20261028-caps-mess-board.en.html) | Assistant Management page information architecture |
| 2026-10-28 | [How to Fix the Capabilities Page: Recommendations and Before/After Comparisons](20261028-caps-best-design-board.en.html) (7 questions, with 15 before-and-after visuals) | Same as above, including role-based switching and above-the-fold health check |
| 2026-12-31 | [PostgreSQL 17 -> 18 Release-Notes Diff and Feature-Adoption Record](postgresql-18-feature-adoption.en.md) | PostgreSQL 18 upgrade, async I/O, UUIDv7 deferral rationale, `/var/lib/postgresql` volume migration |
| 2027-01-01 | [Redis 7 -> 8 Release-Notes Diff and Feature-Adoption Record](redis-8-feature-adoption.en.md) | Redis 8 upgrade, `HEXPIRE`/`io-threads`/built-in module decisions, Redisson 3.52.0 compatibility verification |
| 2027-01-01 | [v2.0.0-i18n Tri-Lingual Release Alignment & Tagged GitHub Release Runbook](v2-0-0-i18n-release.en.md) | Tri-lingual `CHANGELOG`, `2.0.0-i18n` stack version alignment, GitHub Release bundle & tag readiness gate |
| 2027-01-01 | [Epic E7: Feature-Gated Platform & Dependency Upgrades Governance and RuoYi-Vue-Plus 6.x No-Adoption ADR](e7-platform-upgrade-roadmap.en.md) | RuoYi-Vue-Plus 6.x exclusion preserving multi-tenancy, ordered core chain (Java 25 -> Spring Boot 4.2 -> Spring AI 2.1.1), independent tracks, `e7-upgrade-gates.yml` CI gate |
| 2027-01-02 | [Post-Sync Upstream Conversation-Domain Security & Expert-Team Reconciliation Review](conversation-domain-security-review.en.md) | Authorization/concurrency inventory for conversation delete/archive/rewind/share import, cross-user & cross-tenant negative isolation tests, new `threadId` share-import contract, and expert-team `plan_json` reconciliation |

## How to Read

1. Start with the "Before/After Mock UI" at the top of each board—it shows what changed faster than text.
2. Next, check the question you care about in the "Question List"; each item explains **why this option is recommended** and **what its cost is**.
3. The numbers in each board (dimensions, font sizes, color values) are actual measurements from the live app at the time and can be cross-checked directly against the current code.

## Adding New Decision Records

Archive new decision boards the same way once finalized: copy the file into this directory, sanitize it (remove intranet addresses, local machine paths, and internal environment descriptions), and add a row to the table above.
