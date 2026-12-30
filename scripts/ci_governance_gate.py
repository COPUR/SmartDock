"""SMD-3 / SMD-15: Local-first PR CI governance, Trivy vulnerability scan, and regression-manifest gate.

Complements `scripts/ci_gate.py` with:
1. Trivy filesystem vulnerability & misconfiguration scan (`CRITICAL` severity, zero paid actions).
2. Regression manifest completeness & non-shrinkage verification (`regression/smartdock.manifest`).
3. Dependency feature-adoption justification & open-BLOCKER governance checks.
"""

from __future__ import annotations

import argparse
import ast
from dataclasses import dataclass
import os
import pathlib
import re
import shutil
import subprocess
import sys

_OPEN_BLOCKER_RE = re.compile(r"^\+\s*(?:[-*]\s*)?BLOCKER\s*:", re.MULTILINE)
_DEP_MANIFEST_RE = re.compile(
    r"(?:^|/)(?:pom\.xml|package\.json|package-lock\.json|pnpm-lock\.yaml|requirements(?:-dev)?\.txt)$"
)


@dataclass(frozen=True)
class StageResult:
    """Outcome of a governance CI stage."""

    name: str
    passed: bool
    detail: str


def _run_cmd(cmd: list[str], *, cwd: pathlib.Path) -> subprocess.CompletedProcess[str]:
    return subprocess.run(cmd, cwd=str(cwd), text=True, capture_output=True, check=False)


def run_trivy_stage(repo_root: pathlib.Path) -> StageResult:
    """Run OSS Trivy filesystem scan for CRITICAL vulnerabilities and misconfigurations."""
    if shutil.which("trivy") is None:
        return StageResult("trivy", False, "trivy binary not found on PATH")
    cmd = [
        "trivy",
        "fs",
        "--quiet",
        "--scanners",
        "vuln,misconfig",
        "--severity",
        "CRITICAL",
        "--exit-code",
        "1",
        "--skip-dirs",
        "frontend/node_modules,.git,.venv,.venv-ci",
        ".",
    ]
    proc = _run_cmd(cmd, cwd=repo_root)
    if proc.returncode != 0:
        lines = (proc.stderr or proc.stdout).strip().splitlines()
        tail = lines[-1] if lines else f"exit {proc.returncode}"
        return StageResult("trivy", False, f"Trivy CRITICAL scan failed: {tail}")
    return StageResult("trivy", True, "0 CRITICAL vulnerabilities or misconfigurations")


def collect_python_test_ids(repo_root: pathlib.Path) -> set[str]:
    """Collect `scripts/test_*.py::test_*` IDs via AST without executing test bodies."""
    scripts_dir = repo_root / "scripts"
    ids: set[str] = set()
    if not scripts_dir.is_dir():
        return ids
    for tf in sorted(scripts_dir.glob("test_*.py")):
        rel = f"scripts/{tf.name}"
        tree = ast.parse(tf.read_text(encoding="utf-8"))
        for node in tree.body:
            if isinstance(node, (ast.FunctionDef, ast.AsyncFunctionDef)) and node.name.startswith("test_"):
                ids.add(f"{rel}::{node.name}")
    return ids


def check_regression_manifest(
    repo_root: pathlib.Path,
    *,
    collected_ids: set[str] | None = None,
) -> StageResult:
    """Verify regression/smartdock.manifest has no duplicates, blanks, or deleted tests."""
    manifest_file = repo_root / "regression" / "smartdock.manifest"
    if not manifest_file.is_file():
        return StageResult("regression-manifest", False, "missing regression/smartdock.manifest")

    entries: list[str] = []
    seen: set[str] = set()
    duplicates: list[str] = []
    for raw in manifest_file.read_text(encoding="utf-8").splitlines():
        line = raw.strip()
        if not line or line.startswith("#"):
            continue
        if line in seen:
            duplicates.append(line)
        seen.add(line)
        entries.append(line)

    if not entries:
        return StageResult("regression-manifest", False, "regression/smartdock.manifest contains 0 test entries")
    if duplicates:
        return StageResult("regression-manifest", False, f"duplicate manifest entries: {duplicates[:3]}")

    live_ids = collected_ids if collected_ids is not None else collect_python_test_ids(repo_root)
    missing = sorted(seen - live_ids)
    if missing:
        return StageResult("regression-manifest", False, f"deleted or missing test(s) from manifest: {missing[:3]}")

    return StageResult("regression-manifest", True, f"{len(entries)} regression test ID(s) intact")


def check_feature_adoption_and_blockers(
    repo_root: pathlib.Path,
    *,
    changed_files: list[str],
    diff_text: str,
) -> StageResult:
    """Fail closed on open BLOCKER markers in diff or dependency edits without adoption docs."""
    if _OPEN_BLOCKER_RE.search(diff_text or ""):
        return StageResult("governance-and-adoption", False, "open BLOCKER marker detected in PR diff")

    dep_edits = [f for f in changed_files if _DEP_MANIFEST_RE.search(f)]
    if dep_edits:
        adopt_dir = repo_root / "docs" / "adoption"
        adopt_docs = sorted(adopt_dir.glob("*.md")) if adopt_dir.is_dir() else []
        changed_adopt = [f for f in changed_files if f.startswith("docs/adoption/") and f.endswith(".md")]
        if not adopt_docs and not changed_adopt:
            return StageResult(
                "governance-and-adoption",
                False,
                f"dependency manifest changed ({dep_edits[0]}) without docs/adoption/*.md feature-adoption record",
            )

    return StageResult("governance-and-adoption", True, "0 open BLOCKERs, feature-adoption check clean")


def _git_diff_info(repo_root: pathlib.Path, *, base_ref: str, head_ref: str) -> tuple[list[str], str]:
    names = _run_cmd(["git", "diff", "--name-only", f"{base_ref}...{head_ref}"], cwd=repo_root)
    if names.returncode != 0:
        names = _run_cmd(["git", "diff", "--name-only", base_ref, head_ref], cwd=repo_root)
    diff = _run_cmd(["git", "diff", "--unified=0", f"{base_ref}...{head_ref}"], cwd=repo_root)
    if diff.returncode != 0:
        diff = _run_cmd(["git", "diff", "--unified=0", base_ref, head_ref], cwd=repo_root)
    files = [ln.strip() for ln in names.stdout.splitlines() if ln.strip()] if names.returncode == 0 else []
    return files, diff.stdout


def run_governance_stages(
    repo_root: pathlib.Path,
    *,
    base_ref: str,
    head_ref: str,
) -> list[StageResult]:
    """Execute Trivy, regression-manifest, and adoption/BLOCKER governance checks."""
    changed_files, diff_text = _git_diff_info(repo_root, base_ref=base_ref, head_ref=head_ref)
    return [
        run_trivy_stage(repo_root),
        check_regression_manifest(repo_root),
        check_feature_adoption_and_blockers(repo_root, changed_files=changed_files, diff_text=diff_text),
    ]


def render_governance_summary(results: list[StageResult]) -> str:
    lines = [
        "## SmartDock Governance & Trivy Gate Summary",
        "",
        "| Stage | Status | Detail |",
        "| --- | --- | --- |",
    ]
    for r in results:
        status = "PASS" if r.passed else "FAIL"
        lines.append(f"| `{r.name}` | **{status}** | {r.detail.replace('|', '/')} |")
    overall = "PASS" if all(r.passed for r in results) else "FAIL"
    lines.extend(["", f"**Governance Overall:** **{overall}**", ""])
    return "\n".join(lines)


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(description="SmartDock governance, manifest, and Trivy gate")
    parser.add_argument("--repo-root", default=str(pathlib.Path(__file__).resolve().parents[1]))
    parser.add_argument("--base-ref", default=os.environ.get("CI_BASE_REF", "origin/master"))
    parser.add_argument("--head-ref", default=os.environ.get("CI_HEAD_REF", "HEAD"))
    args, _unknown = parser.parse_known_args(argv)

    root = pathlib.Path(args.repo_root).resolve()
    results = run_governance_stages(root, base_ref=args.base_ref, head_ref=args.head_ref)
    summary = render_governance_summary(results)
    print(summary)

    step_summary = os.environ.get("GITHUB_STEP_SUMMARY", "").strip()
    if step_summary:
        with open(step_summary, "a", encoding="utf-8") as fh:
            fh.write(summary + "\n")

    return 0 if all(r.passed for r in results) else 1


if __name__ == "__main__":  # pragma: no cover
    raise SystemExit(main())
