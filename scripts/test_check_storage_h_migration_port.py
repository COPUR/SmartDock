#!/usr/bin/env python3
"""Unit tests for SmartDock Storage Migration Card H gate verifier (SMD-52)."""

from __future__ import annotations

import pathlib
import shutil

import check_storage_h_migration_port as gate


REPO_ROOT = pathlib.Path(__file__).resolve().parents[1]


def test_real_repository_passes_storage_h_migration_port_gate() -> None:
    errors = gate.validate_storage_h_migration_port(REPO_ROOT)
    assert errors == [], f"Expected 0 Card H migration port errors, got: {errors}"
    assert gate.main(["--repo-root", str(REPO_ROOT)]) == 0


def test_missing_artifacts_fail_closed(tmp_path: pathlib.Path) -> None:
    errors = gate.validate_storage_h_migration_port(tmp_path)
    assert len(errors) >= 6
    assert any("smd_52.feature" in err for err in errors)
    assert any("MigratingObjectStorage.java" in err for err in errors)
    assert any("v_draft_h_migration_port.md" in err for err in errors)
    assert gate.main(["--repo-root", str(tmp_path)]) == 1


def test_corrupted_migration_tokens_and_vendor_leak_fail_closed(tmp_path: pathlib.Path) -> None:
    for rel in gate.REQUIRED_FILES:
        src = REPO_ROOT / rel
        dst = tmp_path / rel
        dst.parent.mkdir(parents=True, exist_ok=True)
        shutil.copy2(src, dst)

    for sql_rel in (
        "backend/script/sql/baseline/01_schema.sql",
        "deploy/sql/initdb/01_schema.sql",
        "deploy/sql/initdb/08_migrations.sql",
    ):
        dst = tmp_path / sql_rel
        dst.parent.mkdir(parents=True, exist_ok=True)
        dst.write_text("CREATE TABLE irrelevant(id bigint);\n", encoding="utf-8")

    (tmp_path / "features/backlog/smd_52.feature").write_text("Feature: incomplete\n", encoding="utf-8")
    (tmp_path / "docs/storage-migration/v_draft_h_migration_port.md").write_text("# incomplete\n", encoding="utf-8")
    mig_dir = tmp_path / "backend/ruoyi-common/ruoyi-common-oss/src/main/java/org/dromara/common/oss/migration"
    (mig_dir / "StorageMigrationTelemetry.java").write_text(
        "package org.dromara.common.oss.migration;\nimport software.amazon.awssdk.Sdk;\npublic class StorageMigrationTelemetry {}\n",
        encoding="utf-8",
    )
    (mig_dir / "RcloneBackfillBridge.java").write_text("public interface RcloneBackfillBridge {}\n", encoding="utf-8")
    (mig_dir / "MigratingObjectStorage.java").write_text("public class MigratingObjectStorage {}\n", encoding="utf-8")

    errors = gate.validate_storage_h_migration_port(tmp_path)
    assert any("smd_52.feature missing" in e for e in errors)
    assert any("software.amazon.awssdk" in e for e in errors)
    assert any("missing required §12.2 metric" in e for e in errors)
    assert any("--ignore-existing" in e for e in errors)
    assert any("MigratingObjectStorage.java missing" in e for e in errors)
    assert any("verify-schema.sql" in e for e in errors)
    assert any("01_schema.sql missing table reference" in e for e in errors)
    assert any("v_draft_h_migration_port.md missing" in e for e in errors)
