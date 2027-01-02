#!/usr/bin/env python3
"""Unit tests for SmartDock SMD-57 upstream deployment and configuration assessment gate."""

from __future__ import annotations

import pathlib
import shutil

import check_smd57_deploy_config as gate


REPO_ROOT = pathlib.Path(__file__).resolve().parents[1]


def test_real_repository_passes_smd57_deploy_config_gate_idempotently() -> None:
    first = gate.validate_smd57_deploy_config(REPO_ROOT)
    second = gate.validate_smd57_deploy_config(REPO_ROOT)
    assert first == [], f"Expected 0 SMD-57 assessment errors, got: {first}"
    assert second == first
    assert gate.main(["--repo-root", str(REPO_ROOT)]) == 0


def test_missing_artifacts_fail_closed(tmp_path: pathlib.Path) -> None:
    errors = gate.validate_smd57_deploy_config(tmp_path)
    assert len(errors) >= 6
    assert any("smd_57.feature" in err for err in errors)
    assert any("upstream-deploy-config-assessment.md" in err for err in errors)
    assert any("docker-compose.yml" in err for err in errors)
    assert gate.main(["--repo-root", str(tmp_path)]) == 1


def test_regressed_fork_settings_nonempty_admin_urls_or_missing_trilingual_docs_fail_closed(
    tmp_path: pathlib.Path,
) -> None:
    for rel in gate.REQUIRED_FILES:
        src = REPO_ROOT / rel
        dst = tmp_path / rel
        dst.parent.mkdir(parents=True, exist_ok=True)
        shutil.copy2(src, dst)

    (tmp_path / "features/backlog/smd_57.feature").write_text("Feature: incomplete\n", encoding="utf-8")
    (tmp_path / "deploy/docker-compose.yml").write_text(
        "services:\n  postgres:\n    image: postgres:17\n    volumes:\n      - ./sql:/docker-entrypoint-initdb.d/05_demo_data.optional.sql\n",
        encoding="utf-8",
    )
    (tmp_path / "deploy/.env.example").write_text("HTTP_PORT=80\n", encoding="utf-8")
    (tmp_path / "deploy/frontend/Dockerfile").write_text("FROM nginx:1.27-alpine\n", encoding="utf-8")
    (tmp_path / "frontend/.env.development").write_text(
        "VITE_APP_MONITOR_ADMIN = 'http://localhost:9100'\nVITE_APP_SNAILJOB_ADMIN = 'http://localhost:8800'\n",
        encoding="utf-8",
    )
    (tmp_path / "frontend/.env.production").write_text(
        "VITE_APP_MONITOR_ADMIN = '/admin'\nVITE_APP_SNAILJOB_ADMIN = '/snailjob'\n",
        encoding="utf-8",
    )
    (tmp_path / "frontend/vite.config.ts").write_text("export default {};\n", encoding="utf-8")
    (tmp_path / "docs/deploy.tr.md").write_text("# Incomplete TR deploy doc 演示\n", encoding="utf-8")
    (tmp_path / "docs/decisions/upstream-deploy-config-assessment.tr.md").write_text(
        "# Incomplete TR decision\n", encoding="utf-8"
    )
    (tmp_path / "frontend/README.tr.md").write_text("# Incomplete TR frontend README 端口\n", encoding="utf-8")
    (tmp_path / "docs/decisions/README.tr.md").write_text("# Incomplete TR index\n", encoding="utf-8")

    errors = gate.validate_smd57_deploy_config(tmp_path)
    assert any("smd_57.feature missing" in err for err in errors)
    assert any("docker-compose.yml missing" in err for err in errors)
    assert any("must not mount 05_demo_data.optional.sql into initdb" in err for err in errors)
    assert any("deploy/.env.example missing" in err for err in errors)
    assert any("deploy/frontend/Dockerfile missing @sha256:" in err for err in errors)
    assert any("frontend/.env.development must keep VITE_APP_MONITOR_ADMIN empty" in err for err in errors)
    assert any("frontend/.env.production must keep VITE_APP_SNAILJOB_ADMIN empty" in err for err in errors)
    assert any("vite.config.ts missing" in err for err in errors)
    assert any("docs/deploy.tr.md missing" in err for err in errors)
    assert any("docs/deploy.tr.md contains untranslated CJK" in err for err in errors)
    assert any("upstream-deploy-config-assessment.tr.md missing" in err for err in errors)
    assert any("frontend/README.tr.md missing" in err for err in errors)
    assert any("frontend/README.tr.md contains untranslated CJK" in err for err in errors)
    assert any("docs/decisions/README.tr.md missing index link" in err for err in errors)
    assert gate.main(["--repo-root", str(tmp_path)]) == 1
