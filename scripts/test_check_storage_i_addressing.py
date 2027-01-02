#!/usr/bin/env python3
"""Unit tests for SmartDock Storage Migration Card I gate verifier (SMD-53)."""

from __future__ import annotations

import pathlib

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
