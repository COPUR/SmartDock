"""Acceptance and unit tests for SmartDock free hosted-runner PR CI pipeline.

Trace: PLT-743 / UC-PLT-743 / PLT-FS-743 / PLT-F-743.
"""

from __future__ import annotations

import json
import os
import pathlib
import subprocess
import sys
from unittest import mock

import pytest
import yaml

REPO_ROOT = pathlib.Path(__file__).resolve().parents[1]
WORKFLOW_PATH = REPO_ROOT / ".github" / "workflows" / "pr-ci.yml"
FEATURE_PATH = REPO_ROOT / "specs" / "features" / "ci" / "local-first-pr-pipeline.feature"

sys.path.insert(0, str(REPO_ROOT / "scripts"))


def _import_ci_gate():
    import ci_gate  # type: ignore[import-not-found]

    return ci_gate


def test_gherkin_feature_exists_and_declares_plt_743_scenarios() -> None:
    """Gherkin source of truth defines all three PLT-743 acceptance scenarios."""
    assert FEATURE_PATH.is_file(), f"Missing Gherkin feature: {FEATURE_PATH}"
    text = FEATURE_PATH.read_text(encoding="utf-8")
    for token in (
        "@PLT-743",
        "@UC-PLT-743",
        "@PLT-FS-743",
        "@PLT-F-743",
        "Scenario: PR CI runs on free hosted runners",
        "Scenario: Verification gate enforces tests and security",
        "Scenario: Strict public-repo anonymity",
    ):
        assert token in text, f"Missing expected token in feature: {token}"


def test_pr_ci_workflow_enforces_free_hosted_runner_sha_pins_and_minimal_perms() -> None:
    """Scenario 1: PR CI runs on free hosted runners with minimal perms and SHA-pinned actions."""
    assert WORKFLOW_PATH.is_file(), f"Missing workflow file: {WORKFLOW_PATH}"
    ci_gate = _import_ci_gate()
    errors = ci_gate.validate_workflow_file(WORKFLOW_PATH)
    assert errors == [], f"Workflow policy violations: {errors}"

    raw = WORKFLOW_PATH.read_text(encoding="utf-8")
    data = yaml.safe_load(raw)
    triggers = data.get("on") if "on" in data else data.get(True)
    assert isinstance(triggers, dict), "Workflow triggers must be a mapping"
    assert set(triggers.keys()) == {"pull_request"}, f"Expected pull_request-only trigger, got {triggers}"
    assert "pull_request_target" not in raw
    assert "self-hosted" not in raw
    assert "gitleaks-action" not in raw
    assert data.get("permissions") == {"contents": "read"}
    assert "scripts/ci_gate.py" in raw


def test_validate_workflow_rejects_pull_request_target_unpinned_and_paid_or_self_hosted(
    tmp_path: pathlib.Path,
) -> None:
    """Workflow policy validator fails closed on unsafe triggers, unpinned tags, broad perms, or self-hosted."""
    ci_gate = _import_ci_gate()
    bad_wf = tmp_path / "bad.yml"
    bad_wf.write_text(
        """
name: bad
on:
  pull_request_target:
    branches: [master]
permissions:
  contents: write
jobs:
  build:
    runs-on: [self-hosted, linux]
    steps:
      - uses: actions/checkout@v4
      - uses: gitleaks/gitleaks-action@v2
""".strip()
        + "\n",
        encoding="utf-8",
    )
    errors = ci_gate.validate_workflow_file(bad_wf)
    joined = "\n".join(errors)
    assert "pull_request_target" in joined
    assert "permissions" in joined
    assert "self-hosted" in joined
    assert "SHA" in joined
    assert "paid" in joined or "gitleaks-action" in joined


def test_verify_stage_delegates_to_scripts_verify_sh_when_present(tmp_path: pathlib.Path) -> None:
    """Scenario 2: When scripts/verify.sh exists, ci_gate delegates to it with appropriate flags."""
    ci_gate = _import_ci_gate()
    scripts_dir = tmp_path / "scripts"
    scripts_dir.mkdir(parents=True)
    verify_sh = scripts_dir / "verify.sh"
    verify_sh.write_text("#!/usr/bin/env bash\necho verify_ok\n", encoding="utf-8")
    verify_sh.chmod(0o755)

    captured: list[list[str]] = []

    def fake_run(cmd, **kwargs):
        captured.append(list(cmd))
        return subprocess.CompletedProcess(cmd, 0, stdout="SUMMARY: status=PASS\n", stderr="")

    with mock.patch.object(ci_gate, "_run_cmd", side_effect=fake_run):
        res = ci_gate.run_verify_stage(tmp_path, changed_files=["docs/readme.md"], full=False)
    assert res.passed is True
    assert captured, "Expected scripts/verify.sh to be invoked"
    assert captured[0][0] == "bash"
    assert captured[0][1].endswith("scripts/verify.sh")
    assert "--skip-backend" in captured[0]
    assert "--skip-frontend" in captured[0]

    captured.clear()
    with mock.patch.object(ci_gate, "_run_cmd", side_effect=fake_run):
        res_full = ci_gate.run_verify_stage(tmp_path, changed_files=["backend/pom.xml", "frontend/src/a.ts"], full=False)
    assert res_full.passed is True
    assert "--skip-backend" not in captured[0]
    assert "--skip-frontend" not in captured[0]


def test_verify_stage_fails_non_zero_when_verify_sh_fails(tmp_path: pathlib.Path) -> None:
    """Verification stage fails closed when scripts/verify.sh exits non-zero."""
    ci_gate = _import_ci_gate()
    scripts_dir = tmp_path / "scripts"
    scripts_dir.mkdir(parents=True)
    verify_sh = scripts_dir / "verify.sh"
    verify_sh.write_text("#!/usr/bin/env bash\nexit 1\n", encoding="utf-8")
    verify_sh.chmod(0o755)

    def fake_run(cmd, **kwargs):
        return subprocess.CompletedProcess(cmd, 1, stdout="", stderr="unit test failure")

    with mock.patch.object(ci_gate, "_run_cmd", side_effect=fake_run):
        res = ci_gate.run_verify_stage(tmp_path, changed_files=["backend/a.java"], full=False)
    assert res.passed is False
    assert "verify.sh" in res.detail


def test_verify_stage_fallback_runs_converter_and_changed_stacks_without_verify_sh(
    tmp_path: pathlib.Path,
) -> None:
    """Before PR #2 lands scripts/verify.sh, fallback runs converter + any changed backend/frontend suites."""
    ci_gate = _import_ci_gate()
    (tmp_path / "deploy" / "converter" / "tests").mkdir(parents=True)
    (tmp_path / "backend").mkdir(parents=True)
    (tmp_path / "frontend").mkdir(parents=True)

    calls: list[list[str]] = []

    def fake_run(cmd, **kwargs):
        calls.append(list(cmd))
        return subprocess.CompletedProcess(cmd, 0, stdout="OK\n", stderr="")

    with mock.patch.object(ci_gate, "_run_cmd", side_effect=fake_run):
        res = ci_gate.run_verify_stage(
            tmp_path,
            changed_files=["backend/pom.xml", "frontend/src/App.vue"],
            full=False,
        )
    assert res.passed is True
    flat = [" ".join(c) for c in calls]
    assert any("mvn" in c for c in flat)
    assert any("vitest" in c for c in flat)
    assert any("unittest" in c for c in flat)


def test_coverage_ratchet_enforces_bundle_and_per_module_85_floor(tmp_path: pathlib.Path) -> None:
    """Coverage ratchet enforces >=85% bundle and per-module and rejects weakening threshold below 85%."""
    ci_gate = _import_ci_gate()

    with pytest.raises(ValueError, match="85"):
        ci_gate.enforce_coverage_floor(80.0)

    cov_json = tmp_path / "coverage.json"
    cov_json.write_text(
        json.dumps(
            {
                "totals": {"percent_covered": 91.2},
                "files": {
                    "scripts/ci_gate.py": {"summary": {"percent_covered": 91.2}},
                },
            }
        ),
        encoding="utf-8",
    )
    ok_res = ci_gate.evaluate_python_coverage_json(cov_json, min_pct=85.0)
    assert ok_res.passed is True
    assert "91.2%" in ok_res.detail

    cov_json.write_text(
        json.dumps(
            {
                "totals": {"percent_covered": 88.0},
                "files": {
                    "scripts/ci_gate.py": {"summary": {"percent_covered": 94.0}},
                    "scripts/helper.py": {"summary": {"percent_covered": 72.5}},
                },
            }
        ),
        encoding="utf-8",
    )
    low_mod = ci_gate.evaluate_python_coverage_json(cov_json, min_pct=85.0)
    assert low_mod.passed is False
    assert "scripts/helper.py" in low_mod.detail


def test_coverage_ratchet_parses_jacoco_xml_and_vitest_json(tmp_path: pathlib.Path) -> None:
    """Coverage ratchet validates JaCoCo XML and Vitest coverage-summary.json when present."""
    ci_gate = _import_ci_gate()

    jacoco = tmp_path / "jacoco.xml"
    jacoco.write_text(
        '<report name="smartdock"><counter type="LINE" missed="10" covered="90"/></report>',
        encoding="utf-8",
    )
    assert ci_gate.evaluate_jacoco_xml(jacoco, min_pct=85.0).passed is True

    jacoco.write_text(
        '<report name="smartdock"><counter type="LINE" missed="30" covered="70"/></report>',
        encoding="utf-8",
    )
    assert ci_gate.evaluate_jacoco_xml(jacoco, min_pct=85.0).passed is False

    vitest = tmp_path / "coverage-summary.json"
    vitest.write_text(json.dumps({"total": {"lines": {"pct": 89.5}}}), encoding="utf-8")
    assert ci_gate.evaluate_vitest_summary(vitest, min_pct=85.0).passed is True

    vitest.write_text(json.dumps({"total": {"lines": {"pct": 64.0}}}), encoding="utf-8")
    assert ci_gate.evaluate_vitest_summary(vitest, min_pct=85.0).passed is False


def test_gitleaks_stage_scans_pr_commit_range_and_fails_on_leaks(tmp_path: pathlib.Path) -> None:
    """Gitleaks stage scans PR commits with zero allowlists and fails closed on findings."""
    ci_gate = _import_ci_gate()
    (tmp_path / ".gitleaks.toml").write_text("[extend]\nuseDefault = true\n", encoding="utf-8")

    captured: list[list[str]] = []

    def fake_ok(cmd, **kwargs):
        captured.append(list(cmd))
        return subprocess.CompletedProcess(cmd, 0, stdout="no leaks found\n", stderr="")

    with mock.patch("shutil.which", return_value="/usr/local/bin/gitleaks"):
        with mock.patch.object(ci_gate, "_run_cmd", side_effect=fake_ok):
            res = ci_gate.run_gitleaks_stage(tmp_path, base_ref="origin/master", head_ref="HEAD")
    assert res.passed is True
    assert any("--log-opts=origin/master..HEAD" in a for a in captured[0])
    assert "--config" in captured[0]

    def fake_leak(cmd, **kwargs):
        return subprocess.CompletedProcess(cmd, 1, stdout="", stderr="leaks found: 1")

    with mock.patch("shutil.which", return_value="/usr/local/bin/gitleaks"):
        with mock.patch.object(ci_gate, "_run_cmd", side_effect=fake_leak):
            fail_res = ci_gate.run_gitleaks_stage(tmp_path, base_ref="origin/master", head_ref="HEAD")
    assert fail_res.passed is False


def test_test_integrity_detects_skipped_or_weakened_tests_in_diff() -> None:
    """Scenario 2: Newly introduced test skips or weakened assertions fail the gate."""
    ci_gate = _import_ci_gate()

    clean_diff = (
        "diff --git a/scripts/test_sample.py b/scripts/test_sample.py\n"
        "+++ b/scripts/test_sample.py\n"
        "+def test_real():\n"
        "+    assert 2 + 2 == 4\n"
    )
    assert ci_gate.check_diff_test_integrity(clean_diff) == []

    skip_marker = "@" + "pytest.mark." + "skip(reason='later')"
    weak_assert = "assert " + "True"
    bad_diff = (
        "diff --git a/scripts/test_sample.py b/scripts/test_sample.py\n"
        "+++ b/scripts/test_sample.py\n"
        f"+{skip_marker}\n"
        "+def test_skipped():\n"
        f"+    {weak_assert}\n"
    )
    violations = ci_gate.check_diff_test_integrity(bad_diff)
    assert violations, "Expected skip/weak-assert violation"


def test_run_all_stages_and_edge_cases(tmp_path: pathlib.Path) -> None:
    """Covers run_all_stages orchestration, missing tools, missing workflows, and invalid YAML."""
    ci_gate = _import_ci_gate()

    assert ci_gate.validate_workflow_file(tmp_path / "missing.yml")
    broken_yaml = tmp_path / "broken.yml"
    broken_yaml.write_text("jobs: [unclosed\n", encoding="utf-8")
    assert ci_gate.validate_workflow_file(broken_yaml)

    scalar_yaml = tmp_path / "scalar.yml"
    scalar_yaml.write_text("just-a-string\n", encoding="utf-8")
    assert ci_gate.validate_workflow_file(scalar_yaml)

    no_jobs = tmp_path / "no_jobs.yml"
    no_jobs.write_text("on:\n  pull_request:\npermissions:\n  contents: read\nconcurrency:\n  cancel-in-progress: true\n", encoding="utf-8")
    assert ci_gate.validate_workflow_file(no_jobs)

    with mock.patch("shutil.which", return_value=None):
        no_gl = ci_gate.run_gitleaks_stage(tmp_path, base_ref="a", head_ref="b")
    assert no_gl.passed is False
    assert "not found" in no_gl.detail

    missing_cov = ci_gate.evaluate_python_coverage_json(tmp_path / "nope.json", min_pct=85.0)
    assert missing_cov.passed is False

    no_counter = tmp_path / "empty_jacoco.xml"
    no_counter.write_text('<report name="empty"></report>', encoding="utf-8")
    assert ci_gate.evaluate_jacoco_xml(no_counter, min_pct=85.0).passed is False

    (tmp_path / "LICENSE").write_text("Apache-2.0\n", encoding="utf-8")
    (tmp_path / "NOTICE").write_text("SmartDock derived from RuoYi-Vue-Plus\n", encoding="utf-8")
    wf_dir = tmp_path / ".github" / "workflows"
    wf_dir.mkdir(parents=True)
    (wf_dir / "pr-ci.yml").write_text(WORKFLOW_PATH.read_text(encoding="utf-8"), encoding="utf-8")

    with (
        mock.patch.object(ci_gate, "get_git_diff_and_commits", return_value=("", "")),
        mock.patch.object(ci_gate, "check_commit_anonymity", return_value=[]),
        mock.patch.object(ci_gate, "get_git_changed_files", return_value=[]),
        mock.patch.object(
            ci_gate,
            "run_gitleaks_stage",
            return_value=ci_gate.StageResult("gitleaks", True, "0 leaks"),
        ),
        mock.patch.object(
            ci_gate,
            "run_verify_stage",
            return_value=ci_gate.StageResult("verify", True, "ok"),
        ),
        mock.patch.object(
            ci_gate,
            "run_python_scripts_coverage_stage",
            return_value=ci_gate.StageResult("coverage-python", True, "bundle=95.0%"),
        ),
    ):
        stages = ci_gate.run_all_stages(tmp_path, base_ref="origin/master", head_ref="HEAD")
    assert all(s.passed for s in stages)
    assert [s.name for s in stages] == [
        "workflow-policy",
        "anonymity-and-notice",
        "test-integrity",
        "gitleaks",
        "verify",
        "coverage-python",
    ]


def test_anonymity_and_notice_checks_enforce_public_repo_hygiene(tmp_path: pathlib.Path) -> None:
    """Scenario 3: Hygiene rejects local host paths/emails and verifies NOTICE + LICENSE remain intact."""
    ci_gate = _import_ci_gate()

    (tmp_path / "LICENSE").write_text("Apache License 2.0\n", encoding="utf-8")
    (tmp_path / "NOTICE").write_text(
        "SmartDock\nIt is derived from RuoYi-Vue-Plus.\n",
        encoding="utf-8",
    )
    assert ci_gate.check_notice_integrity(tmp_path) == []

    (tmp_path / "NOTICE").write_text("stripped\n", encoding="utf-8")
    notice_errors = ci_gate.check_notice_integrity(tmp_path)
    assert notice_errors, "Expected NOTICE attribution check to fail when stripped"

    fake_mac_path = "/" + "Users" + "/demo-person/work/SmartDock"
    fake_lin_path = "/" + "home" + "/demo-person/work/SmartDock"
    fake_email = "person.name" + "@" + "gmail.com"
    dirty_diff = (
        "diff --git a/docs/note.md b/docs/note.md\n"
        "+++ b/docs/note.md\n"
        f"+path={fake_mac_path}\n"
        f"+other={fake_lin_path}\n"
        f"+contact={fake_email}\n"
    )
    findings = ci_gate.check_anonymity_text(dirty_diff, source_label="diff")
    assert len(findings) >= 3

    clean_commit_meta = "linux-agent-host-pilot[bot] <373034877+linux-agent-host-pilot[bot]@users.noreply.github.com>"
    assert ci_gate.check_anonymity_text(clean_commit_meta, source_label="commits") == []


def test_main_publishes_summary_and_exits_non_zero_on_any_failure(
    tmp_path: pathlib.Path, monkeypatch: pytest.MonkeyPatch
) -> None:
    """Main entry publishes clear Markdown summary to GITHUB_STEP_SUMMARY and exits non-zero on failure."""
    ci_gate = _import_ci_gate()
    summary_file = tmp_path / "step-summary.md"
    monkeypatch.setenv("GITHUB_STEP_SUMMARY", str(summary_file))

    passing = ci_gate.StageResult(name="workflow-policy", passed=True, detail="ok")
    failing = ci_gate.StageResult(name="gitleaks", passed=False, detail="1 leak found")

    with mock.patch.object(ci_gate, "run_all_stages", return_value=[passing, failing]):
        code = ci_gate.main(["--repo-root", str(tmp_path), "--base-ref", "origin/master", "--head-ref", "HEAD"])
    assert code == 1
    body = summary_file.read_text(encoding="utf-8")
    assert "SmartDock PR CI Gate Summary" in body
    assert "workflow-policy" in body
    assert "gitleaks" in body
    assert "FAIL" in body

    with mock.patch.object(ci_gate, "run_all_stages", return_value=[passing]):
        ok_code = ci_gate.main(["--repo-root", str(tmp_path), "--base-ref", "origin/master", "--head-ref", "HEAD"])
    assert ok_code == 0


def test_python_scripts_coverage_stage_and_git_helpers(tmp_path: pathlib.Path) -> None:
    """Covers run_python_scripts_coverage_stage, git diff helpers, and fallback failure branches."""
    ci_gate = _import_ci_gate()

    # No scripts/test_*.py -> skipped pass
    skipped = ci_gate.run_python_scripts_coverage_stage(tmp_path, min_pct=85.0)
    assert skipped.passed is True
    assert skipped.skipped is True

    scripts_dir = tmp_path / "scripts"
    scripts_dir.mkdir(parents=True)
    (scripts_dir / "mod.py").write_text("def ok():\n    return 1\n", encoding="utf-8")
    (scripts_dir / "test_mod.py").write_text("import mod\ndef test_ok():\n    assert mod.ok() == 1\n", encoding="utf-8")

    # Real pytest + coverage execution on the tiny temp repo
    real_res = ci_gate.run_python_scripts_coverage_stage(tmp_path, min_pct=85.0)
    assert real_res.passed is True
    assert "100.0%" in real_res.detail

    # Failing pytest returns failed StageResult
    with mock.patch.object(
        ci_gate,
        "_run_cmd",
        return_value=subprocess.CompletedProcess(["pytest"], 1, stdout="1 failed\n", stderr=""),
    ):
        fail_cov = ci_gate.run_python_scripts_coverage_stage(tmp_path, min_pct=85.0)
    assert fail_cov.passed is False

    # Git diff/log helpers with primary + fallback invocation
    seq = [
        subprocess.CompletedProcess(["git"], 1, stdout="", stderr="err"),
        subprocess.CompletedProcess(["git"], 0, stdout="scripts/ci_gate.py\nREADME.md\n", stderr=""),
    ]
    with mock.patch.object(ci_gate, "_run_cmd", side_effect=seq):
        changed = ci_gate.get_git_changed_files(tmp_path, base_ref="a", head_ref="b")
    assert changed == ["scripts/ci_gate.py", "README.md"]

    diff_seq = [
        subprocess.CompletedProcess(["git"], 1, stdout="", stderr="err"),
        subprocess.CompletedProcess(["git"], 0, stdout="+hello\n", stderr=""),
        subprocess.CompletedProcess(["git"], 0, stdout="bot <bot@users.noreply.github.com> msg\n", stderr=""),
    ]
    with mock.patch.object(ci_gate, "_run_cmd", side_effect=diff_seq):
        d_txt, l_txt = ci_gate.get_git_diff_and_commits(tmp_path, base_ref="a", head_ref="b")
    assert d_txt == "+hello\n"
    assert "bot" in l_txt

    # Fallback verify failure branches + missing LICENSE/NOTICE
    assert ci_gate.check_notice_integrity(tmp_path / "empty_dir")
    (tmp_path / "backend").mkdir()
    (tmp_path / "frontend").mkdir()
    (tmp_path / "deploy" / "converter" / "tests").mkdir(parents=True)
    fail_proc = subprocess.CompletedProcess(["cmd"], 1, stdout="", stderr="boom")
    with mock.patch.object(ci_gate, "_run_cmd", return_value=fail_proc):
        assert ci_gate.run_verify_stage(tmp_path, changed_files=["backend/a.java"]).passed is False
        assert ci_gate.run_verify_stage(tmp_path, changed_files=["frontend/a.ts"]).passed is False
        assert ci_gate.run_verify_stage(tmp_path, changed_files=["README.md"]).passed is False


def test_verify_stage_skips_builds_for_markdown_only_docs_and_runs_i18n_gate(
    tmp_path: pathlib.Path,
) -> None:
    """Markdown-only docs under backend/ and frontend/ skip Maven/Vitest while running docs i18n link check."""
    ci_gate = _import_ci_gate()
    (tmp_path / "backend").mkdir()
    (tmp_path / "frontend").mkdir()
    (tmp_path / "scripts").mkdir()
    (tmp_path / "scripts" / "check_docs_i18n_links.py").write_text("print('PASS')\n", encoding="utf-8")

    calls: list[list[str]] = []

    def fake_ok(cmd, **kwargs):
        calls.append(list(cmd))
        return subprocess.CompletedProcess(cmd, 0, stdout="PASS\n", stderr="")

    with mock.patch.object(ci_gate, "_run_cmd", side_effect=fake_ok):
        res = ci_gate.run_verify_stage(
            tmp_path,
            changed_files=["backend/AGENTS.en.md", "frontend/README.tr.md", "README.en.md"],
            full=False,
        )
    assert res.passed is True
    assert "docs-i18n" in res.detail
    flat = [" ".join(c) for c in calls]
    assert not any("mvn" in c for c in flat)
    assert not any("vitest" in c for c in flat)
    assert any("check_docs_i18n_links.py" in c for c in flat)

    fail_proc = subprocess.CompletedProcess(["python3"], 1, stdout="", stderr="broken link")
    with mock.patch.object(ci_gate, "_run_cmd", return_value=fail_proc):
        fail_res = ci_gate.run_verify_stage(
            tmp_path,
            changed_files=["backend/README.en.md"],
            full=False,
        )
    assert fail_res.passed is False
    assert "docs i18n link check failed" in fail_res.detail



def test_owner_identity_is_blocked_and_org_slug_is_allowed() -> None:
    ci_gate = _import_ci_gate()
    owner_name = "".join(chr(c) for c in (65, 108, 105, 32, 67, 111, 112, 117, 114))
    owner_name_cedilla = "".join(chr(c) for c in (65, 108, 105, 32, 199, 111, 112, 117, 114))
    assert ci_gate.contains_owner_identity(owner_name)
    assert ci_gate.contains_owner_identity(owner_name_cedilla)
    assert not ci_gate.contains_owner_identity("COPUR/SmartDock")
    findings = ci_gate.check_anonymity_text("+" + owner_name, source_label="diff")
    assert any("owner identity" in item for item in findings)


def test_upstream_reachable_commits_ignore_contributor_emails_but_not_owner() -> None:
    ci_gate = _import_ci_gate()
    contributor = "Contributor <person" + chr(64) + "qq.com>"
    assert ci_gate.check_anonymity_text(contributor, source_label="commits", owner_only=True) == []
    assert ci_gate.check_anonymity_text(contributor, source_label="commits", owner_only=False)
