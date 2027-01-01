"""Red-first TDD unit and integration tests for SMD-43 (UC-SMD-07 / SMD-FS-09 / SMD-F24):
Tri-lingual v2.0.0-i18n CHANGELOG, synchronized stack version bump, and tagged GitHub release preparation.
"""

from __future__ import annotations

import json
import pathlib
import sys

import pytest

SCRIPTS_DIR = pathlib.Path(__file__).resolve().parent
REPO_ROOT = SCRIPTS_DIR.parent
if str(SCRIPTS_DIR) not in sys.path:
    sys.path.insert(0, str(SCRIPTS_DIR))

import check_v2_release as rel  # noqa: E402


def _seed_valid_fixture(root: pathlib.Path) -> None:
    """Populate a minimal valid repository tree satisfying all v2.0.0-i18n release checks."""
    root.mkdir(parents=True, exist_ok=True)
    (root / "VERSION").write_text("2.0.0-i18n\n", encoding="utf-8")
    (root / "LICENSE").write_text("Apache License, Version 2.0\n", encoding="utf-8")
    (root / "NOTICE").write_text("SmartDock built on RuoYi-Vue-Plus\n", encoding="utf-8")

    (root / "backend" / "ruoyi-common" / "ruoyi-common-bom").mkdir(parents=True, exist_ok=True)
    (root / "backend" / "pom.xml").write_text(
        "<project><properties><revision>2.0.0-i18n</revision></properties></project>\n",
        encoding="utf-8",
    )
    (root / "backend" / "ruoyi-common" / "ruoyi-common-bom" / "pom.xml").write_text(
        "<project><properties><revision>2.0.0-i18n</revision></properties></project>\n",
        encoding="utf-8",
    )

    app_yml = root / "backend" / "ruoyi-admin" / "src" / "main" / "resources" / "application.yml"
    app_yml.parent.mkdir(parents=True, exist_ok=True)
    app_yml.write_text(
        "smartdock:\n  market:\n    app-version: 2.0.0-i18n\n",
        encoding="utf-8",
    )

    (root / "frontend").mkdir(parents=True, exist_ok=True)
    (root / "frontend" / "package.json").write_text(
        json.dumps({"name": "ruoyi-vue-plus", "version": "2.0.0-i18n"}, indent=2) + "\n",
        encoding="utf-8",
    )

    pkg_sh = root / "deploy" / "scripts" / "package.sh"
    pkg_sh.parent.mkdir(parents=True, exist_ok=True)
    pkg_sh.write_text(
        '#!/usr/bin/env bash\nDEFAULT_TAG="v$(tr -d \'[:space:]\' < "$ROOT/VERSION")"\n',
        encoding="utf-8",
    )

    (root / "CHANGELOG.md").write_text(
        "**中文** | [English](CHANGELOG.en.md) | [Türkçe](CHANGELOG.tr.md)\n\n"
        "# 更新日志\n\n## [2.0.0-i18n] - 2026-12-31 (`v2.0.0-i18n`)\n\n"
        "### 多语言支持 (zh-CN / en-US / tr-TR)\n- Vue I18n 三语本地化。\n"
        "### 安全修复与供应链加固\n- gitleaks 与 @sha256: 容器摘要钉死、SMARTDOCK_JWT_SECRET 强校验。\n"
        "### 正确性与幂等保障\n- HITL 写前审批、eventUid 幂等与积分计费护栏。\n"
        "### 沙箱加固\n- OpenSandbox 与本地 Docker 非 root 隔离。\n"
        "### 可观测性与质量门禁\n- traceId MDC 传播与 >=85% 覆盖率门禁。\n"
        "### LTS 与数据底座升级\n- Java 21、PostgreSQL 18 与 Redis 8 升级。\n",
        encoding="utf-8",
    )
    (root / "CHANGELOG.en.md").write_text(
        "[中文](CHANGELOG.md) | **English** | [Türkçe](CHANGELOG.tr.md)\n\n"
        "# Changelog\n\n## [2.0.0-i18n] - 2026-12-31 (`v2.0.0-i18n`)\n\n"
        "### Multi-Language Support (zh-CN / en-US / tr-TR)\n- Full tri-lingual localization with Vue I18n.\n"
        "### Security Fixes & Supply-Chain Hardening\n- Fail-closed SMARTDOCK_JWT_SECRET, gitleaks, and @sha256: digests.\n"
        "### Correctness Guarantees\n- HITL write approval, eventUid idempotency, and credit billing guardrails.\n"
        "### Sandbox Hardening\n- OpenSandbox HTTP route and rootless network-disabled Docker isolation.\n"
        "### Observability & CI Quality Gates\n- MDC traceId propagation and >=85% coverage gate.\n"
        "### LTS & Datastore Stack Upgrades\n- Java 21, PostgreSQL 18, and Redis 8 upgrades.\n",
        encoding="utf-8",
    )
    (root / "CHANGELOG.tr.md").write_text(
        "[中文](CHANGELOG.md) | [English](CHANGELOG.en.md) | **Türkçe**\n\n"
        "# Sürüm Notları\n\n## [2.0.0-i18n] - 2026-12-31 (`v2.0.0-i18n`)\n\n"
        "### Çok Dilli Destek (zh-CN / en-US / tr-TR)\n- Vue I18n ile üç dilli yerelleştirme.\n"
        "### Güvenlik Düzeltmeleri ve Tedarik Zinciri\n- SMARTDOCK_JWT_SECRET, gitleaks ve @sha256: özet sabitleme.\n"
        "### Doğruluk ve Tutarlılık Garantileri\n- HITL yazma onayı, eventUid eşkuvvetlilik ve kredi korumaları.\n"
        "### Sandbox Sıkılaştırması\n- OpenSandbox servis rotası ve ağsız Docker yalıtımı.\n"
        "### Gözlemlenebilirlik ve Kalite Kapıları\n- MDC traceId yayılımı ve >=85% kapsama kapısı.\n"
        "### LTS ve Veri Katmanı Yükseltmeleri\n- Java 21, PostgreSQL 18 ve Redis 8 yükseltmeleri.\n",
        encoding="utf-8",
    )

    (root / "README.zh.md").write_text("[更新日志](CHANGELOG.md)\n", encoding="utf-8")
    (root / "README.en.md").write_text("[Changelog](CHANGELOG.en.md)\n", encoding="utf-8")
    (root / "README.md").write_text("[Sürüm Notları](CHANGELOG.tr.md)\n", encoding="utf-8")

    dec_dir = root / "docs" / "decisions"
    dec_dir.mkdir(parents=True, exist_ok=True)
    for rec_name, idx_name in (
        ("v2-0-0-i18n-release.md", "README.md"),
        ("v2-0-0-i18n-release.en.md", "README.en.md"),
        ("v2-0-0-i18n-release.tr.md", "README.tr.md"),
    ):
        (dec_dir / rec_name).write_text(
            "v2.0.0-i18n\ngit tag -a v2.0.0-i18n\ngh release create v2.0.0-i18n --verify-tag\n",
            encoding="utf-8",
        )
        (dec_dir / idx_name).write_text(f"- [{rec_name}]({rec_name})\n", encoding="utf-8")


def test_gherkin_release_specs_exist_and_contain_no_boilerplate() -> None:
    for rel_path in (
        "features/backlog/smd_43.feature",
        "specs/features/release/v2-0-0-i18n-release.feature",
    ):
        p = REPO_ROOT / rel_path
        assert p.is_file(), f"missing Gherkin spec: {rel_path}"
        txt = p.read_text(encoding="utf-8")
        assert "is implemented as described" not in txt
        assert "handles that input" not in txt
        assert "@SMD-43" in txt
        assert "2.0.0-i18n" in txt


def test_live_repository_passes_v2_release_verification_and_bundle_idempotency(tmp_path: pathlib.Path) -> None:
    report = rel.verify_release(REPO_ROOT)
    assert report.errors == [], f"Live repo failed v2.0.0-i18n verification: {report.errors}"
    assert report.version == "2.0.0-i18n"
    assert report.tag == "v2.0.0-i18n"

    bundle_dir = tmp_path / "release-bundle"
    b1 = rel.prepare_release_bundle(REPO_ROOT, bundle_dir)
    assert b1.changed is True
    notes_file = pathlib.Path(b1.notes_path)
    manifest_file = pathlib.Path(b1.manifest_path)
    assert notes_file.is_file()
    assert manifest_file.is_file()

    manifest = json.loads(manifest_file.read_text(encoding="utf-8"))
    assert manifest["version"] == "2.0.0-i18n"
    assert manifest["tag"] == "v2.0.0-i18n"
    assert manifest["target_branch"] == "master"
    assert "--verify-tag" in manifest["gh_release_command"]
    assert set(manifest["changelog_sha256"]) == {"zh-CN", "en-US", "tr-TR"}

    # Second run with identical tree is idempotent (changed=False, identical digest)
    b2 = rel.prepare_release_bundle(REPO_ROOT, bundle_dir)
    assert b2.changed is False
    assert b1.release_notes_sha256 == b2.release_notes_sha256


def test_fail_closed_on_version_drift_missing_pillars_cjk_leak_and_cli_exit_codes(tmp_path: pathlib.Path) -> None:
    # 1. Valid synthetic fixture passes CLI and bundle emission
    good = tmp_path / "good"
    _seed_valid_fixture(good)
    out_bundle = tmp_path / "cli-bundle"
    assert rel.main(["--repo-root", str(good), "--write-release-bundle", str(out_bundle)]) == 0
    assert (out_bundle / "RELEASE_NOTES_v2.0.0-i18n.md").is_file()

    # 2. Version drift in frontend/package.json fails closed and refuses bundle creation
    drift_fe = tmp_path / "drift_fe"
    _seed_valid_fixture(drift_fe)
    (drift_fe / "frontend" / "package.json").write_text('{"version": "1.9.0"}\n', encoding="utf-8")
    blocked_bundle = tmp_path / "blocked-bundle"
    assert rel.main(["--repo-root", str(drift_fe), "--write-release-bundle", str(blocked_bundle)]) == 1
    assert not blocked_bundle.exists()
    with pytest.raises(ValueError, match="2.0.0-i18n"):
        rel.prepare_release_bundle(drift_fe, blocked_bundle)

    # 3. Version drift in Maven POM, BOM POM, application.yml, VERSION, or package.sh
    drift_pom = tmp_path / "drift_pom"
    _seed_valid_fixture(drift_pom)
    (drift_pom / "backend" / "pom.xml").write_text("<project><properties><revision>5.6.1</revision></properties></project>", encoding="utf-8")
    (drift_pom / "backend" / "ruoyi-common" / "ruoyi-common-bom" / "pom.xml").write_text("not-xml", encoding="utf-8")
    (drift_pom / "backend" / "ruoyi-admin" / "src" / "main" / "resources" / "application.yml").write_text("[unclosed: yaml", encoding="utf-8")
    (drift_pom / "VERSION").unlink()
    (drift_pom / "deploy" / "scripts" / "package.sh").write_text("#!/usr/bin/env bash\necho old\n", encoding="utf-8")
    rep_pom = rel.verify_release(drift_pom)
    assert len(rep_pom.errors) >= 5

    # 4. CJK leak in CHANGELOG.en.md, missing pillar in CHANGELOG.tr.md, and missing README/decision links
    bad_docs = tmp_path / "bad_docs"
    _seed_valid_fixture(bad_docs)
    en_txt = (bad_docs / "CHANGELOG.en.md").read_text(encoding="utf-8") + "\nUntranslated 汉字 leak\n"
    (bad_docs / "CHANGELOG.en.md").write_text(en_txt, encoding="utf-8")
    (bad_docs / "CHANGELOG.tr.md").write_text("[中文](CHANGELOG.md)\n## [2.0.0-i18n]\nincomplete\n", encoding="utf-8")
    (bad_docs / "README.en.md").write_text("No changelog link here\n", encoding="utf-8")
    (bad_docs / "docs" / "decisions" / "README.tr.md").write_text("Empty index\n", encoding="utf-8")
    (bad_docs / "NOTICE").unlink()
    rep_docs = rel.verify_release(bad_docs)
    assert any("CJK" in e for e in rep_docs.errors)
    assert any("CHANGELOG.tr.md" in e for e in rep_docs.errors)
    assert any("README.en.md" in e for e in rep_docs.errors)
    assert any("README.tr.md" in e for e in rep_docs.errors)
    assert any("NOTICE" in e for e in rep_docs.errors)
