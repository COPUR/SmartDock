#!/usr/bin/env python3
"""Unit tests for SmartDock Storage Migration Card H gate verifier (SMD-52)."""

from __future__ import annotations

import pathlib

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
