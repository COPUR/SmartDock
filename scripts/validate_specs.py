"""Validator for SmartDock Gherkin specs, regression manifest, and Apache-2.0 NOTICE.

Trace: UC-SMD-06 / SMD-FS-08 / SMD-F23 (SMD-10).
"""

from __future__ import annotations

import pathlib
import re
import sys
from typing import Any

import yaml

EXPECTED_FEATURE_COUNT = 24
REQUIRED_USE_CASES = tuple(f"UC-SMD-{i:02d}" for i in range(1, 8))
_UC_RE = re.compile(r"\bUC-SMD-\d{2}\b")


def validate_features(repo_root: pathlib.Path) -> list[str]:
    """Validate all 24 specs/features/**/*.feature files parse and cover UC-SMD-01..07."""
    features_dir = repo_root / "specs" / "features"
    if not features_dir.is_dir():
        return ["missing specs/features directory"]

    files = sorted(features_dir.rglob("*.feature"))
    errors: list[str] = []
    if len(files) != EXPECTED_FEATURE_COUNT:
        errors.append(f"expected {EXPECTED_FEATURE_COUNT} feature files, found {len(files)}")

    seen_ucs: set[str] = set()
    for f in files:
        text = f.read_text(encoding="utf-8")
        if "Feature:" not in text:
            errors.append(f"{f.relative_to(repo_root)}: missing Feature: header")
        if "Scenario:" not in text and "Scenario Outline:" not in text:
            errors.append(f"{f.relative_to(repo_root)}: missing Scenario:")
        seen_ucs.update(_UC_RE.findall(text))

    missing_ucs = [uc for uc in REQUIRED_USE_CASES if uc not in seen_ucs]
    if missing_ucs:
        errors.append(f"missing use-case tags in features: {', '.join(missing_ucs)}")
    return errors


def _collect_manifest_paths(obj: Any) -> list[str]:
    paths: list[str] = []
    if isinstance(obj, dict):
        for k, v in obj.items():
            if k in ("feature", "feature_file", "path", "spec", "gherkin") and isinstance(v, str) and v.strip():
                paths.append(v.strip())
            else:
                paths.extend(_collect_manifest_paths(v))
    elif isinstance(obj, list):
        for item in obj:
            paths.extend(_collect_manifest_paths(item))
    return paths


def validate_regression_manifest(repo_root: pathlib.Path) -> list[str]:
    """Validate specs/regression-manifest.yaml parses and has zero broken feature/spec paths."""
    manifest = repo_root / "specs" / "regression-manifest.yaml"
    if not manifest.is_file():
        return ["missing specs/regression-manifest.yaml"]
    try:
        data = yaml.safe_load(manifest.read_text(encoding="utf-8"))
    except yaml.YAMLError as exc:
        return [f"invalid YAML in regression-manifest.yaml: {exc}"]
    if not isinstance(data, dict):
        return ["regression-manifest.yaml root must be a mapping"]

    errors: list[str] = []
    for rel in _collect_manifest_paths(data):
        if rel.startswith("specs/") and not (repo_root / rel).exists():
            errors.append(f"broken path in regression-manifest.yaml: {rel}")
    return errors


def validate_notice(repo_root: pathlib.Path) -> list[str]:
    """Validate root NOTICE preserves upstream attribution and has an Apache-2.0 owner modification line."""
    notice = repo_root / "NOTICE"
    if not notice.is_file():
        return ["missing root NOTICE file"]
    text = notice.read_text(encoding="utf-8")
    errors: list[str] = []
    if "SmartDock" not in text:
        errors.append("NOTICE missing upstream SmartDock attribution")
    has_owner_mod = any(
        "owner" in line.lower() and ("modif" in line.lower() or "apache" in line.lower())
        for line in text.splitlines()
    )
    if not has_owner_mod:
        errors.append("NOTICE missing Apache-2.0 modification line attributing 'owner'")
    return errors


def validate_all(repo_root: pathlib.Path) -> list[str]:
    return (
        validate_features(repo_root)
        + validate_regression_manifest(repo_root)
        + validate_notice(repo_root)
    )


def main(argv: list[str] | None = None) -> int:
    root = pathlib.Path(argv[0]) if argv else pathlib.Path(__file__).resolve().parents[1]
    errors = validate_all(root)
    if errors:
        for err in errors:
            print(f"ERROR: {err}", file=sys.stderr)
        return 1
    print("OK: all 24 features, regression manifest, and NOTICE validated.")
    return 0


if __name__ == "__main__":  # pragma: no cover
    raise SystemExit(main(sys.argv[1:]))
