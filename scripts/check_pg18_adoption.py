#!/usr/bin/env python3
"""PostgreSQL 17 -> 18 upgrade & feature-adoption CI verifier (SMD-38 / UC-SMD-07 / SMD-F21).

Enforces:
1. Tri-lingual PostgreSQL 18 feature-adoption records under docs/decisions/ covering
   the PostgreSQL 17 -> 18 release-notes diff (uuidv7(), io_method async I/O, B-tree skip scan,
   RETURNING OLD/NEW aliases, /var/lib/postgresql major-version PGDATA layout, and migration runbook),
   plus links from docs/decisions/README.{md,en.md,tr.md}.
2. Immutable SHA-256-pinned postgres:18-alpine image and /var/lib/postgresql volume mount
   (rejecting the deprecated /var/lib/postgresql/data mount) in deploy/docker-compose.yml.
3. Immutable SHA-256-pinned postgres:18-alpine image in deploy/scripts/export-remote-db.sh
   and updated PostgreSQL 18 references across docs/deploy.*, deploy/README.*, and AGENTS.*.
"""

from __future__ import annotations

import argparse
from dataclasses import dataclass
import pathlib
import re
from typing import Any

import yaml

PINNED_PG18_IMAGE = (
    "postgres:18-alpine@sha256:8b91ad9fee480dd9c050dd82285299bd6922db2a7cf19afb00fdb936ec561ce5"
)
PG18_DIGEST_RE = re.compile(r"^postgres:18-alpine@sha256:[0-9a-f]{64}$")
UNPINNED_PG18_TOKEN_RE = re.compile(r"postgres:18-alpine(?!@sha256:[0-9a-f]{64})")

ADOPTION_RECORD_FILES: tuple[tuple[str, str], ...] = (
    ("docs/decisions/postgresql-18-feature-adoption.md", "docs/decisions/README.md"),
    ("docs/decisions/postgresql-18-feature-adoption.en.md", "docs/decisions/README.en.md"),
    ("docs/decisions/postgresql-18-feature-adoption.tr.md", "docs/decisions/README.tr.md"),
)

REQUIRED_RECORD_PATTERNS: tuple[tuple[str, re.Pattern[str]], ...] = (
    ("17 -> 18 version diff", re.compile(r"17\s*->\s*18")),
    ("pinned postgres:18-alpine digest", re.compile(r"postgres:18-alpine@sha256:[0-9a-f]{64}")),
    ("uuidv7() evaluation", re.compile(r"uuidv7\(\)", re.IGNORECASE)),
    ("Snowflake ASSIGN_ID primary-key rationale", re.compile(r"ASSIGN_ID")),
    ("io_method async I/O evaluation", re.compile(r"io_method")),
    ("B-tree skip scan evaluation", re.compile(r"B-tree", re.IGNORECASE)),
    ("RETURNING OLD/NEW evaluation", re.compile(r"RETURNING")),
    ("/var/lib/postgresql PGDATA layout", re.compile(r"/var/lib/postgresql")),
    ("pg_dump / pg_restore migration runbook", re.compile(r"pg_restore")),
)

DEPLOY_DOC_FILES: tuple[str, ...] = (
    "docs/deploy.md",
    "docs/deploy.en.md",
    "docs/deploy.tr.md",
)

DEPLOY_README_FILES: tuple[str, ...] = (
    "deploy/README.md",
    "deploy/README.en.md",
    "deploy/README.tr.md",
)

AGENTS_FILES: tuple[str, ...] = (
    "AGENTS.md",
    "AGENTS.en.md",
    "AGENTS.tr.md",
)


@dataclass(frozen=True)
class Pg18AdoptionReport:
    pinned_image: str
    records_checked: list[str]
    errors: list[str]


def _check_compose(repo_root: pathlib.Path) -> tuple[str, list[str]]:
    compose_path = repo_root / "deploy" / "docker-compose.yml"
    if not compose_path.is_file():
        return "", ["deploy/docker-compose.yml: file not found"]

    raw = compose_path.read_text(encoding="utf-8")
    try:
        doc = yaml.safe_load(raw)
    except yaml.YAMLError as exc:
        return "", [f"deploy/docker-compose.yml: invalid YAML ({exc})"]

    if not isinstance(doc, dict) or not isinstance(doc.get("services"), dict):
        return "", ["deploy/docker-compose.yml: missing top-level services mapping"]

    pg_svc: Any = doc["services"].get("postgres")
    if not isinstance(pg_svc, dict):
        return "", ["deploy/docker-compose.yml: missing 'postgres' service definition"]

    errors: list[str] = []
    image = str(pg_svc.get("image") or "").strip()
    if not PG18_DIGEST_RE.match(image):
        errors.append(
            f"deploy/docker-compose.yml: expected postgres image pinned to postgres:18-alpine@sha256:<64-hex>, got '{image}'"
        )

    volumes = [str(v).strip() for v in (pg_svc.get("volumes") or [])]
    has_pg18_mount = False
    for vol in volumes:
        parts = vol.split(":")
        target = parts[1].rstrip("/") if len(parts) >= 2 else ""
        if target == "/var/lib/postgresql/data":
            errors.append(
                f"deploy/docker-compose.yml: deprecated PostgreSQL <18 volume target '/var/lib/postgresql/data' in '{vol}'"
            )
        elif target == "/var/lib/postgresql":
            has_pg18_mount = True

    if not has_pg18_mount:
        errors.append(
            "deploy/docker-compose.yml: postgres service must mount data directory at '/var/lib/postgresql' for PostgreSQL 18+"
        )

    return image, errors


def _check_export_script(repo_root: pathlib.Path, expected_image: str) -> list[str]:
    script_path = repo_root / "deploy" / "scripts" / "export-remote-db.sh"
    if not script_path.is_file():
        return ["deploy/scripts/export-remote-db.sh: file not found"]

    text = script_path.read_text(encoding="utf-8")
    errors: list[str] = []
    if "postgres:17" in text:
        errors.append("deploy/scripts/export-remote-db.sh: stale 'postgres:17' reference remains")
    target_img = expected_image if PG18_DIGEST_RE.match(expected_image) else PINNED_PG18_IMAGE
    if target_img not in text:
        errors.append(
            f"deploy/scripts/export-remote-db.sh: must reference pinned PostgreSQL 18 image '{target_img}'"
        )
    non_comment_lines = "\n".join(
        ln for ln in text.splitlines() if not ln.lstrip().startswith("#")
    )
    if UNPINNED_PG18_TOKEN_RE.search(non_comment_lines):
        errors.append(
            "deploy/scripts/export-remote-db.sh: contains unpinned 'postgres:18-alpine' reference without @sha256 digest"
        )
    return errors


def _check_adoption_records(repo_root: pathlib.Path) -> tuple[list[str], list[str]]:
    checked: list[str] = []
    errors: list[str] = []
    for record_rel, index_rel in ADOPTION_RECORD_FILES:
        rec_path = repo_root / record_rel
        if not rec_path.is_file():
            errors.append(f"{record_rel}: missing PostgreSQL 18 feature-adoption record")
        else:
            checked.append(record_rel)
            body = rec_path.read_text(encoding="utf-8")
            for label, pattern in REQUIRED_RECORD_PATTERNS:
                if not pattern.search(body):
                    errors.append(f"{record_rel}: missing required topic '{label}'")

        idx_path = repo_root / index_rel
        rec_filename = pathlib.PurePosixPath(record_rel).name
        if not idx_path.is_file():
            errors.append(f"{index_rel}: missing decision record index")
        elif rec_filename not in idx_path.read_text(encoding="utf-8"):
            errors.append(f"{index_rel}: missing index link to '{rec_filename}'")
    return checked, errors


def _check_docs_and_agents(repo_root: pathlib.Path) -> list[str]:
    errors: list[str] = []
    for rel in DEPLOY_DOC_FILES:
        path = repo_root / rel
        if not path.is_file():
            errors.append(f"{rel}: file not found")
            continue
        text = path.read_text(encoding="utf-8")
        if "postgres:17-alpine" in text:
            errors.append(f"{rel}: stale 'postgres:17-alpine' reference remains")
        if "postgres:18-alpine" not in text:
            errors.append(f"{rel}: missing 'postgres:18-alpine' service documentation")
        if "/var/lib/postgresql" not in text or "pg_restore" not in text:
            errors.append(f"{rel}: missing PostgreSQL 18 '/var/lib/postgresql' or 'pg_restore' upgrade guidance")

    for rel in (*DEPLOY_README_FILES, *AGENTS_FILES):
        path = repo_root / rel
        if not path.is_file():
            errors.append(f"{rel}: file not found")
            continue
        text = path.read_text(encoding="utf-8")
        if "PostgreSQL 17" in text:
            errors.append(f"{rel}: stale 'PostgreSQL 17' reference remains")
        if "PostgreSQL 18" not in text:
            errors.append(f"{rel}: missing 'PostgreSQL 18' stack reference")
    return errors


def verify_repository(repo_root: pathlib.Path) -> Pg18AdoptionReport:
    root = repo_root.resolve()
    pinned_image, compose_errors = _check_compose(root)
    export_errors = _check_export_script(root, pinned_image)
    records_checked, record_errors = _check_adoption_records(root)
    doc_errors = _check_docs_and_agents(root)
    return Pg18AdoptionReport(
        pinned_image=pinned_image,
        records_checked=records_checked,
        errors=[*compose_errors, *export_errors, *record_errors, *doc_errors],
    )


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(
        description="Verify PostgreSQL 17 -> 18 feature-adoption records, pinned digest, and volume layout"
    )
    parser.add_argument("--repo-root", default=str(pathlib.Path(__file__).resolve().parents[1]))
    args = parser.parse_args(argv)

    report = verify_repository(pathlib.Path(args.repo_root).resolve())
    if report.errors:
        print(f"PG18_ADOPTION_FAIL ({len(report.errors)} violation(s)):")
        for err in report.errors:
            print(f" - {err}")
        return 1

    print(
        f"PG18_ADOPTION_OK: verified {len(report.records_checked)} feature-adoption record(s) "
        f"and pinned image {report.pinned_image}."
    )
    return 0


if __name__ == "__main__":  # pragma: no cover
    raise SystemExit(main())
