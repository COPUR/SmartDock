"""Supply-chain hygiene check for pgjdbc >= 42.7.15 and fory-core removal (SMD-13 / UC-SMD-03)."""

from __future__ import annotations

import pathlib
import re

REPO_ROOT = pathlib.Path(__file__).resolve().parents[1]


def _parse_ver(v: str) -> tuple[int, ...]:
    return tuple(int(x) for x in v.strip().split("."))


def test_pgjdbc_upgraded_to_42_7_15_and_enforced() -> None:
    pom = (REPO_ROOT / "backend" / "pom.xml").read_text(encoding="utf-8")
    m = re.search(r"<postgresql\.version>\s*([0-9.]+)\s*</postgresql\.version>", pom)
    assert m is not None, "postgresql.version property missing from backend/pom.xml"
    assert _parse_ver(m.group(1)) >= (42, 7, 15), f"expected pgjdbc >= 42.7.15, got {m.group(1)}"
    assert "42.7.3" not in pom, "old vulnerable pgjdbc 42.7.3 must not remain in backend/pom.xml"
    assert "maven-enforcer-plugin" in pom, "maven-enforcer-plugin must be configured in backend/pom.xml"
    assert "org.apache.fory:fory-core" in pom, "enforcer must ban org.apache.fory:fory-core"


def test_fory_core_removed_from_redis_module_and_code() -> None:
    redis_pom = (REPO_ROOT / "backend" / "ruoyi-common" / "ruoyi-common-redis" / "pom.xml").read_text(encoding="utf-8")
    assert "fory-core" not in redis_pom
    assert "org.apache.fory" not in redis_pom

    redis_cfg = (
        REPO_ROOT
        / "backend"
        / "ruoyi-common"
        / "ruoyi-common-redis"
        / "src"
        / "main"
        / "java"
        / "org"
        / "dromara"
        / "common"
        / "redis"
        / "config"
        / "RedisConfig.java"
    ).read_text(encoding="utf-8")
    assert "fory" not in redis_cfg.lower(), "commented Fory code must be removed from RedisConfig.java"


def test_feature_adoption_record_exists() -> None:
    doc = REPO_ROOT / "docs" / "adoption" / "pgjdbc-fory.md"
    assert doc.is_file(), "docs/adoption/pgjdbc-fory.md is required"
    text = doc.read_text(encoding="utf-8")
    for needle in ("42.7.3", "42.7.15", "CVE-2026-42198", "fory-core"):
        assert needle in text, f"adoption record missing {needle}"
