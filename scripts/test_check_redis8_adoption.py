"""Red-first TDD tests for SMD-39: Redis 7 -> 8 upgrade & feature-adoption CI gate.

Trace: SMD-39 / UC-SMD-07 / SMD-FS-07 / SMD-F21 / UC-SMD-BACKLOG / SMD-F-39.
"""

from __future__ import annotations

import pathlib
import subprocess
import sys
from unittest import mock

REPO_ROOT = pathlib.Path(__file__).resolve().parents[1]
BACKLOG_FEATURE = REPO_ROOT / "features" / "backlog" / "smd_39.feature"
SPEC_FEATURE = REPO_ROOT / "specs" / "features" / "upgrades" / "datastore-and-vite-upgrades.feature"
EXPECTED_REDIS8_IMAGE = (
    "redis:8-alpine@sha256:7c001f908c1ff6b7cb87fabf75dce17abea4de0f4a4a1e26d94a43a7c2a4ddb2"
)

sys.path.insert(0, str(REPO_ROOT / "scripts"))


def _import_redis8_checker():
    import check_redis8_adoption  # type: ignore[import-not-found]

    return check_redis8_adoption


def _import_ci_gate():
    import ci_gate  # type: ignore[import-not-found]

    return ci_gate


def _write_valid_fixture_repo(root: pathlib.Path) -> None:
    """Populate a minimal valid repository tree satisfying all Redis 8 adoption checks."""
    (root / "deploy").mkdir(parents=True, exist_ok=True)
    (root / "backend" / "script" / "docker").mkdir(parents=True, exist_ok=True)
    (root / "docs" / "decisions").mkdir(parents=True, exist_ok=True)

    (root / "deploy" / "docker-compose.yml").write_text(
        f"""
name: smartdock
services:
  redis:
    image: {EXPECTED_REDIS8_IMAGE}
    command:
      - redis-server
      - --requirepass
      - ${{REDIS_PASSWORD:?required}}
      - --appendonly
      - "yes"
      - --maxmemory
      - 256mb
      - --maxmemory-policy
      - volatile-lru
    volumes:
      - ./data/redis:/data
""".strip()
        + "\n",
        encoding="utf-8",
    )

    (root / "backend" / "script" / "docker" / "docker-compose.yml").write_text(
        f"""
services:
  redis:
    image: {EXPECTED_REDIS8_IMAGE}
    container_name: redis
""".strip()
        + "\n",
        encoding="utf-8",
    )

    record_body = f"""
# Redis 7 -> 8 Feature-Adoption Record (SMD-39)

- Upgrade: Redis 7 -> Redis 8 (`{EXPECTED_REDIS8_IMAGE}`)
- Hash field expiration (`HEXPIRE` / `HSETEX`): Deferred because SmartDock manages TTLs via Redisson 3.52.0 `RBucket` / `RMapCache`.
- I/O threading (`io-threads`): Adopted Redis 8 engine improvements while keeping default single-threaded I/O under `cpus: 1.0`.
- Built-in data structures (JSON, Time Series, Bloom/Probabilistic, Vector Sets): Justified no-adoption because PostgreSQL 18 is the system of record and Redis stays within `maxmemory 256mb`.
- Redisson 3.52.0 compatibility (`RLock`, `RRateLimiter`, `RBucket`, refresh-token rotation): Adopted and verified against live `redis:8-alpine`.
- Persistence & upgrade runbook (`appendonly` / `BGSAVE`): Adopted safe backup-before-swap procedure for `./data/redis`.
""".strip() + "\n"

    for name in (
        "redis-8-feature-adoption.md",
        "redis-8-feature-adoption.en.md",
        "redis-8-feature-adoption.tr.md",
    ):
        (root / "docs" / "decisions" / name).write_text(record_body, encoding="utf-8")

    (root / "docs" / "decisions" / "README.md").write_text(
        "| 2027-01-01 | [Redis 8](redis-8-feature-adoption.md) | Redis 8 |\n",
        encoding="utf-8",
    )
    (root / "docs" / "decisions" / "README.en.md").write_text(
        "| 2027-01-01 | [Redis 8](redis-8-feature-adoption.en.md) | Redis 8 |\n",
        encoding="utf-8",
    )
    (root / "docs" / "decisions" / "README.tr.md").write_text(
        "| 2027-01-01 | [Redis 8](redis-8-feature-adoption.tr.md) | Redis 8 |\n",
        encoding="utf-8",
    )

    for rel in ("docs/deploy.md", "docs/deploy.en.md", "docs/deploy.tr.md"):
        (root / rel).write_text(
            "| redis | redis:8-alpine | Redis 8 (AOF / BGSAVE upgrade runbook) |\n",
            encoding="utf-8",
        )

    for rel in ("README.md", "README.en.md", "README.zh.md"):
        (root / rel).write_text("SmartDock runs on PostgreSQL 18 and Redis 8.\n", encoding="utf-8")


def test_smd_39_gherkin_features_exist_and_carry_trace_tags() -> None:
    assert BACKLOG_FEATURE.is_file(), "Missing features/backlog/smd_39.feature"
    assert SPEC_FEATURE.is_file(), "Missing specs/features/upgrades/datastore-and-vite-upgrades.feature"

    backlog_txt = BACKLOG_FEATURE.read_text(encoding="utf-8")
    spec_txt = SPEC_FEATURE.read_text(encoding="utf-8")
    for token in (
        "@SMD-39",
        "@UC-SMD-07",
        "@SMD-FS-07",
        "@SMD-F21",
        "HEXPIRE",
        "io-threads",
        "Redisson",
        "RLock",
        "RRateLimiter",
        "appendonly",
    ):
        assert token in backlog_txt, f"Missing {token} in {BACKLOG_FEATURE}"
        assert token in spec_txt, f"Missing {token} in {SPEC_FEATURE}"


def test_repository_passes_redis8_feature_adoption_and_manifest_gate() -> None:
    checker = _import_redis8_checker()
    report_first = checker.verify_repository(REPO_ROOT)
    report_second = checker.verify_repository(REPO_ROOT)
    assert report_first == report_second, "Redis 8 adoption verification must be deterministic and idempotent"
    assert report_first.errors == [], f"Repository failed Redis 8 adoption gate: {report_first.errors}"
    assert report_first.pinned_image == EXPECTED_REDIS8_IMAGE
    assert checker.main(["--repo-root", str(REPO_ROOT)]) == 0


def test_valid_fixture_passes_and_mutations_fail_closed(tmp_path: pathlib.Path) -> None:
    checker = _import_redis8_checker()
    _write_valid_fixture_repo(tmp_path)
    ok_report = checker.verify_repository(tmp_path)
    assert ok_report.errors == []
    assert checker.main(["--repo-root", str(tmp_path)]) == 0

    # 1) Legacy redis:7-alpine image or missing --appendonly/--requirepass must fail closed
    (tmp_path / "deploy" / "docker-compose.yml").write_text(
        """
services:
  redis:
    image: redis:7-alpine@sha256:7f7d30b7fdd09467bac58198a1f166dd69789d348d4fe859cccb20e0cf287fbe
    command: ["redis-server"]
""".strip()
        + "\n",
        encoding="utf-8",
    )
    bad_compose = checker.verify_repository(tmp_path)
    assert any("redis:8-alpine@sha256:" in e for e in bad_compose.errors)
    assert any("--requirepass" in e for e in bad_compose.errors)
    assert any("--appendonly" in e for e in bad_compose.errors)

    # 2) Legacy redis:7.2.8 in backend/script/docker/docker-compose.yml or stale Redis 7 docs must fail closed
    _write_valid_fixture_repo(tmp_path)
    (tmp_path / "backend" / "script" / "docker" / "docker-compose.yml").write_text(
        """
services:
  redis:
    image: redis:7.2.8@sha256:bb1b66279bfacf671eda2cc593258aa1cbc675c532ea243e74033c17f1fb4de2
""".strip()
        + "\n",
        encoding="utf-8",
    )
    (tmp_path / "docs" / "deploy.en.md").write_text("| redis | redis:7-alpine | stale |\n", encoding="utf-8")
    (tmp_path / "README.en.md").write_text("Requires Redis 7.\n", encoding="utf-8")
    bad_refs = checker.verify_repository(tmp_path)
    assert any("backend/script/docker/docker-compose.yml" in e for e in bad_refs.errors)
    assert any("docs/deploy.en.md" in e for e in bad_refs.errors)
    assert any("README.en.md" in e for e in bad_refs.errors)

    # 3) Incomplete feature-adoption record or missing decision index link must fail closed
    _write_valid_fixture_repo(tmp_path)
    (tmp_path / "docs" / "decisions" / "redis-8-feature-adoption.en.md").write_text(
        "# Incomplete record without evaluated Redis 8 topics\n",
        encoding="utf-8",
    )
    (tmp_path / "docs" / "decisions" / "README.tr.md").write_text("# Empty index\n", encoding="utf-8")
    bad_record = checker.verify_repository(tmp_path)
    assert any("redis-8-feature-adoption.en.md" in e for e in bad_record.errors)
    assert any("docs/decisions/README.tr.md" in e for e in bad_record.errors)
    assert checker.main(["--repo-root", str(tmp_path)]) == 1


def test_edge_cases_missing_files_and_invalid_compose_yaml(tmp_path: pathlib.Path) -> None:
    checker = _import_redis8_checker()

    # Empty directory fails closed reporting missing files without crashing
    empty_report = checker.verify_repository(tmp_path)
    assert len(empty_report.errors) >= 6
    assert checker.main(["--repo-root", str(tmp_path)]) == 1

    # Malformed YAML in deploy/docker-compose.yml fails closed cleanly
    _write_valid_fixture_repo(tmp_path)
    (tmp_path / "deploy" / "docker-compose.yml").write_text("services: [unclosed\n", encoding="utf-8")
    yaml_report = checker.verify_repository(tmp_path)
    assert any("invalid YAML" in e for e in yaml_report.errors)

    # Missing redis service in compose fails closed
    (tmp_path / "deploy" / "docker-compose.yml").write_text(
        "services:\n  postgres:\n    image: postgres:18-alpine\n",
        encoding="utf-8",
    )
    no_redis_report = checker.verify_repository(tmp_path)
    assert any("redis" in e for e in no_redis_report.errors)


def test_ci_gate_wires_redis8_feature_adoption_verifier(tmp_path: pathlib.Path) -> None:
    ci_gate = _import_ci_gate()
    ci_src = (REPO_ROOT / "scripts" / "ci_gate.py").read_text(encoding="utf-8")
    assert "check_redis8_adoption.py" in ci_src

    gate_repo = tmp_path / "gate_repo"
    (gate_repo / "scripts").mkdir(parents=True)
    (gate_repo / "scripts" / "check_redis8_adoption.py").write_text("print('OK')\n", encoding="utf-8")

    with mock.patch.object(
        ci_gate,
        "_run_cmd",
        return_value=subprocess.CompletedProcess(["python3"], 0, stdout="OK\n", stderr=""),
    ):
        ok_stage = ci_gate.run_verify_stage(gate_repo, changed_files=["deploy/docker-compose.yml"])
    assert ok_stage.passed is True
    assert "redis8-adoption" in ok_stage.detail

    with mock.patch.object(
        ci_gate,
        "_run_cmd",
        return_value=subprocess.CompletedProcess(["python3"], 1, stdout="", stderr="missing record"),
    ):
        fail_stage = ci_gate.run_verify_stage(gate_repo, changed_files=["deploy/docker-compose.yml"])
    assert fail_stage.passed is False
    assert "redis8 adoption check failed" in fail_stage.detail
