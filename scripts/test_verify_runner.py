"""Tests for unified verification runner scripts/verify.sh (SMD-11 / UC-SMD-04 / SMD-FS-02 / SMD-F06)."""

from __future__ import annotations

import os
import pathlib
import subprocess

REPO_ROOT = pathlib.Path(__file__).resolve().parents[1]
VERIFY_SH = REPO_ROOT / "scripts" / "verify.sh"


def _run_verify(args: list[str], extra_env: dict[str, str] | None = None) -> subprocess.CompletedProcess[str]:
    env = dict(os.environ)
    env["VERIFY_DRY_RUN"] = "1"
    if extra_env:
        env.update(extra_env)
    return subprocess.run(
        ["bash", str(VERIFY_SH), *args],
        cwd=str(REPO_ROOT),
        env=env,
        capture_output=True,
        text=True,
        timeout=30,
        check=False,
    )


def test_verify_sh_exists_and_runs_offline_tags_frontend_and_converter() -> None:
    assert VERIFY_SH.is_file(), "scripts/verify.sh must exist"
    res = _run_verify([], {"VERIFY_PG_UP": "0", "VERIFY_REDIS_UP": "0"})
    assert res.returncode == 0, res.stderr + res.stdout
    out = res.stdout
    assert "local,dev,p0probe" in out
    assert "realdb" not in out or "skipped (stores unreachable)" in out
    assert "vitest" in out.lower()
    assert "converter" in out.lower()
    assert "SUMMARY:" in out


def test_verify_sh_auto_enables_realdb_and_redteam_when_pg_and_redis_up() -> None:
    assert VERIFY_SH.is_file(), "scripts/verify.sh must exist"
    res = _run_verify([], {"VERIFY_PG_UP": "1", "VERIFY_REDIS_UP": "1"})
    assert res.returncode == 0, res.stderr + res.stdout
    out = res.stdout
    assert "local,dev,p0probe,realdb,redteam" in out
    assert "SUMMARY:" in out


def test_verify_sh_require_db_fails_fast_naming_down_store() -> None:
    assert VERIFY_SH.is_file(), "scripts/verify.sh must exist"
    res_pg = _run_verify(["--require-db"], {"VERIFY_PG_UP": "0", "VERIFY_REDIS_UP": "1"})
    assert res_pg.returncode != 0
    assert "postgres" in (res_pg.stderr + res_pg.stdout).lower()

    res_redis = _run_verify(["--require-db"], {"VERIFY_PG_UP": "1", "VERIFY_REDIS_UP": "0"})
    assert res_redis.returncode != 0
    assert "redis" in (res_redis.stderr + res_redis.stdout).lower()


def test_frontend_package_lock_exists() -> None:
    lock = REPO_ROOT / "frontend" / "package-lock.json"
    assert lock.is_file(), "frontend/package-lock.json must be committed for deterministic npm ci"
