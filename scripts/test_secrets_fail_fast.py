"""Hygiene and gitleaks tests for SMD-14 (UC-SMD-03 / SMD-FS-03 / SMD-F10)."""

from __future__ import annotations

import pathlib
import subprocess

REPO_ROOT = pathlib.Path(__file__).resolve().parents[1]


def test_jwt_startup_validator_and_env_example_present() -> None:
    validator = (
        REPO_ROOT
        / "backend"
        / "ruoyi-admin"
        / "src"
        / "main"
        / "java"
        / "org"
        / "dromara"
        / "web"
        / "config"
        / "JwtSecretStartupValidator.java"
    )
    assert validator.is_file(), "JwtSecretStartupValidator.java must exist"
    text = validator.read_text(encoding="utf-8")
    assert "SMARTDOCK_JWT_SECRET" in text
    assert "IllegalStateException" in text

    env_ex = REPO_ROOT / ".env.example"
    assert env_ex.is_file(), ".env.example must exist"
    env_text = env_ex.read_text(encoding="utf-8")
    for key in ("SMARTDOCK_JWT_SECRET=", "SMARTDOCK_RSA_PRIVATE_KEY=", "SMARTDOCK_RSA_PUBLIC_KEY="):
        assert key in env_text, f".env.example missing {key}"


def test_gitleaks_config_has_no_allowlist_and_baseline_scan_is_clean(tmp_path: pathlib.Path) -> None:
    cfg = REPO_ROOT / ".gitleaks.toml"
    baseline = REPO_ROOT / ".gitleaks-baseline.json"
    assert cfg.is_file(), ".gitleaks.toml must exist"
    assert baseline.is_file(), ".gitleaks-baseline.json must exist"
    assert "allowlist" not in cfg.read_text(encoding="utf-8").lower(), (
        ".gitleaks.toml must not contain allowlists hiding real findings"
    )

    res = subprocess.run(
        [
            "gitleaks",
            "detect",
            "--source",
            str(REPO_ROOT),
            "--config",
            str(cfg),
            "--baseline-path",
            str(baseline),
            "--no-banner",
            "--exit-code",
            "1",
        ],
        capture_output=True,
        text=True,
        timeout=60,
        check=False,
    )
    assert res.returncode == 0, f"gitleaks reported new findings:\n{res.stdout}\n{res.stderr}"

    # Prove gitleaks fails on an injected synthetic leak in an isolated temp dir
    leak_file = tmp_path / "leak.txt"
    leak_file.write_text("token=" + "ghp_" + "A1B2C3D4E5F6G7H8I9J0K1L2M3N4O5P6Q7R8\n", encoding="utf-8")
    res_leak = subprocess.run(
        [
            "gitleaks",
            "detect",
            "--no-git",
            "--source",
            str(tmp_path),
            "--config",
            str(cfg),
            "--no-banner",
            "--exit-code",
            "1",
        ],
        capture_output=True,
        text=True,
        timeout=30,
        check=False,
    )
    assert res_leak.returncode != 0, "gitleaks must fail when a real secret pattern is injected"
