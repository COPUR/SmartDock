[中文](v2-0-0-i18n-release.md) | **English** | [Türkçe](v2-0-0-i18n-release.tr.md)

# SmartDock `v2.0.0-i18n` Tri-Lingual Release Alignment & Tagged GitHub Release Runbook (`SMD-43`)

- **Traceability**: `SMD-43` / `UC-SMD-07` / `SMD-FS-09` / `SMD-F24`
- **Release Version & Git Tag**: `2.0.0-i18n` / `v2.0.0-i18n` (target branch: `master`)
- **Automated Gate & Bundle Builder**: `scripts/check_v2_release.py` (wired into `scripts/ci_gate.py`)

---

## 1. Single Version Truth & Cross-Stack Manifest Alignment

To prevent version drift across Maven, Spring configuration, frontend assets, and deployment tarballs, `scripts/check_v2_release.py` enforces `2.0.0-i18n` across every stack manifest on every PR:

| File | Field / Role | Target Value |
|---|---|---|
| `VERSION` | Canonical repository SemVer source of truth | `2.0.0-i18n` |
| `backend/pom.xml` | Multi-module Maven reactor `<revision>` | `2.0.0-i18n` |
| `backend/ruoyi-common/ruoyi-common-bom/pom.xml` | Shared BOM `<revision>` | `2.0.0-i18n` |
| `backend/ruoyi-admin/src/main/resources/application.yml` | `smartdock.market.app-version` compatibility baseline | `2.0.0-i18n` |
| `frontend/package.json` | Frontend package `version` | `2.0.0-i18n` |
| `deploy/scripts/package.sh` | Default archive `TAG` derived from `VERSION` | `v2.0.0-i18n` |

---

## 2. Six Mandatory Release Pillars Across Tri-Lingual Changelogs

Root `CHANGELOG.md` (`zh-CN`), `CHANGELOG.en.md` (`en-US`), and `CHANGELOG.tr.md` (`tr-TR`) are verified fail-closed for:

1. **Multi-Language Support** (`zh-CN` / `en-US` / `tr-TR` UI, backend resource bundles, and tri-lingual documentation gate);
2. **Security Fixes & Supply-Chain Hardening** (fail-closed startup encryption/JWT validation, `@sha256:` container digest pins, 40-char SHA GitHub Action pins, zero-allowlist `gitleaks`);
3. **Correctness Guarantees** (HITL write confirmation, `eventUid` & `@RepeatSubmit` idempotency, dual-track credit/wallet margin guardrails, expert-team `plan_json` missing-member reconciliation);
4. **Sandbox Hardening** (off by default, network-disabled read-only rootless local Docker route, and `docker.sock`-free OpenSandbox HTTP service route);
5. **Observability & Quality Gates** (virtual-thread `traceId` MDC propagation, per-turn tool/credit telemetry, and `>=85%` coverage gate);
6. **LTS & Datastore Stack Upgrades** (Java 21 LTS, Spring Boot 3.5.14, PostgreSQL 18, Redis 8 + Redisson 3.52.0, Vue 3.5.30).

---

## 3. Annotated Git Tag & GitHub Release Runbook (Post-Merge Execution)

Once the PR is merged into `master` with all CI checks green, execute the deterministic tag and release sequence below (tags are never pushed prematurely from an unmerged feature branch):

```bash
# 1. Verify release readiness and emit the combined tri-lingual GitHub Release bundle
python3 scripts/check_v2_release.py --write-release-bundle deploy/release/v2.0.0-i18n-github

# 2. Create and push the annotated tag on merged master
git checkout master && git pull --ff-only
git tag -a v2.0.0-i18n -m "SmartDock v2.0.0-i18n"
git push origin v2.0.0-i18n

# 3. Verify the remote tag and publish the tri-lingual GitHub Release
gh release create v2.0.0-i18n \
  --verify-tag \
  --title "SmartDock v2.0.0-i18n" \
  --notes-file deploy/release/v2.0.0-i18n-github/RELEASE_NOTES_v2.0.0-i18n.md
```
