"""RED-first unit and acceptance tests for SMD-3 / SMD-15 local-first CI governance & Trivy gate."""

from __future__ import annotations

import os
import pathlib
import subprocess
import sys
from unittest import mock

import pytest

REPO_ROOT = pathlib.Path(__file__).resolve().parents[1]
SMD3_FEATURE = REPO_ROOT / "features" / "backlog" / "smd_3.feature"
CI_GATE_SH = REPO_ROOT / "scripts" / "ci-gate.sh"
WORKFLOW_PATH = REPO_ROOT / ".github" / "workflows" / "pr-ci.yml"
MANIFEST_PATH = REPO_ROOT / "regression" / "smartdock.manifest"

sys.path.insert(0, str(REPO_ROOT / "scripts"))


def _import_gov():
    import ci_governance_gate  # type: ignore[import-not-found]

    return ci_governance_gate


def test_smd_3_gherkin_feature_and_ci_gate_sh_wrapper() -> None:
    assert SMD3_FEATURE.is_file(), f"Missing Gherkin spec: {SMD3_FEATURE}"
    text = SMD3_FEATURE.read_text(encoding="utf-8")
    for token in ("@SMD-3", "@UC-SMD-BACKLOG", "@SMD-FS-BACKLOG", "@SMD-F-3", "Scenario: SMD-3 is implemented as described"):
        assert token in text

    assert CI_GATE_SH.is_file() and os.access(CI_GATE_SH, os.X_OK), "scripts/ci-gate.sh must exist and be executable"
    sh_text = CI_GATE_SH.read_text(encoding="utf-8")
    assert "scripts/ci_gate.py" in sh_text
    assert "scripts/ci_governance_gate.py" in sh_text

    wf_text = WORKFLOW_PATH.read_text(encoding="utf-8")
    assert "trivy" in wf_text.lower()
    assert "scripts/ci-gate.sh" in wf_text
    assert "scripts/ci_gate.py" in wf_text


def test_trivy_stage_passes_clean_and_fails_closed_on_critical_or_missing_binary(tmp_path: pathlib.Path) -> None:
    gov = _import_gov()

    with mock.patch("shutil.which", return_value=None):
        missing = gov.run_trivy_stage(tmp_path)
    assert missing.passed is False
    assert "not found" in missing.detail

    calls: list[list[str]] = []

    def fake_ok(cmd, **kwargs):
        calls.append(list(cmd))
        return subprocess.CompletedProcess(cmd, 0, stdout="0 CRITICAL\n", stderr="")

    with mock.patch("shutil.which", return_value="/usr/local/bin/trivy"):
        with mock.patch.object(gov, "_run_cmd", side_effect=fake_ok):
            ok_res = gov.run_trivy_stage(tmp_path)
    assert ok_res.passed is True
    assert "CRITICAL" in " ".join(calls[0])

    def fake_crit(cmd, **kwargs):
        return subprocess.CompletedProcess(cmd, 1, stdout="", stderr="CRITICAL CVE detected")

    with mock.patch("shutil.which", return_value="/usr/local/bin/trivy"):
        with mock.patch.object(gov, "_run_cmd", side_effect=fake_crit):
            bad_res = gov.run_trivy_stage(tmp_path)
    assert bad_res.passed is False
    assert "CRITICAL" in bad_res.detail or "failed" in bad_res.detail


def test_regression_manifest_check_validates_entries_and_catches_shrink_or_duplicates(tmp_path: pathlib.Path) -> None:
    gov = _import_gov()

    # Live repo manifest passes against live collected test IDs
    live_res = gov.check_regression_manifest(REPO_ROOT)
    assert live_res.passed is True, live_res.detail

    # Missing manifest fails closed
    assert gov.check_regression_manifest(tmp_path).passed is False

    reg_dir = tmp_path / "regression"
    reg_dir.mkdir(parents=True)
    mfile = reg_dir / "smartdock.manifest"

    # Empty manifest fails closed
    mfile.write_text("# comment only\n\n", encoding="utf-8")
    assert gov.check_regression_manifest(tmp_path).passed is False

    # Duplicate entry fails closed
    mfile.write_text("scripts/test_a.py::test_1\nscripts/test_a.py::test_1\n", encoding="utf-8")
    dup_res = gov.check_regression_manifest(tmp_path, collected_ids={"scripts/test_a.py::test_1"})
    assert dup_res.passed is False
    assert "duplicate" in dup_res.detail.lower()

    # Missing/deleted test ID fails closed
    mfile.write_text("scripts/test_a.py::test_1\nscripts/test_a.py::test_deleted\n", encoding="utf-8")
    shrink_res = gov.check_regression_manifest(tmp_path, collected_ids={"scripts/test_a.py::test_1"})
    assert shrink_res.passed is False
    assert "test_deleted" in shrink_res.detail


def test_feature_adoption_and_open_blocker_checks_fail_closed(tmp_path: pathlib.Path) -> None:
    gov = _import_gov()

    # Clean diff passes
    clean_res = gov.check_feature_adoption_and_blockers(
        tmp_path,
        changed_files=["scripts/ci_governance_gate.py"],
        diff_text="+++ b/scripts/ci_governance_gate.py\n+x = 1\n",
    )
    assert clean_res.passed is True

    # Open BLOCKER marker in added diff lines fails closed
    blocker_res = gov.check_feature_adoption_and_blockers(
        tmp_path,
        changed_files=["docs/review.md"],
        diff_text="+++ b/docs/review.md\n+" + "BLOCKER" + ": unresolved critical finding\n",
    )
    assert blocker_res.passed is False
    assert "blocker" in blocker_res.detail.lower()

    # Dependency manifest modified without docs/adoption/*.md record fails closed
    dep_no_doc = gov.check_feature_adoption_and_blockers(
        tmp_path,
        changed_files=["backend/pom.xml"],
        diff_text="+++ b/backend/pom.xml\n+<version>1.2.3</version>\n",
    )
    assert dep_no_doc.passed is False
    assert "adoption" in dep_no_doc.detail.lower()

    # Dependency manifest modified WITH valid docs/adoption/*.md passes
    adopt_dir = tmp_path / "docs" / "adoption"
    adopt_dir.mkdir(parents=True)
    (adopt_dir / "pgjdbc.md").write_text("# Adoption\nJustification: security fix\nLicense: BSD-2-Clause\n", encoding="utf-8")
    dep_ok = gov.check_feature_adoption_and_blockers(
        tmp_path,
        changed_files=["backend/pom.xml", "docs/adoption/pgjdbc.md"],
        diff_text="+++ b/backend/pom.xml\n+<version>42.7.15</version>\n",
    )
    assert dep_ok.passed is True


def test_governance_main_is_idempotent_and_writes_no_partial_state_on_failure(
    tmp_path: pathlib.Path, monkeypatch: pytest.MonkeyPatch
) -> None:
    gov = _import_gov()
    summary_file = tmp_path / "summary.md"
    monkeypatch.setenv("GITHUB_STEP_SUMMARY", str(summary_file))

    ok_stages = [
        gov.StageResult("trivy", True, "0 critical findings"),
        gov.StageResult("regression-manifest", True, "25 ids verified"),
        gov.StageResult("governance-and-adoption", True, "0 open blockers"),
    ]
    with mock.patch.object(gov, "run_governance_stages", return_value=ok_stages):
        rc1 = gov.main(["--repo-root", str(tmp_path)])
        snap1 = sorted(p.name for p in tmp_path.iterdir())
        rc2 = gov.main(["--repo-root", str(tmp_path)])
        snap2 = sorted(p.name for p in tmp_path.iterdir())
    assert rc1 == 0 and rc2 == 0
    assert snap1 == snap2

    # Failing run returns non-zero and writes zero partial state files into repo_root
    repo_dir = tmp_path / "clean-repo"
    repo_dir.mkdir()
    monkeypatch.delenv("GITHUB_STEP_SUMMARY", raising=False)
    fail_stages = [gov.StageResult("trivy", False, "1 critical CVE")]
    with mock.patch.object(gov, "run_governance_stages", return_value=fail_stages):
        rc_fail = gov.main(["--repo-root", str(repo_dir)])
    assert rc_fail == 1
    assert list(repo_dir.iterdir()) == []
