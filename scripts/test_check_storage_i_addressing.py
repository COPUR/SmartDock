#!/usr/bin/env python3
"""Unit tests for SmartDock Storage Migration Card I gate verifier (SMD-53)."""

from __future__ import annotations

import pathlib
import shutil

import check_storage_i_addressing as gate


REPO_ROOT = pathlib.Path(__file__).resolve().parents[1]


def test_real_repository_passes_storage_i_addressing_gate() -> None:
    errors = gate.validate_storage_i_addressing(REPO_ROOT)
    assert errors == [], f"Expected 0 Card I addressing errors, got: {errors}"
    assert gate.main(["--repo-root", str(REPO_ROOT)]) == 0


def test_missing_artifacts_fail_closed(tmp_path: pathlib.Path) -> None:
    errors = gate.validate_storage_i_addressing(tmp_path)
    assert len(errors) >= 6
    assert any("smd_53.feature" in err for err in errors)
    assert any("OssAddressNormalizer.java" in err for err in errors)
    assert any("v_draft_i_address_independence.md" in err for err in errors)
    assert gate.main(["--repo-root", str(tmp_path)]) == 1


def test_corrupted_addressing_tokens_and_remove_base_url_regression_fail_closed(tmp_path: pathlib.Path) -> None:
    for rel in gate.REQUIRED_FILES:
        src = REPO_ROOT / rel
        dst = tmp_path / rel
        dst.parent.mkdir(parents=True, exist_ok=True)
        shutil.copy2(src, dst)

    (tmp_path / "features/backlog/smd_53.feature").write_text("Feature: incomplete\n", encoding="utf-8")
    (tmp_path / "docs/storage-migration/v_draft_i_address_independence.md").write_text("# incomplete\n", encoding="utf-8")

    addr_dir = tmp_path / "backend/ruoyi-common/ruoyi-common-oss/src/main/java/org/dromara/common/oss/address"
    (addr_dir / "OssAddressNormalizer.java").write_text(
        "package org.dromara.common.oss.address;\nimport software.amazon.awssdk.Sdk;\npublic class OssAddressNormalizer {}\n",
        encoding="utf-8",
    )

    oss_client = tmp_path / "backend/ruoyi-common/ruoyi-common-oss/src/main/java/org/dromara/common/oss/core/OssClient.java"
    oss_client.parent.mkdir(parents=True, exist_ok=True)
    oss_client.write_text("public class OssClient { public String removeBaseUrl(String p) { return p; } }\n", encoding="utf-8")

    sys_oss = tmp_path / "backend/ruoyi-modules/ruoyi-system/src/main/java/org/dromara/system/domain/SysOss.java"
    sys_oss.parent.mkdir(parents=True, exist_ok=True)
    sys_oss.write_text("public class SysOss {}\n", encoding="utf-8")

    for sql_rel in (
        "backend/script/sql/baseline/01_schema.sql",
        "deploy/sql/initdb/01_schema.sql",
        "deploy/sql/initdb/08_migrations.sql",
    ):
        dst = tmp_path / sql_rel
        dst.parent.mkdir(parents=True, exist_ok=True)
        dst.write_text("CREATE TABLE sys_oss(oss_id bigint);\n", encoding="utf-8")

    errors = gate.validate_storage_i_addressing(tmp_path)
    assert any("smd_53.feature missing" in e for e in errors)
    assert any("software.amazon.awssdk" in e for e in errors)
    assert any("still declares or calls removeBaseUrl" in e for e in errors)
    assert any("missing source file for removeBaseUrl check" in e for e in errors)
    assert any("SysOss.java missing" in e for e in errors)
    assert any("01_schema.sql missing token" in e for e in errors)
    assert any("verify-schema.sql" in e for e in errors)
    assert any("v_draft_i_address_independence.md missing" in e for e in errors)


def test_missing_sys_oss_entity_fails_closed(tmp_path: pathlib.Path) -> None:
    for rel in gate.REQUIRED_FILES:
        src = REPO_ROOT / rel
        dst = tmp_path / rel
        dst.parent.mkdir(parents=True, exist_ok=True)
        shutil.copy2(src, dst)
    errors = gate.validate_storage_i_addressing(tmp_path)
    assert any("missing entity file" in e for e in errors)
