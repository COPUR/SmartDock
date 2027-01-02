"""SmartDock free, local-first PR CI verification gate.

Runs identically locally and on free GitHub-hosted runners:
1. Workflow policy check (pull_request only, never pull_request_target,
   minimal permissions, SHA-pinned actions, free hosted runner, no paid SaaS).
2. Anonymity, test-integrity, and Apache-2.0 NOTICE/LICENSE hygiene checks.
3. Gitleaks secret scan across the PR commit range (zero allowlists).
4. Unified verification wired to scripts/verify.sh (with stack-aware fallback
   when scripts/verify.sh is not yet on the base branch).
5. Coverage ratchet (>=85% bundle and per-module for Python scripts, plus
   JaCoCo XML and Vitest coverage-summary.json when present).

Trace: PLT-743 / UC-PLT-743 / PLT-FS-743 / PLT-F-743.
"""

from __future__ import annotations

import argparse
import hashlib
import unicodedata
from dataclasses import dataclass
import json
import os
import pathlib
import re
import shutil
import subprocess
import sys
import tempfile
from typing import Any
import xml.etree.ElementTree as ET

import yaml

MIN_COVERAGE_FLOOR = 85.0
_SHA_PIN_RE = re.compile(r"^[^@\s]+@[0-9a-f]{40}$")
_PAID_OR_FORBIDDEN_ACTIONS = (
    "gitleaks/gitleaks-action",
    "codecov/",
    "sonarsource/sonarcloud-github-action",
)
_HOST_PATH_RE = re.compile(
    r"(?:(?<![A-Za-z0-9._-])/(?:Users|home)/[A-Za-z0-9._-]+/|[A-Za-z]:\\Users\\[A-Za-z0-9._-]+\\)"
)
_PERSONAL_EMAIL_RE = re.compile(
    r"\b[A-Za-z0-9._%+-]+@(?:gmail|yahoo|hotmail|outlook|icloud|protonmail|qq|163|126)\.[A-Za-z]{2,}\b",
    re.IGNORECASE,
)
_TEST_FILE_RE = re.compile(
    r"(?:^|/)(?:test_[^/]+\.py|[^/]+_test\.py|[^/]+Test\.java|[^/]+\.(?:test|spec)\.[tj]sx?)$"
)
_SKIP_OR_WEAKEN_PATTERNS = (
    re.compile(r"@pytest\.mark\.(?:skip|skipif|xfail)\b"),
    re.compile(r"@unittest\.skip(?:If|Unless)?\b"),
    re.compile(r"@(?:Disabled|Ignore)\b"),
    re.compile(r"\b(?:it|test|describe)\.skip\s*\("),
    re.compile(r"^\s*assert\s+True\s*(?:#.*)?$"),
)


@dataclass(frozen=True)
class StageResult:
    """Outcome of a single CI gate stage."""

    name: str
    passed: bool
    detail: str
    skipped: bool = False


def _run_cmd(
    cmd: list[str],
    *,
    cwd: pathlib.Path,
    env: dict[str, str] | None = None,
) -> subprocess.CompletedProcess[str]:
    return subprocess.run(
        cmd,
        cwd=str(cwd),
        env=env,
        text=True,
        capture_output=True,
        check=False,
    )


def enforce_coverage_floor(min_pct: float) -> float:
    """Fail closed if any caller attempts to lower coverage below 85%."""
    if min_pct < MIN_COVERAGE_FLOOR:
        raise ValueError(f"Coverage floor cannot be lowered below {MIN_COVERAGE_FLOOR:.0f}% (got {min_pct})")
    return float(min_pct)


def validate_workflow_file(workflow_path: pathlib.Path) -> list[str]:
    """Validate a GitHub Actions workflow against SmartDock free-hosted PR CI rules."""
    if not workflow_path.is_file():
        return [f"missing workflow file: {workflow_path}"]
    raw = workflow_path.read_text(encoding="utf-8")
    try:
        data = yaml.safe_load(raw)
    except yaml.YAMLError as exc:
        return [f"invalid YAML in {workflow_path.name}: {exc}"]
    if not isinstance(data, dict):
        return [f"workflow {workflow_path.name} root must be a mapping"]

    errors: list[str] = []
    triggers = data.get("on") if "on" in data else data.get(True)
    if not isinstance(triggers, dict):
        errors.append("workflow must define an explicit 'on' trigger mapping")
    else:
        if "pull_request_target" in triggers:
            errors.append("pull_request_target trigger is forbidden")
        extra = [k for k in triggers if k != "pull_request"]
        if extra or "pull_request" not in triggers:
            errors.append(f"workflow trigger must be pull_request only (found: {sorted(map(str, triggers))})")

    perms = data.get("permissions")
    if perms != {"contents": "read"}:
        errors.append(f"workflow permissions must be minimal {{'contents': 'read'}} (found: {perms!r})")

    conc = data.get("concurrency")
    if not isinstance(conc, dict) or conc.get("cancel-in-progress") is not True:
        errors.append("workflow must set concurrency with cancel-in-progress: true")

    jobs = data.get("jobs")
    if not isinstance(jobs, dict) or not jobs:
        errors.append("workflow must declare at least one job")
        return errors

    for job_id, job in jobs.items():
        if not isinstance(job, dict):
            errors.append(f"job {job_id} must be a mapping")
            continue
        job_perms = job.get("permissions")
        if job_perms is not None and job_perms != {"contents": "read"}:
            errors.append(f"job {job_id} permissions must not exceed contents: read")

        runs_on = job.get("runs-on")
        if isinstance(runs_on, list):
            if any("self-hosted" in str(item).lower() for item in runs_on):
                errors.append(f"job {job_id} must not use self-hosted runners")
            else:
                errors.append(f"job {job_id} must target a single free hosted ubuntu-* runner")
        elif not isinstance(runs_on, str) or not runs_on.startswith("ubuntu-"):
            errors.append(f"job {job_id} runs-on must be a free hosted ubuntu-* runner (found: {runs_on!r})")

        steps = job.get("steps") or []
        for idx, step in enumerate(steps):
            if not isinstance(step, dict):
                continue
            uses = step.get("uses")
            if not uses:
                continue
            uses_str = str(uses).strip()
            for forbidden in _PAID_OR_FORBIDDEN_ACTIONS:
                if forbidden in uses_str.lower():
                    errors.append(f"job {job_id} step {idx + 1} uses paid/forbidden action: {uses_str}")
            if not _SHA_PIN_RE.match(uses_str):
                errors.append(f"job {job_id} step {idx + 1} action must be pinned to a 40-char commit SHA: {uses_str}")
    return errors


def check_notice_integrity(repo_root: pathlib.Path) -> list[str]:
    """Verify LICENSE and Apache-2.0 NOTICE attribution remain intact."""
    errors: list[str] = []
    license_file = repo_root / "LICENSE"
    if not license_file.is_file() or not license_file.read_text(encoding="utf-8", errors="replace").strip():
        errors.append("LICENSE file is missing or empty")
    notice_file = repo_root / "NOTICE"
    if not notice_file.is_file():
        errors.append("NOTICE file is missing")
        return errors
    text = notice_file.read_text(encoding="utf-8", errors="replace")
    if "SmartDock" not in text:
        errors.append("NOTICE missing upstream SmartDock attribution")
    if "RuoYi-Vue-Plus" not in text:
        errors.append("NOTICE missing upstream RuoYi-Vue-Plus attribution")
    return errors


# Owner identity is stored only as SHA-256 of the normalized form, so the gate
# can reject it without writing the name or personal email into the repository.
_OWNER_NAME_SHA256 = frozenset({
    "896e679dacd0f7e063e404cf4470b7425778fbe5a86a01df720d8eb4c7a891b9",
})
_OWNER_EMAIL_SHA256 = frozenset({
    "50fd5f455e8e621b286366e992ecaae57bee9afb4b011ca524e84a212e1090fa",
})
_EMAIL_TOKEN_RE = re.compile(r"[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\.[A-Za-z]{2,}")
_WORD_RE = re.compile(r"[0-9A-Za-z]+")
UPSTREAM_URL = "https://github.com/ck-ys/SmartDock.git"


def _normalize_identity(text: str) -> str:
    decomposed = unicodedata.normalize("NFKD", text)
    stripped = "".join(ch for ch in decomposed if not unicodedata.combining(ch))
    return " ".join(stripped.casefold().split())


def _sha256_text(text: str) -> str:
    return hashlib.sha256(text.encode("utf-8")).hexdigest()


def contains_owner_identity(text: str) -> bool:
    """True when text contains the owner's name or personal email."""
    normalized = _normalize_identity(text)
    words = _WORD_RE.findall(normalized)
    for i in range(len(words) - 1):
        pair = words[i] + " " + words[i + 1]
        if _sha256_text(pair) in _OWNER_NAME_SHA256:
            return True
    for email in _EMAIL_TOKEN_RE.findall(text):
        if _sha256_text(email.casefold()) in _OWNER_EMAIL_SHA256:
            return True
    return False


def check_anonymity_text(text: str, *, source_label: str, owner_only: bool = False) -> list[str]:
    """Scan added diff lines or commit metadata for host paths, personal emails, or owner identity.

    owner_only keeps the owner-identity check and skips other contributors' personal emails
    and host paths. Used for commits that are reachable from the upstream remote.
    """
    findings: list[str] = []
    for lineno, line in enumerate(text.splitlines(), start=1):
        if source_label == "diff":
            if not line.startswith("+") or line.startswith("+++"):
                continue
            candidate = line[1:]
        else:
            candidate = line
        if not owner_only and _HOST_PATH_RE.search(candidate):
            findings.append(f"{source_label}:{lineno}: local host path detected")
        if not owner_only and _PERSONAL_EMAIL_RE.search(candidate):
            findings.append(f"{source_label}:{lineno}: personal email detected")
        if contains_owner_identity(candidate):
            findings.append(f"{source_label}:{lineno}: owner identity detected")
    return findings


def upstream_reachable_commits(repo_root: pathlib.Path) -> set[str] | None:
    """Commits reachable from the upstream remote, or None if upstream cannot be resolved."""
    fetch = _run_cmd(
        ["git", "fetch", "--no-tags", UPSTREAM_URL, "+refs/heads/*:refs/remotes/upstream/*"],
        cwd=repo_root,
    )
    refs = _run_cmd(["git", "for-each-ref", "--format=%(refname)", "refs/remotes/upstream"], cwd=repo_root)
    if refs.returncode != 0 or not refs.stdout.strip():
        if fetch.returncode != 0:
            return None
        return None
    listed = _run_cmd(["git", "rev-list", "--remotes=upstream"], cwd=repo_root)
    if listed.returncode != 0:
        return None
    return set(listed.stdout.split())


def check_commit_anonymity(repo_root: pathlib.Path, *, base_ref: str, head_ref: str) -> list[str]:
    """Scan PR commits. Upstream-reachable commits are checked only for the owner identity."""
    log_proc = _run_cmd(
        ["git", "log", "--format=%H%x1f%an <%ae> %cn <%ce> %s", f"{base_ref}..{head_ref}"],
        cwd=repo_root,
    )
    upstream = upstream_reachable_commits(repo_root)
    if upstream is None:
        return ["commits: upstream remote could not be resolved"]
    findings: list[str] = []
    for lineno, line in enumerate(log_proc.stdout.splitlines(), start=1):
        if "\x1f" in line:
            sha, meta = line.split("\x1f", 1)
        else:
            sha, meta = "", line
        owner_only = sha in upstream
        findings.extend(
            check_anonymity_text(meta, source_label="commits", owner_only=owner_only)
        )
        # keep line numbers stable with the previous commits:N labels
        _ = lineno
    return findings


def check_diff_test_integrity(diff_text: str) -> list[str]:
    """Reject newly added skipped or weakened tests in PR diff hunks."""
    violations: list[str] = []
    current_file = ""
    for lineno, line in enumerate(diff_text.splitlines(), start=1):
        if line.startswith("+++ b/"):
            current_file = line[6:].strip()
            continue
        if not line.startswith("+") or line.startswith("+++"):
            continue
        if not current_file or not _TEST_FILE_RE.search(current_file):
            continue
        added = line[1:]
        for pat in _SKIP_OR_WEAKEN_PATTERNS:
            if pat.search(added):
                violations.append(f"{current_file}:{lineno}: skipped or weakened test pattern")
                break
    return violations


def evaluate_python_coverage_json(cov_json_path: pathlib.Path, *, min_pct: float = 85.0) -> StageResult:
    """Enforce >=85% bundle and per-module coverage from pytest-cov JSON report."""
    floor = enforce_coverage_floor(min_pct)
    if not cov_json_path.is_file():
        return StageResult("coverage-python", False, f"missing coverage report: {cov_json_path.name}")
    data: dict[str, Any] = json.loads(cov_json_path.read_text(encoding="utf-8"))
    bundle_pct = float(data.get("totals", {}).get("percent_covered", 0.0))
    low_modules: list[str] = []
    files = data.get("files") or {}
    for mod_path, meta in sorted(files.items()):
        mod_pct = float((meta.get("summary") or {}).get("percent_covered", 0.0))
        if mod_pct < floor:
            low_modules.append(f"{mod_path}={mod_pct:.1f}%")
    if bundle_pct < floor or low_modules:
        reasons = []
        if bundle_pct < floor:
            reasons.append(f"bundle={bundle_pct:.1f}% < {floor:.0f}%")
        if low_modules:
            reasons.append("low modules: " + ", ".join(low_modules))
        return StageResult("coverage-python", False, "; ".join(reasons))
    return StageResult(
        "coverage-python",
        True,
        f"bundle={bundle_pct:.1f}% (all {len(files)} module(s) >= {floor:.0f}%)",
    )


def evaluate_jacoco_xml(jacoco_xml: pathlib.Path, *, min_pct: float = 85.0) -> StageResult:
    """Enforce >=85% LINE coverage from a JaCoCo XML report."""
    floor = enforce_coverage_floor(min_pct)
    tree = ET.parse(jacoco_xml)
    root = tree.getroot()
    line_counter = None
    for child in root:
        if child.tag == "counter" and child.attrib.get("type") == "LINE":
            line_counter = child
            break
    if line_counter is None:
        return StageResult("coverage-jacoco", False, f"no LINE counter in {jacoco_xml.name}")
    missed = int(line_counter.attrib.get("missed", "0"))
    covered = int(line_counter.attrib.get("covered", "0"))
    total = missed + covered
    pct = 100.0 if total == 0 else (covered / total) * 100.0
    passed = pct >= floor
    return StageResult(
        "coverage-jacoco",
        passed,
        f"line={pct:.1f}% ({covered}/{total}, floor={floor:.0f}%)",
    )


def evaluate_vitest_summary(summary_json: pathlib.Path, *, min_pct: float = 85.0) -> StageResult:
    """Enforce >=85% line coverage from Vitest coverage-summary.json."""
    floor = enforce_coverage_floor(min_pct)
    data = json.loads(summary_json.read_text(encoding="utf-8"))
    pct = float(((data.get("total") or {}).get("lines") or {}).get("pct", 0.0))
    passed = pct >= floor
    return StageResult("coverage-vitest", passed, f"lines={pct:.1f}% (floor={floor:.0f}%)")


def get_git_changed_files(repo_root: pathlib.Path, *, base_ref: str, head_ref: str) -> list[str]:
    proc = _run_cmd(["git", "diff", "--name-only", f"{base_ref}...{head_ref}"], cwd=repo_root)
    if proc.returncode != 0:
        proc = _run_cmd(["git", "diff", "--name-only", base_ref, head_ref], cwd=repo_root)
    if proc.returncode != 0:
        return []
    return [ln.strip() for ln in proc.stdout.splitlines() if ln.strip()]


def get_git_diff_and_commits(repo_root: pathlib.Path, *, base_ref: str, head_ref: str) -> tuple[str, str]:
    diff_proc = _run_cmd(["git", "diff", "--unified=0", f"{base_ref}...{head_ref}"], cwd=repo_root)
    if diff_proc.returncode != 0:
        diff_proc = _run_cmd(["git", "diff", "--unified=0", base_ref, head_ref], cwd=repo_root)
    log_proc = _run_cmd(
        ["git", "log", "--format=%an <%ae> %cn <%ce> %s", f"{base_ref}..{head_ref}"],
        cwd=repo_root,
    )
    return diff_proc.stdout, log_proc.stdout


_CONTAINER_ONLY_BACKEND_RE = re.compile(
    r"(?:(?:^|/)Dockerfile$|\.dockerfile$|^backend/script/docker/)",
    re.IGNORECASE,
)


def _stack_has_code_changes(changed_files: list[str], prefix: str) -> bool:
    """Return True when a stack directory has non-Markdown, non-container-manifest code/config changes."""
    for p in changed_files:
        if not p.startswith(prefix) or p.lower().endswith(".md"):
            continue
        if prefix == "backend/" and _CONTAINER_ONLY_BACKEND_RE.search(p):
            continue
        return True
    return False


def run_verify_stage(
    repo_root: pathlib.Path,
    *,
    changed_files: list[str],
    full: bool = False,
) -> StageResult:
    """Invoke scripts/verify.sh when present, or equivalent fallback stages."""
    backend_changed = full or _stack_has_code_changes(changed_files, "backend/")
    frontend_changed = full or _stack_has_code_changes(changed_files, "frontend/")
    verify_sh = repo_root / "scripts" / "verify.sh"
    if verify_sh.is_file():
        cmd = ["bash", str(verify_sh)]
        if not backend_changed:
            cmd.append("--skip-backend")
        if not frontend_changed:
            cmd.append("--skip-frontend")
        proc = _run_cmd(cmd, cwd=repo_root)
        if proc.returncode != 0:
            err = (proc.stderr or proc.stdout).strip().splitlines()[-1:]
            tail = err[0] if err else f"exit {proc.returncode}"
            return StageResult("verify", False, f"scripts/verify.sh failed: {tail}")
        return StageResult(
            "verify",
            True,
            f"scripts/verify.sh passed (backend={backend_changed}, frontend={frontend_changed}, converter=True)",
        )

    ran: list[str] = []
    if backend_changed and (repo_root / "backend").is_dir():
        proc = _run_cmd(
            [
                "mvn",
                "-B",
                "-DskipTests=false",
                "-Dsurefire.groups=local",
                "-Dsurefire.excludes=**/RedteamCore8Test.java",
                "-pl",
                "ruoyi-admin",
                "-am",
                "test",
            ],
            cwd=repo_root / "backend",
        )
        if proc.returncode != 0:
            lines = (proc.stdout + chr(10) + proc.stderr).splitlines()
            interesting = [ln for ln in lines if ("[ERROR]" in ln or "FAILURE" in ln or "Failed" in ln or "There are test" in ln) and "Sharing is only supported" not in ln]
            tail = " | ".join(interesting[-20:] or lines[-12:])
            tail = tail.replace("|", "/")
            return StageResult("verify", False, f"backend maven test failed (exit {proc.returncode}): {tail[:1500]}")
        ran.append("backend")

    if frontend_changed and (repo_root / "frontend").is_dir():
        for label, fcmd in (
            ("frontend-vitest", ["npx", "vitest", "run", "--maxWorkers=1"]),
            ("frontend-build", ["npm", "run", "build:prod"]),
        ):
            proc = _run_cmd(fcmd, cwd=repo_root / "frontend")
            if proc.returncode != 0:
                return StageResult("verify", False, f"{label} failed (exit {proc.returncode})")
        ran.append("frontend")

    converter_dir = repo_root / "deploy" / "converter"
    if (converter_dir / "tests").is_dir():
        proc = _run_cmd([sys.executable, "-m", "unittest", "discover", "-s", "tests"], cwd=converter_dir)
        if proc.returncode != 0:
            return StageResult("verify", False, f"converter unittest failed (exit {proc.returncode})")
        ran.append("converter")

    i18n_script = repo_root / "scripts" / "check_docs_i18n_links.py"
    if i18n_script.is_file():
        proc = _run_cmd([sys.executable, str(i18n_script)], cwd=repo_root)
        if proc.returncode != 0:
            return StageResult("verify", False, f"docs i18n link check failed (exit {proc.returncode})")
        ran.append("docs-i18n")

    digest_script = repo_root / "scripts" / "check_container_digests.py"
    if digest_script.is_file():
        proc = _run_cmd([sys.executable, str(digest_script)], cwd=repo_root)
        if proc.returncode != 0:
            return StageResult("verify", False, f"container digest check failed (exit {proc.returncode})")
        ran.append("container-digests")

    pg18_script = repo_root / "scripts" / "check_pg18_adoption.py"
    if pg18_script.is_file():
        proc = _run_cmd([sys.executable, str(pg18_script)], cwd=repo_root)
        if proc.returncode != 0:
            return StageResult("verify", False, f"pg18 adoption check failed (exit {proc.returncode})")
        ran.append("pg18-adoption")

    redis8_script = repo_root / "scripts" / "check_redis8_adoption.py"
    if redis8_script.is_file():
        proc = _run_cmd([sys.executable, str(redis8_script)], cwd=repo_root)
        if proc.returncode != 0:
            return StageResult("verify", False, f"redis8 adoption check failed (exit {proc.returncode})")
        ran.append("redis8-adoption")

    v2_release_script = repo_root / "scripts" / "check_v2_release.py"
    if v2_release_script.is_file():
        proc = _run_cmd([sys.executable, str(v2_release_script)], cwd=repo_root)
        if proc.returncode != 0:
            return StageResult("verify", False, f"v2.0.0-i18n release check failed (exit {proc.returncode})")
        ran.append("v2-release")

    obs_script = repo_root / "scripts" / "check_observability_telemetry.py"
    if obs_script.is_file():
        proc = _run_cmd([sys.executable, str(obs_script)], cwd=repo_root)
        if proc.returncode != 0:
            return StageResult("verify", False, f"observability telemetry check failed (exit {proc.returncode})")
        ran.append("observability-telemetry")

    e7_script = repo_root / "scripts" / "check_e7_upgrade_gates.py"
    if e7_script.is_file():
        proc = _run_cmd([sys.executable, str(e7_script)], cwd=repo_root)
        if proc.returncode != 0:
            return StageResult("verify", False, f"e7 upgrade gates check failed (exit {proc.returncode})")
        ran.append("e7-upgrade-gates")

    storage_e_script = repo_root / "scripts" / "check_storage_e_migration.py"
    if storage_e_script.is_file():
        proc = _run_cmd([sys.executable, str(storage_e_script)], cwd=repo_root)
        if proc.returncode != 0:
            return StageResult("verify", False, f"storage E migration check failed (exit {proc.returncode})")
        ran.append("storage-e-migration")

    storage_g_script = repo_root / "scripts" / "check_storage_g_profiles.py"
    if storage_g_script.is_file():
        proc = _run_cmd([sys.executable, str(storage_g_script)], cwd=repo_root)
        if proc.returncode != 0:
            return StageResult("verify", False, f"storage G profile registry check failed (exit {proc.returncode})")
        ran.append("storage-g-profiles")

    storage_i_script = repo_root / "scripts" / "check_storage_i_addressing.py"
    if storage_i_script.is_file():
        proc = _run_cmd([sys.executable, str(storage_i_script)], cwd=repo_root)
        if proc.returncode != 0:
            return StageResult("verify", False, f"storage I addressing check failed (exit {proc.returncode})")
        ran.append("storage-i-addressing")

    smd56_script = repo_root / "scripts" / "check_smd56_conversation_security.py"
    if smd56_script.is_file():
        proc = _run_cmd([sys.executable, str(smd56_script)], cwd=repo_root)
        if proc.returncode != 0:
            return StageResult("verify", False, f"smd56 conversation security check failed (exit {proc.returncode})")
        ran.append("smd56-conversation-security")

    return StageResult("verify", True, f"fallback verify passed ({', '.join(ran) or 'none'})")


def run_gitleaks_stage(repo_root: pathlib.Path, *, base_ref: str, head_ref: str) -> StageResult:
    """Scan all commits in the PR range with gitleaks (zero allowlists)."""
    if shutil.which("gitleaks") is None:
        return StageResult("gitleaks", False, "gitleaks binary not found on PATH")
    cmd = [
        "gitleaks",
        "git",
        f"--log-opts={base_ref}..{head_ref}",
        "--no-banner",
        "--redact",
    ]
    cfg = repo_root / ".gitleaks.toml"
    if cfg.is_file():
        cmd.extend(["--config", str(cfg)])
    proc = _run_cmd(cmd, cwd=repo_root)
    if proc.returncode != 0:
        tail = (proc.stderr or proc.stdout).strip().splitlines()[-1:]
        msg = tail[0] if tail else f"exit {proc.returncode}"
        return StageResult("gitleaks", False, f"secret scan failed: {msg}")
    return StageResult("gitleaks", True, f"0 leaks in {base_ref}..{head_ref}")


def run_python_scripts_coverage_stage(repo_root: pathlib.Path, *, min_pct: float = 85.0) -> StageResult:
    """Run pytest on scripts/test_*.py and enforce >=85% bundle and per-module coverage."""
    floor = enforce_coverage_floor(min_pct)
    scripts_dir = repo_root / "scripts"
    test_files = sorted(scripts_dir.glob("test_*.py")) if scripts_dir.is_dir() else []
    source_modules = (
        sorted(p.stem for p in scripts_dir.glob("*.py") if not p.name.startswith("test_"))
        if scripts_dir.is_dir()
        else []
    )
    if not test_files:
        return StageResult("coverage-python", True, "no scripts/test_*.py files", skipped=True)

    with tempfile.TemporaryDirectory(prefix="smartdock-cov-") as tmp_dir:
        cov_json = pathlib.Path(tmp_dir) / "coverage.json"
        cmd = [sys.executable, "-m", "pytest", *[str(p) for p in test_files], "-q", "-p", "no:cacheprovider"]
        for mod in source_modules:
            cmd.append(f"--cov={mod}")
        if source_modules:
            cmd.extend([f"--cov-report=json:{cov_json}", f"--cov-fail-under={int(floor)}"])
        env = dict(os.environ)
        env["PYTHONPATH"] = str(scripts_dir) + (os.pathsep + env["PYTHONPATH"] if env.get("PYTHONPATH") else "")
        proc = _run_cmd(cmd, cwd=repo_root, env=env)
        if proc.returncode != 0:
            lines = (proc.stdout + "\n" + proc.stderr).strip().splitlines()
            tail = lines[-1] if lines else f"exit {proc.returncode}"
            return StageResult("coverage-python", False, f"pytest/coverage failed: {tail}")
        if source_modules:
            return evaluate_python_coverage_json(cov_json, min_pct=floor)
        return StageResult("coverage-python", True, f"{len(test_files)} test file(s) passed")


def run_all_stages(
    repo_root: pathlib.Path,
    *,
    base_ref: str,
    head_ref: str,
    min_coverage: float = 85.0,
    full: bool = False,
) -> list[StageResult]:
    """Execute every PR CI gate stage and collect structured results."""
    floor = enforce_coverage_floor(min_coverage)
    results: list[StageResult] = []

    wf_dir = repo_root / ".github" / "workflows"
    wf_files = sorted(wf_dir.glob("*.y*ml")) if wf_dir.is_dir() else []
    if not wf_files:
        results.append(StageResult("workflow-policy", False, "no workflows found under .github/workflows"))
    else:
        wf_errors: list[str] = []
        for wf in wf_files:
            wf_errors.extend(validate_workflow_file(wf))
        results.append(
            StageResult(
                "workflow-policy",
                not wf_errors,
                f"validated {len(wf_files)} workflow(s)" if not wf_errors else "; ".join(wf_errors),
            )
        )

    notice_errors = check_notice_integrity(repo_root)
    diff_text, commit_meta = get_git_diff_and_commits(repo_root, base_ref=base_ref, head_ref=head_ref)
    anon_errors = check_anonymity_text(diff_text, source_label="diff") + check_commit_anonymity(
        repo_root, base_ref=base_ref, head_ref=head_ref
    )
    hygiene_errors = notice_errors + anon_errors
    results.append(
        StageResult(
            "anonymity-and-notice",
            not hygiene_errors,
            "NOTICE intact, 0 anonymity leaks" if not hygiene_errors else "; ".join(hygiene_errors[:5]),
        )
    )

    integrity_errors = check_diff_test_integrity(diff_text)
    results.append(
        StageResult(
            "test-integrity",
            not integrity_errors,
            "0 skipped or weakened tests added" if not integrity_errors else "; ".join(integrity_errors[:5]),
        )
    )

    results.append(run_gitleaks_stage(repo_root, base_ref=base_ref, head_ref=head_ref))

    changed_files = get_git_changed_files(repo_root, base_ref=base_ref, head_ref=head_ref)
    results.append(run_verify_stage(repo_root, changed_files=changed_files, full=full))
    results.append(run_python_scripts_coverage_stage(repo_root, min_pct=floor))

    for jacoco_xml in sorted((repo_root / "backend").glob("**/target/site/jacoco/jacoco.xml")):
        results.append(evaluate_jacoco_xml(jacoco_xml, min_pct=floor))
    vitest_cov = repo_root / "frontend" / "coverage" / "coverage-summary.json"
    if vitest_cov.is_file():
        results.append(evaluate_vitest_summary(vitest_cov, min_pct=floor))

    return results


def render_summary(results: list[StageResult]) -> str:
    """Render a deterministic Markdown summary table."""
    lines = [
        "## SmartDock PR CI Gate Summary",
        "",
        "| Stage | Status | Detail |",
        "| --- | --- | --- |",
    ]
    for r in results:
        status = "SKIP" if r.skipped else ("PASS" if r.passed else "FAIL")
        safe_detail = r.detail.replace("|", "\\|")
        lines.append(f"| `{r.name}` | **{status}** | {safe_detail} |")
    overall = "PASS" if all(r.passed for r in results) else "FAIL"
    lines.extend(["", f"**Overall:** **{overall}**", ""])
    return "\n".join(lines)


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(description="SmartDock free local-first PR CI gate")
    parser.add_argument("--repo-root", default=str(pathlib.Path(__file__).resolve().parents[1]))
    parser.add_argument("--base-ref", default=os.environ.get("CI_BASE_REF", "origin/master"))
    parser.add_argument("--head-ref", default=os.environ.get("CI_HEAD_REF", "HEAD"))
    parser.add_argument(
        "--min-coverage",
        type=float,
        default=float(os.environ.get("COVERAGE_MIN_PCT", str(MIN_COVERAGE_FLOOR))),
    )
    parser.add_argument("--full", action="store_true", help="Run full backend+frontend+converter verify")
    args = parser.parse_args(argv)

    results = run_all_stages(
        pathlib.Path(args.repo_root).resolve(),
        base_ref=args.base_ref,
        head_ref=args.head_ref,
        min_coverage=args.min_coverage,
        full=args.full,
    )
    summary = render_summary(results)
    print(summary)

    step_summary = os.environ.get("GITHUB_STEP_SUMMARY", "").strip()
    if step_summary:
        with open(step_summary, "a", encoding="utf-8") as fh:
            fh.write(summary + "\n")

    return 0 if all(r.passed for r in results) else 1


if __name__ == "__main__":  # pragma: no cover
    raise SystemExit(main())
