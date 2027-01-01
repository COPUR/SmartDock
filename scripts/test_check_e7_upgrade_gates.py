"""Red-first TDD tests for SMD-7 Epic E7 feature-gated platform & dependency upgrade verifier."""

from __future__ import annotations

import pathlib
import shutil
import sys

import pytest
import yaml

REPO_ROOT = pathlib.Path(__file__).resolve().parents[1]
SCRIPTS_DIR = REPO_ROOT / "scripts"
if str(SCRIPTS_DIR) not in sys.path:
    sys.path.insert(0, str(SCRIPTS_DIR))


def _copy_fixture_repo(tmp_path: pathlib.Path) -> pathlib.Path:
    """Create a minimal isolated copy of files inspected by check_e7_upgrade_gates.py."""
    rel_files = [
        "docs/decisions/e7-upgrade-gates.yml",
        "docs/decisions/e7-platform-upgrade-roadmap.md",
        "docs/decisions/e7-platform-upgrade-roadmap.en.md",
        "docs/decisions/e7-platform-upgrade-roadmap.tr.md",
        "docs/decisions/README.md",
        "docs/decisions/README.en.md",
        "docs/decisions/README.tr.md",
        "docs/decisions/postgresql-18-feature-adoption.md",
        "docs/decisions/postgresql-18-feature-adoption.en.md",
        "docs/decisions/postgresql-18-feature-adoption.tr.md",
        "docs/decisions/redis-8-feature-adoption.md",
        "docs/decisions/redis-8-feature-adoption.en.md",
        "docs/decisions/redis-8-feature-adoption.tr.md",
        "backend/pom.xml",
        "backend/ruoyi-common/ruoyi-common-tenant/src/main/java/org/dromara/common/tenant/helper/TenantHelper.java",
        "frontend/package.json",
        "deploy/docker-compose.yml",
        "scripts/check_pg18_adoption.py",
        "scripts/check_redis8_adoption.py",
    ]
    for rel in rel_files:
        src = REPO_ROOT / rel
        dst = tmp_path / rel
        dst.parent.mkdir(parents=True, exist_ok=True)
        shutil.copy2(src, dst)
    return tmp_path


def test_smd_7_gherkin_feature_exists_with_traceability():
    feat = REPO_ROOT / "features" / "backlog" / "smd_7.feature"
    spec = REPO_ROOT / "specs" / "features" / "upgrades" / "e7-platform-upgrade-gates.feature"
    assert feat.is_file(), "features/backlog/smd_7.feature missing"
    assert spec.is_file(), "specs/features/upgrades/e7-platform-upgrade-gates.feature missing"
    raw = feat.read_text(encoding="utf-8")
    for token in (
        "@SMD-7",
        "@UC-SMD-BACKLOG",
        "@SMD-FS-BACKLOG",
        "@SMD-F-7",
        "RuoYi-Vue-Plus 6.x",
        "Java 25",
        "Spring Boot 4.2",
        "Spring AI 2.1.1",
        "PostgreSQL 18",
        "Redis 8",
        "Vite 8",
    ):
        assert token in raw
    assert "is implemented as described" not in raw


def test_real_repo_passes_e7_upgrade_gates_and_is_idempotent(capsys):
    import check_e7_upgrade_gates as mod

    first = mod.verify_e7_upgrade_gates(REPO_ROOT)
    second = mod.verify_e7_upgrade_gates(REPO_ROOT)
    assert first.errors == [], f"unexpected E7 gate errors: {first.errors}"
    assert first == second
    assert first.core_chain_cards == ["SMD-34", "SMD-35", "SMD-36", "SMD-37"]
    assert first.independent_cards == ["SMD-38", "SMD-39", "SMD-40"]
    assert first.live_versions["java"] == "21"
    assert first.live_versions["spring_boot"].startswith("3.5.")
    assert first.live_versions["spring_ai"].startswith("1.1.")
    assert first.live_versions["vite"].startswith("7.")

    rc = mod.main(["--repo-root", str(REPO_ROOT)])
    assert rc == 0
    out = capsys.readouterr().out
    assert "PASS" in out
    assert "SMD-34" in out


def test_fail_closed_on_missing_or_invalid_manifest_and_out_of_order_core_chain(tmp_path):
    import check_e7_upgrade_gates as mod

    # 1. Missing manifest
    missing_repo = _copy_fixture_repo(tmp_path / "missing")
    (missing_repo / "docs/decisions/e7-upgrade-gates.yml").unlink()
    rep_missing = mod.verify_e7_upgrade_gates(missing_repo)
    assert any("e7-upgrade-gates.yml" in e for e in rep_missing.errors)

    # 2. Invalid YAML
    bad_yaml_repo = _copy_fixture_repo(tmp_path / "badyaml")
    (bad_yaml_repo / "docs/decisions/e7-upgrade-gates.yml").write_text(":\n  - [invalid", encoding="utf-8")
    rep_bad = mod.verify_e7_upgrade_gates(bad_yaml_repo)
    assert any("invalid YAML" in e for e in rep_bad.errors)

    # 3. Out-of-order core chain: SMD-36 marked completed while SMD-35 still planned
    ooo_repo = _copy_fixture_repo(tmp_path / "ooo")
    mf_path = ooo_repo / "docs/decisions/e7-upgrade-gates.yml"
    mf = yaml.safe_load(mf_path.read_text(encoding="utf-8"))
    for card in mf["core_chain"]:
        if card["card"] == "SMD-36":
            card["status"] = "completed"
    mf_path.write_text(yaml.safe_dump(mf, sort_keys=False), encoding="utf-8")
    rep_ooo = mod.verify_e7_upgrade_gates(ooo_repo)
    assert any("prerequisite" in e and "SMD-36" in e for e in rep_ooo.errors)

    # 4. Completed independent track missing verifier script
    nover_repo = _copy_fixture_repo(tmp_path / "nover")
    (nover_repo / "scripts/check_redis8_adoption.py").unlink()
    rep_nover = mod.verify_e7_upgrade_gates(nover_repo)
    assert any("check_redis8_adoption.py" in e for e in rep_nover.errors)


def test_fail_closed_on_out_of_order_pom_versions_ruoyi6_and_missing_multi_tenancy(tmp_path):
    import check_e7_upgrade_gates as mod

    # 1. Spring Boot 4.2 bumped prematurely while Java is still 21
    sb4_repo = _copy_fixture_repo(tmp_path / "sb4")
    pom = sb4_repo / "backend/pom.xml"
    pom.write_text(
        pom.read_text(encoding="utf-8").replace(
            "<spring-boot.version>3.5.14</spring-boot.version>",
            "<spring-boot.version>4.2.0</spring-boot.version>",
        ),
        encoding="utf-8",
    )
    rep_sb4 = mod.verify_e7_upgrade_gates(sb4_repo)
    assert any("Spring Boot 4" in e and "Java 25" in e for e in rep_sb4.errors)

    # 2. Spring AI 2.1.1 bumped prematurely while Spring Boot is still 3.5.14
    sai2_repo = _copy_fixture_repo(tmp_path / "sai2")
    pom2 = sai2_repo / "backend/pom.xml"
    pom2.write_text(
        pom2.read_text(encoding="utf-8").replace(
            "<spring-ai.version>1.1.5</spring-ai.version>",
            "<spring-ai.version>2.1.1</spring-ai.version>",
        ),
        encoding="utf-8",
    )
    rep_sai2 = mod.verify_e7_upgrade_gates(sai2_repo)
    assert any("Spring AI 2" in e and "Spring Boot 4" in e for e in rep_sai2.errors)

    # 3. RuoYi-Vue-Plus 6.x introduced or TenantHelper removed
    r6_repo = _copy_fixture_repo(tmp_path / "r6")
    pom3 = r6_repo / "backend/pom.xml"
    pom3.write_text(
        pom3.read_text(encoding="utf-8").replace("RuoYi-Vue-Plus多租户管理系统", "RuoYi-Vue-Plus 6.0.0"),
        encoding="utf-8",
    )
    (
        r6_repo
        / "backend/ruoyi-common/ruoyi-common-tenant/src/main/java/org/dromara/common/tenant/helper/TenantHelper.java"
    ).unlink()
    rep_r6 = mod.verify_e7_upgrade_gates(r6_repo)
    assert any("RuoYi-Vue-Plus 6" in e for e in rep_r6.errors)
    assert any("TenantHelper.java" in e for e in rep_r6.errors)


def test_fail_closed_on_incomplete_trilingual_adr_missing_index_and_cli_nonzero(tmp_path, capsys):
    import check_e7_upgrade_gates as mod

    repo = _copy_fixture_repo(tmp_path / "adr")
    (repo / "docs/decisions/e7-platform-upgrade-roadmap.en.md").write_text("# Incomplete\n", encoding="utf-8")
    readme_tr = repo / "docs/decisions/README.tr.md"
    readme_tr.write_text(
        readme_tr.read_text(encoding="utf-8").replace("e7-platform-upgrade-roadmap.tr.md", "other.tr.md"),
        encoding="utf-8",
    )

    rc = mod.main(["--repo-root", str(repo)])
    assert rc == 1
    out = capsys.readouterr().out
    assert "FAIL" in out
    assert "e7-platform-upgrade-roadmap.en.md" in out
    assert "README.tr.md" in out
