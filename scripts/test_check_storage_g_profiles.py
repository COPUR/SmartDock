"""Unit and repository acceptance tests for SMD-51 (Storage migration G: storage profile registry per bucket and purpose)."""

from __future__ import annotations

import pathlib

import pytest

import check_storage_g_profiles as gate

REPO_ROOT = pathlib.Path(__file__).resolve().parents[1]


def test_live_repository_passes_storage_g_gate_and_is_idempotent(
    capsys: pytest.CaptureFixture[str],
) -> None:
    report = gate.verify_storage_g_profiles(REPO_ROOT)
    assert report.errors == [], f"Unexpected errors: {report.errors}"
    assert set(report.components_verified) >= {
        "StorageProfileRegistry",
        "StorageBindingRegistry",
        "CredentialRefResolver",
        "StorageRegistryValidator",
        "PublicOssReadRouter",
        "SysOssPublicReadController",
        "v_draft_g_profile_registry.md",
    }

    rc1 = gate.main(["--repo-root", str(REPO_ROOT)])
    out1 = capsys.readouterr().out
    rc2 = gate.main(["--repo-root", str(REPO_ROOT)])
    out2 = capsys.readouterr().out
    assert rc1 == 0
    assert rc2 == 0
    assert out1 == out2


def test_gate_fails_closed_on_missing_registry_components_or_doc_tokens(
    tmp_path: pathlib.Path, capsys: pytest.CaptureFixture[str]
) -> None:
    rc = gate.main(["--repo-root", str(tmp_path)])
    out = capsys.readouterr().out
    assert rc == 1
    assert "FAIL" in out
    errs = " | ".join(gate.verify_storage_g_profiles(tmp_path).errors)
    assert "StorageProfileRegistry.java" in errs
    assert "StorageBindingRegistry.java" in errs
    assert "CredentialRefResolver.java" in errs
    assert "PublicOssReadRouter.java" in errs
    assert "v_draft_g_profile_registry.md" in errs

    # Partial repo with missing tokens in doc and Java sources also fails closed
    doc = tmp_path / "docs" / "storage-migration" / "v_draft_g_profile_registry.md"
    doc.parent.mkdir(parents=True, exist_ok=True)
    doc.write_text("# incomplete draft\n", encoding="utf-8")
    partial_errs = " | ".join(gate.verify_storage_g_profiles(tmp_path).errors)
    assert "E12" in partial_errs
    assert "E15" in partial_errs
