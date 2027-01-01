[中文](e7-platform-upgrade-roadmap.md) | **English** | [Türkçe](e7-platform-upgrade-roadmap.tr.md)

# Epic E7: Feature-Gated Platform & Dependency Upgrades Governance and RuoYi-Vue-Plus 6.x No-Adoption ADR (SMD-7 / SMD-34)

- **Traceability**: `SMD-7` / `SMD-34` / `UC-SMD-BACKLOG` / `SMD-FS-BACKLOG` / `SMD-F-7`
- **Governance Separation**: Drafted by Gemini (`agy`); reviewed and approved by Engineering Lead on 2026-12-27 (drafter did not approve)
- **Automated Verification Gate**: `scripts/check_e7_upgrade_gates.py` (wired into `scripts/ci_gate.py`), declarative manifest at [e7-upgrade-gates.yml](e7-upgrade-gates.yml)

## 1. RuoYi-Vue-Plus 6.x Exclusion No-Adoption ADR (SMD-34)

- **Decision**: **Explicit No-Adoption of upstream RuoYi-Vue-Plus 6.x**. SmartDock remains on its multi-tenant 5.6.1 foundation and upgrades underlying LTS runtimes independently along the controlled core chain.
- **Engineering Rationale (Multi-Tenancy Preservation Invariant)**:
  1. SmartDock's entire domain model (profile events, analytics rollups, AI assistant conversations/memory/experts/external knowledge bases, and credit ledgers) relies on `tenant_id` isolation and `TenantHelper` cross-tenant rules.
  2. Upstream RuoYi-Vue-Plus 6.x removes/reworks multi-tenancy; adopting 6.x would break tenant isolation, tenant packages, and tenant-scoped AI governance.
  3. The CI gate continuously verifies that `backend/pom.xml` never adopts RuoYi-Vue-Plus 6.x and that `TenantHelper.java` remains intact.

## 2. Ordered Core Upgrade Chain (Strict Prerequisite Sequence)

Every upgrade requires a tri-lingual release-notes diff, explicit **Adopt** vs **No-Adoption / Deferred** capability decisions, and an executable CI gate before merge:

| Order | Card | Target Upgrade | Prerequisite | Required Platform Capabilities to Evaluate | Status |
|---|---|---|---|---|---|
| 1 | `SMD-34` | Exclude RuoYi-Vue-Plus 6.x | — | Multi-tenancy preservation (`tenant_id`, `TenantHelper`, tenant packages, tenant-scoped AI governance) | **No-Adoption Recorded** |
| 2 | `SMD-35` | Java 21 -> **Java 25 LTS** | `SMD-34` | JEP 491 virtual-thread pinning removal, JEP 506 Scoped Values, JEP 519 Compact Object Headers, generational GC | Planned (`pom.xml` currently Java 21) |
| 3 | `SMD-36` | Spring Boot 3.5 -> **Spring Boot 4.2** | `SMD-35` | Modular starters, **Jackson 3** migration, **Tomcat/Jetty** servlet container evaluation, Spring Framework 7 | Planned (currently `3.5.14`) |
| 4 | `SMD-37` | Spring AI 1.1.5 -> **Spring AI 2.1.1** | `SMD-36` | Spring Boot 4.2 alignment, Advisor/tool-calling API diff, background-task boundary vs AgentScope main chain | Planned (currently `1.1.5`) |

> **Fail-Closed Sequencing Guard**: CI rejects out-of-order core jumps (for example, bumping Spring Boot to 4.2 while still on Java 21, or bumping Spring AI to 2.1.1 while still on Spring Boot 3.5).

## 3. Independent Feature-Gated Upgrade Tracks

| Card | Target Upgrade | Status | Evidence & CI Gate |
|---|---|---|---|
| `SMD-38` | PostgreSQL 17 -> **PostgreSQL 18** | **Completed** | [postgresql-18-feature-adoption.en.md](postgresql-18-feature-adoption.en.md) · `scripts/check_pg18_adoption.py` |
| `SMD-39` | Redis 7 -> **Redis 8** | **Completed** | [redis-8-feature-adoption.en.md](redis-8-feature-adoption.en.md) · `scripts/check_redis8_adoption.py` |
| `SMD-40` | Vite 7 -> **Vite 8** | Planned (currently `7.3.2`) | Must evaluate Rolldown bundler, Lightning CSS, and Vitest/production chunking compatibility |

## 4. Mandatory Feature-Adoption Gate Contract

1. **No Blind Version Bumps**: Each upgrade publishes tri-lingual decision records (`.md`, `.en.md`, `.tr.md`) indexed in `docs/decisions/README.*`.
2. **Explicit Per-Capability Decision**: Every major upstream capability is explicitly marked **Adopt**, **Justified No-Adoption**, or **Deferred**.
3. **Executable CI Enforcement**: Each completed track ships a dedicated verifier wired into `scripts/ci_gate.py` with >= 85% coverage and zero skipped or weakened tests.
