"""Unit, contract matrix, migration drill, UI journey, and CI gate tests for SMD-50 (Storage migration F)."""

from __future__ import annotations

import pathlib

import pytest

import check_storage_f_matrix as gate
import storage_contract_matrix as matrix

REPO_ROOT = pathlib.Path(__file__).resolve().parents[1]


def test_live_repository_passes_storage_f_matrix_gate_and_is_idempotent(
    capsys: pytest.CaptureFixture[str],
) -> None:
    report = gate.verify_storage_f_matrix(REPO_ROOT)
    assert report.errors == [], f"Unexpected errors: {report.errors}"
    assert set(report.profiles_verified) >= {
        "storage-seaweedfs",
        "storage-rustfs",
        "storage-garage",
        "storage-ceph",
        "storage-silo",
        "storage-minio-els",
        "minio-transition",
        "storage-aws-s3",
    }

    rc1 = gate.main(["--repo-root", str(REPO_ROOT)])
    out1 = capsys.readouterr().out
    rc2 = gate.main(["--repo-root", str(REPO_ROOT)])
    out2 = capsys.readouterr().out
    assert rc1 == 0
    assert rc2 == 0
    assert out1 == out2


def test_pr_mode_runs_only_seaweedfs_while_nightly_mode_covers_all_backends_with_ceph_demo() -> None:
    pr_plan = matrix.build_matrix_plan(REPO_ROOT, mode="pr")
    assert pr_plan.mode == "pr"
    assert pr_plan.max_duration_minutes == 5
    assert [t.backend for t in pr_plan.live_targets] == ["seaweedfs"]
    assert pr_plan.live_targets[0].compose_profile == "storage-seaweedfs"
    assert pr_plan.offline_targets == []

    nightly_plan = matrix.build_matrix_plan(REPO_ROOT, mode="nightly")
    assert nightly_plan.mode == "nightly"
    assert nightly_plan.max_duration_minutes == 45
    live_backends = [t.backend for t in nightly_plan.live_targets]
    assert set(live_backends) == {
        "seaweedfs",
        "rustfs",
        "garage",
        "ceph",
        "silo",
        "minio-els",
        "minio",
    }
    ceph_target = next(t for t in nightly_plan.live_targets if t.backend == "ceph")
    assert ceph_target.compose_profile == "storage-ceph"
    assert "ceph/demo" in ceph_target.pinned_image
    assert "@sha256:" in ceph_target.pinned_image
    assert ceph_target.single_node_demo is True

    assert [t.backend for t in nightly_plan.offline_targets] == ["aws-s3"]
    assert nightly_plan.offline_targets[0].paid_ci_traffic is False

    with pytest.raises(matrix.ContractMatrixError):
        matrix.build_matrix_plan(REPO_ROOT, mode="invalid-mode")


def test_capability_expectations_migration_rollback_drill_and_turkish_ui_journey(
    tmp_path: pathlib.Path,
) -> None:
    cap_report = matrix.verify_capability_expectations()
    assert cap_report["passed"] is True
    assert cap_report["backends_checked"] == 8
    assert cap_report["garage_degradation_warn_verified"] is True
    assert cap_report["aws_s3_zero_paid_ci_verified"] is True

    drill = matrix.run_migration_and_rollback_drill(tmp_path / "drill")
    assert drill.passed is True
    assert drill.initial_synced_count == 3
    assert drill.final_synced_count == 1
    assert drill.verify_checksum_diff_count == 0
    assert drill.verify_missing_sys_oss_keys == 0
    assert drill.post_cutover_copied_back == ["2027/01/02/after-cutover.txt"]
    assert drill.rollback_checksum_diff_count == 0

    ui_report = matrix.verify_ui_storage_journey(REPO_ROOT)
    assert ui_report.passed is True
    assert ui_report.upload_wired is True
    assert ui_report.download_and_preview_wired is True
    assert ui_report.delete_wired is True
    assert ui_report.turkish_locale_verified is True


def test_cli_modes_and_fail_closed_negative_paths(
    tmp_path: pathlib.Path, capsys: pytest.CaptureFixture[str]
) -> None:
    assert matrix.main(["--repo-root", str(REPO_ROOT), "--mode", "pr", "--work-dir", str(tmp_path / "pr")]) == 0
    pr_out = capsys.readouterr().out
    assert "STORAGE_CONTRACT_MATRIX_OK" in pr_out
    assert "mode=pr" in pr_out

    assert (
        matrix.main(["--repo-root", str(REPO_ROOT), "--mode", "nightly", "--work-dir", str(tmp_path / "nightly")])
        == 0
    )
    nightly_out = capsys.readouterr().out
    assert "mode=nightly" in nightly_out

    # Empty repo fails closed in both matrix planner and gate verifier
    rc_bad = gate.main(["--repo-root", str(tmp_path / "empty")])
    bad_out = capsys.readouterr().out
    assert rc_bad == 1
    assert "FAIL" in bad_out
    errs = " | ".join(gate.verify_storage_f_matrix(tmp_path / "empty").errors)
    assert "storage_contract_matrix.py" in errs
    assert "StorageContractSuiteTest.java" in errs
    assert "v_draft_f_contract_test_matrix.md" in errs
