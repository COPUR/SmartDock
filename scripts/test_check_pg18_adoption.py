"""Red-first TDD tests for SMD-38: PostgreSQL 17 -> 18 upgrade & feature-adoption CI gate.

Trace: SMD-38 / UC-SMD-07 / SMD-FS-07 / SMD-F21 / UC-SMD-BACKLOG / SMD-F-38.
"""

from __future__ import annotations

import pathlib
import subprocess
import sys
from unittest import mock

REPO_ROOT = pathlib.Path(__file__).resolve().parents[1]
BACKLOG_FEATURE = REPO_ROOT / "features" / "backlog" / "smd_38.feature"
SPEC_FEATURE = REPO_ROOT / "specs" / "features" / "upgrades" / "datastore-and-vite-upgrades.feature"
EXPECTED_PG18_IMAGE = (
    "postgres:18-alpine@sha256:8b91ad9fee480dd9c050dd82285299bd6922db2a7cf19afb00fdb936ec561ce5"
)

sys.path.insert(0, str(REPO_ROOT / "scripts"))


def _import_pg18_checker():
    import check_pg18_adoption  # type: ignore[import-not-found]

    return check_pg18_adoption


def _import_ci_gate():
    import ci_gate  # type: ignore[import-not-found]

    return ci_gate


def _write_valid_fixture_repo(root: pathlib.Path) -> None:
    """Populate a minimal valid repository tree satisfying all PG18 adoption checks."""
    (root / "deploy" / "scripts").mkdir(parents=True, exist_ok=True)
    (root / "docs" / "decisions").mkdir(parents=True, exist_ok=True)

    (root / "deploy" / "docker-compose.yml").write_text(
        f"""
name: smartdock
services:
  postgres:
    image: {EXPECTED_PG18_IMAGE}
    volumes:
      - ./data/postgres:/var/lib/postgresql
      - ./sql/initdb/00_extensions.sql:/docker-entrypoint-initdb.d/00_extensions.sql:ro
""".strip()
        + "\n",
        encoding="utf-8",
    )

    (root / "deploy" / "scripts" / "export-remote-db.sh").write_text(
        f"""#!/usr/bin/env bash
set -euo pipefail
PG_DUMP_IMAGE="{EXPECTED_PG18_IMAGE}"
docker run --rm -i "$PG_DUMP_IMAGE" pg_dump --version
""".strip()
        + "\n",
        encoding="utf-8",
    )

    record_body = """
# PostgreSQL 17 -> 18 Feature-Adoption Record (SMD-38)

- Upgrade: PostgreSQL 17 -> PostgreSQL 18 (`postgres:18-alpine@sha256:8b91ad9fee480dd9c050dd82285299bd6922db2a7cf19afb00fdb936ec561ce5`)
- `uuidv7()`: Justified no-adoption for primary keys because SmartDock enforces Snowflake `ASSIGN_ID` (`bigint`); available for external correlation tokens only.
- `io_method` (Asynchronous I/O): Adopted default `io_method=worker` read path in PostgreSQL 18 without `io_uring` privileged container syscalls.
- B-tree skip scan & virtual generated columns: Adopted transparently by query planner for multi-tenant `(tenant_id, ...)` composite indexes.
- `RETURNING` `OLD` / `NEW` aliases: Deferred in application SQL until `pgjdbc` and MyBatis mappers require delta audit projections.
- `/var/lib/postgresql` major-version `PGDATA` layout & `pg_upgrade` / `pg_dump` + `pg_restore` migration runbook: Adopted `./data/postgres:/var/lib/postgresql`.
""".strip() + "\n"

    for name in (
        "postgresql-18-feature-adoption.md",
        "postgresql-18-feature-adoption.en.md",
        "postgresql-18-feature-adoption.tr.md",
    ):
        (root / "docs" / "decisions" / name).write_text(record_body, encoding="utf-8")

    (root / "docs" / "decisions" / "README.md").write_text(
        "| 2026-12-31 | [PG18](postgresql-18-feature-adoption.md) | PostgreSQL 18 |\n",
        encoding="utf-8",
    )
    (root / "docs" / "decisions" / "README.en.md").write_text(
        "| 2026-12-31 | [PG18](postgresql-18-feature-adoption.en.md) | PostgreSQL 18 |\n",
        encoding="utf-8",
    )
    (root / "docs" / "decisions" / "README.tr.md").write_text(
        "| 2026-12-31 | [PG18](postgresql-18-feature-adoption.tr.md) | PostgreSQL 18 |\n",
        encoding="utf-8",
    )

    for rel in ("docs/deploy.md", "docs/deploy.en.md", "docs/deploy.tr.md"):
        (root / rel).write_text(
            "| postgres | postgres:18-alpine | PostgreSQL 18 (`/var/lib/postgresql`, `pg_dump` / `pg_restore`) |\n",
            encoding="utf-8",
        )

    for rel in ("deploy/README.md", "deploy/README.en.md", "deploy/README.tr.md"):
        (root / rel).write_text("SmartDock runs on PostgreSQL 18.\n", encoding="utf-8")

    for rel in ("AGENTS.md", "AGENTS.en.md", "AGENTS.tr.md"):
        (root / rel).write_text("Backend: Spring Boot 3.5 + Java 21 + PostgreSQL 18\n", encoding="utf-8")


def test_smd_38_gherkin_features_exist_and_carry_trace_tags() -> None:
    assert BACKLOG_FEATURE.is_file(), "Missing features/backlog/smd_38.feature"
    assert SPEC_FEATURE.is_file(), "Missing specs/features/upgrades/datastore-and-vite-upgrades.feature"

    backlog_txt = BACKLOG_FEATURE.read_text(encoding="utf-8")
    spec_txt = SPEC_FEATURE.read_text(encoding="utf-8")
    for token in (
        "@SMD-38",
        "@UC-SMD-07",
        "@SMD-FS-07",
        "@SMD-F21",
        "uuidv7()",
        "io_method",
        "/var/lib/postgresql",
    ):
        assert token in backlog_txt, f"Missing {token} in {BACKLOG_FEATURE}"
        assert token in spec_txt, f"Missing {token} in {SPEC_FEATURE}"


def test_repository_passes_pg18_feature_adoption_and_manifest_gate() -> None:
    checker = _import_pg18_checker()
    report = checker.verify_repository(REPO_ROOT)
    assert report.errors == [], f"Repository failed PG18 adoption gate: {report.errors}"
    assert report.pinned_image == EXPECTED_PG18_IMAGE
    assert checker.main(["--repo-root", str(REPO_ROOT)]) == 0


def test_valid_fixture_passes_and_mutations_fail_closed(tmp_path: pathlib.Path) -> None:
    checker = _import_pg18_checker()
    _write_valid_fixture_repo(tmp_path)
    ok_report = checker.verify_repository(tmp_path)
    assert ok_report.errors == []
    assert checker.main(["--repo-root", str(tmp_path)]) == 0

    # 1) Legacy /var/lib/postgresql/data mount + postgres:17 image must fail closed
    (tmp_path / "deploy" / "docker-compose.yml").write_text(
        """
services:
  postgres:
    image: postgres:17-alpine@sha256:84962f84a57fd2e6333de040999ad81cb6497e10bbf428579955fec06c5db325
    volumes:
      - ./data/postgres:/var/lib/postgresql/data
""".strip()
        + "\n",
        encoding="utf-8",
    )
    bad_compose = checker.verify_repository(tmp_path)
    assert any("postgres:18-alpine@sha256:" in e for e in bad_compose.errors)
    assert any("/var/lib/postgresql/data" in e for e in bad_compose.errors)

    # 2) Unpinned tag in export-remote-db.sh or leftover postgres:17 in docs/AGENTS must fail closed
    _write_valid_fixture_repo(tmp_path)
    (tmp_path / "deploy" / "scripts" / "export-remote-db.sh").write_text(
        "#!/usr/bin/env bash\ndocker run --rm postgres:18-alpine pg_dump\n",
        encoding="utf-8",
    )
    (tmp_path / "docs" / "deploy.en.md").write_text("| postgres | postgres:17-alpine | stale |\n", encoding="utf-8")
    (tmp_path / "AGENTS.en.md").write_text("Tech stack: PostgreSQL 17\n", encoding="utf-8")
    bad_refs = checker.verify_repository(tmp_path)
    assert any("export-remote-db.sh" in e for e in bad_refs.errors)
    assert any("docs/deploy.en.md" in e for e in bad_refs.errors)
    assert any("AGENTS.en.md" in e for e in bad_refs.errors)

    # 3) Incomplete feature-adoption record or missing decision index link must fail closed
    _write_valid_fixture_repo(tmp_path)
    (tmp_path / "docs" / "decisions" / "postgresql-18-feature-adoption.en.md").write_text(
        "# Incomplete record without evaluated PG18 topics\n",
        encoding="utf-8",
    )
    (tmp_path / "docs" / "decisions" / "README.tr.md").write_text("# Empty index\n", encoding="utf-8")
    bad_record = checker.verify_repository(tmp_path)
    assert any("postgresql-18-feature-adoption.en.md" in e for e in bad_record.errors)
    assert any("docs/decisions/README.tr.md" in e for e in bad_record.errors)
    assert checker.main(["--repo-root", str(tmp_path)]) == 1


def test_edge_cases_missing_files_and_invalid_compose_yaml(tmp_path: pathlib.Path) -> None:
    checker = _import_pg18_checker()

    # Empty directory fails closed reporting missing files without crashing
    empty_report = checker.verify_repository(tmp_path)
    assert len(empty_report.errors) >= 6
    assert checker.main(["--repo-root", str(tmp_path)]) == 1

    # Malformed YAML in deploy/docker-compose.yml fails closed cleanly
    _write_valid_fixture_repo(tmp_path)
    (tmp_path / "deploy" / "docker-compose.yml").write_text("services: [unclosed\n", encoding="utf-8")
    yaml_report = checker.verify_repository(tmp_path)
    assert any("invalid YAML" in e for e in yaml_report.errors)

    # Non-mapping compose or missing postgres service fails closed
    (tmp_path / "deploy" / "docker-compose.yml").write_text("services:\n  redis:\n    image: x\n", encoding="utf-8")
    no_pg_report = checker.verify_repository(tmp_path)
    assert any("postgres" in e for e in no_pg_report.errors)


def test_ci_gate_wires_pg18_feature_adoption_verifier(tmp_path: pathlib.Path) -> None:
    ci_gate = _import_ci_gate()
    ci_src = (REPO_ROOT / "scripts" / "ci_gate.py").read_text(encoding="utf-8")
    assert "check_pg18_adoption.py" in ci_src

    gate_repo = tmp_path / "gate_repo"
    (gate_repo / "scripts").mkdir(parents=True)
    (gate_repo / "scripts" / "check_pg18_adoption.py").write_text("print('OK')\n", encoding="utf-8")

    with mock.patch.object(
        ci_gate,
        "_run_cmd",
        return_value=subprocess.CompletedProcess(["python3"], 0, stdout="OK\n", stderr=""),
    ):
        ok_stage = ci_gate.run_verify_stage(gate_repo, changed_files=["deploy/docker-compose.yml"])
    assert ok_stage.passed is True
    assert "pg18-adoption" in ok_stage.detail

    with mock.patch.object(
        ci_gate,
        "_run_cmd",
        return_value=subprocess.CompletedProcess(["python3"], 1, stdout="", stderr="missing record"),
    ):
        fail_stage = ci_gate.run_verify_stage(gate_repo, changed_files=["deploy/docker-compose.yml"])
    assert fail_stage.passed is False
    assert "pg18 adoption check failed" in fail_stage.detail
