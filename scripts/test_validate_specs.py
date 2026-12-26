"""Tests for scripts/validate_specs.py (SMD-10 / UC-SMD-06 / SMD-FS-08 / SMD-F23)."""

from __future__ import annotations

import pathlib
import sys

SCRIPTS_DIR = pathlib.Path(__file__).resolve().parent
REPO_ROOT = SCRIPTS_DIR.parent
if str(SCRIPTS_DIR) not in sys.path:
    sys.path.insert(0, str(SCRIPTS_DIR))

import validate_specs as vs


def test_repo_specs_manifest_and_notice_valid() -> None:
    errors = vs.validate_all(REPO_ROOT)
    assert errors == [], f"Validation failed: {errors}"
    assert vs.main([str(REPO_ROOT)]) == 0


def test_validator_detects_missing_and_broken_inputs(tmp_path: pathlib.Path) -> None:
    assert vs.validate_features(tmp_path)
    assert vs.validate_regression_manifest(tmp_path)
    assert vs.validate_notice(tmp_path)
    assert vs.main([str(tmp_path)]) == 1
