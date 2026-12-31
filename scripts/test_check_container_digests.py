"""Red-first TDD tests for SMD-24: immutable SHA-256 container image digest pinning & CI lint gate.

Trace: SMD-24 / UC-SMD-03 / SMD-FS-03 / SMD-F09 / UC-SMD-BACKLOG / SMD-F-24.
"""

from __future__ import annotations

import pathlib
import subprocess
import sys
from unittest import mock

import pytest

REPO_ROOT = pathlib.Path(__file__).resolve().parents[1]
BACKLOG_FEATURE = REPO_ROOT / "features" / "backlog" / "smd_24.feature"
SPEC_FEATURE = REPO_ROOT / "specs" / "features" / "security" / "supply-chain-hygiene.feature"

sys.path.insert(0, str(REPO_ROOT / "scripts"))


def _import_checker():
    import check_container_digests  # type: ignore[import-not-found]

    return check_container_digests


def _import_ci_gate():
    import ci_gate  # type: ignore[import-not-found]

    return ci_gate


def test_smd_24_gherkin_features_parse_with_traceability() -> None:
    assert BACKLOG_FEATURE.is_file(), "features/backlog/smd_24.feature missing"
    assert SPEC_FEATURE.is_file(), "specs/features/security/supply-chain-hygiene.feature missing"

    backlog_text = BACKLOG_FEATURE.read_text(encoding="utf-8")
    spec_text = SPEC_FEATURE.read_text(encoding="utf-8")
    for token in ("@SMD-24", "@UC-SMD-03", "@SMD-FS-03", "@SMD-F09", "@sha256:"):
        assert token in backlog_text
        assert token in spec_text


def test_repository_dockerfiles_and_compose_manifests_all_pinned_to_sha256() -> None:
    checker = _import_checker()
    report = checker.scan_repository(REPO_ROOT)
    assert len(report.dockerfiles_checked) >= 7
    assert len(report.compose_files_checked) >= 5
    assert report.errors == [], f"Unpinned container images in repo: {report.errors}"


def test_dockerfile_validator_accepts_pinned_multistage_arg_and_scratch_and_rejects_mutable(
    tmp_path: pathlib.Path,
) -> None:
    checker = _import_checker()
    digest = "a" * 64

    good_df = tmp_path / "Dockerfile"
    good_df.write_text(
        f"""
ARG BASE_IMAGE=python:3.12-slim@sha256:{digest}
FROM ${{BASE_IMAGE}} AS builder
FROM --platform=linux/amd64 nginx:1.27-alpine@sha256:{digest} AS web
FROM builder AS final_stage
FROM scratch
""".strip()
        + "\n",
        encoding="utf-8",
    )
    assert checker.check_dockerfile(good_df, repo_root=tmp_path) == []

    bad_df = tmp_path / "bad.Dockerfile"
    bad_df.write_text(
        """
ARG UNPINNED_BASE=python:3.12-slim
FROM nginx:1.27-alpine
FROM ${UNPINNED_BASE}
FROM ${UNDEFINED_ARG}
FROM redis:7-alpine@sha256:shortdigest
""".strip()
        + "\n",
        encoding="utf-8",
    )
    errs = checker.check_dockerfile(bad_df, repo_root=tmp_path)
    assert len(errs) == 4
    assert any("nginx:1.27-alpine" in e for e in errs)
    assert any("python:3.12-slim" in e for e in errs)
    assert any("UNDEFINED_ARG" in e for e in errs)
    assert any("shortdigest" in e for e in errs)


def test_compose_validator_handles_env_defaults_reset_tag_local_builds_and_rejects_unpinned(
    tmp_path: pathlib.Path,
) -> None:
    checker = _import_checker()
    digest = "b" * 64

    tools_dir = tmp_path / "tools"
    tools_dir.mkdir()
    (tools_dir / "Dockerfile").write_text(
        f"FROM python:3.12-slim@sha256:{digest}\n",
        encoding="utf-8",
    )

    good_compose = tmp_path / "docker-compose.yml"
    good_compose.write_text(
        f"""
services:
  postgres:
    image: postgres:17-alpine@sha256:{digest}
  minio:
    image: ${{MINIO_IMAGE:-pgsty/minio:RELEASE.2026-02-14T12-00-00Z@sha256:{digest}}}
  tools:
    build:
      context: ./tools
      args:
        BASE_IMAGE: ${{TOOLS_BASE_IMAGE:-python:3.12-slim@sha256:{digest}}}
    image: ${{SMARTDOCK_TOOLS_IMAGE:-smartdock-tools:1.0}}
  override_only:
    networks: !reset []
    ports:
      - "8080:8080"
""".strip()
        + "\n",
        encoding="utf-8",
    )
    assert checker.check_compose_file(good_compose, repo_root=tmp_path) == []

    bad_compose = tmp_path / "docker-compose.bad.yml"
    bad_compose.write_text(
        """
services:
  web:
    image: nginx:1.27-alpine
  cache:
    image: ${REDIS_IMAGE:-redis:7-alpine}
  worker:
    build:
      context: ./tools
      args:
        BASE_IMAGE: ${TOOLS_BASE_IMAGE:-python:3.12-slim}
    image: local-worker:1.0
  missing_build_df:
    build: ./nonexistent-context
    image: local-missing:1.0
""".strip()
        + "\n",
        encoding="utf-8",
    )
    errs = checker.check_compose_file(bad_compose, repo_root=tmp_path)
    assert len(errs) == 4
    assert any("nginx:1.27-alpine" in e for e in errs)
    assert any("redis:7-alpine" in e for e in errs)
    assert any("python:3.12-slim" in e for e in errs)
    assert any("nonexistent-context" in e for e in errs)


def test_cli_exit_codes_idempotency_trivy_and_ci_gate_wiring(tmp_path: pathlib.Path) -> None:
    checker = _import_checker()

    # Idempotent CLI pass on repository once pinned
    rc1 = checker.main(["--repo-root", str(REPO_ROOT)])
    rc2 = checker.main(["--repo-root", str(REPO_ROOT)])
    assert rc1 == 0 and rc2 == 0

    # CLI exits non-zero on unpinned repo
    (tmp_path / "Dockerfile").write_text("FROM nginx:1.27-alpine\n", encoding="utf-8")
    assert checker.main(["--repo-root", str(tmp_path)]) == 1

    # Invalid YAML fails closed
    bad_yml = tmp_path / "docker-compose.yml"
    bad_yml.write_text("services: [unclosed\n", encoding="utf-8")
    assert checker.check_compose_file(bad_yml, repo_root=tmp_path)

    # Trivy check helper handles present/failing/missing trivy cleanly
    with mock.patch("shutil.which", return_value="/usr/local/bin/trivy"):
        with mock.patch("subprocess.run", return_value=subprocess.CompletedProcess(["trivy"], 0, "ok", "")):
            assert checker.run_trivy_config_check(tmp_path) == []
        with mock.patch("subprocess.run", return_value=subprocess.CompletedProcess(["trivy"], 1, "", "misconfig")):
            assert checker.run_trivy_config_check(tmp_path)

    # Wired into scripts/ci_gate.py fallback verify stage
    ci_gate = _import_ci_gate()
    ci_src = (REPO_ROOT / "scripts" / "ci_gate.py").read_text(encoding="utf-8")
    assert "check_container_digests.py" in ci_src

    gate_repo = tmp_path / "gate_repo"
    (gate_repo / "scripts").mkdir(parents=True)
    (gate_repo / "scripts" / "check_container_digests.py").write_text("print('OK')\n", encoding="utf-8")
    with mock.patch.object(
        ci_gate,
        "_run_cmd",
        return_value=subprocess.CompletedProcess(["python3"], 0, stdout="OK\n", stderr=""),
    ):
        ok_stage = ci_gate.run_verify_stage(gate_repo, changed_files=["deploy/docker-compose.yml"])
    assert ok_stage.passed is True
    assert "container-digests" in ok_stage.detail

    with mock.patch.object(
        ci_gate,
        "_run_cmd",
        return_value=subprocess.CompletedProcess(["python3"], 1, stdout="", stderr="unpinned"),
    ):
        bad_stage = ci_gate.run_verify_stage(gate_repo, changed_files=["deploy/docker-compose.yml"])
    assert bad_stage.passed is False
    assert "container digest check failed" in bad_stage.detail

    # Container-only manifests under backend/ validate via container-digests without redundant Maven build
    assert (
        ci_gate._stack_has_code_changes(
            ["backend/ruoyi-admin/Dockerfile", "backend/script/docker/docker-compose.yml"],
            "backend/",
        )
        is False
    )
    assert ci_gate._stack_has_code_changes(["backend/pom.xml"], "backend/") is True

    # CLI --trivy flag path + missing trivy binary path
    with mock.patch("shutil.which", return_value=None):
        assert checker.run_trivy_config_check(tmp_path) == []
        assert checker.main(["--repo-root", str(REPO_ROOT), "--trivy"]) == 0

