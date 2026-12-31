#!/usr/bin/env python3
"""Redis 7 -> 8 upgrade & feature-adoption CI verifier (SMD-39 / UC-SMD-07 / SMD-F21).

Enforces:
1. Tri-lingual Redis 8 feature-adoption records under docs/decisions/ covering
   the Redis 7 -> 8 release-notes diff (HEXPIRE/HSETEX hash field expiration, io-threads
   and I/O engine tuning, built-in JSON/Time Series/Probabilistic/Vector data structures,
   Redisson 3.52.0 compatibility across cache/RLock/RRateLimiter/refresh-token rotation,
   and appendonly/BGSAVE upgrade runbook), plus links from docs/decisions/README.{md,en.md,tr.md}.
2. Immutable SHA-256-pinned redis:8-alpine image with --requirepass and --appendonly yes
   in deploy/docker-compose.yml, and pinned redis:8-alpine image in
   backend/script/docker/docker-compose.yml (zero stale redis:7 references).
3. Updated redis:8-alpine and Redis 8 references across docs/deploy.* and root README.*.
"""

from __future__ import annotations

import argparse
from dataclasses import dataclass
import pathlib
import re
from typing import Any

import yaml

PINNED_REDIS8_IMAGE = (
    "redis:8-alpine@sha256:7c001f908c1ff6b7cb87fabf75dce17abea4de0f4a4a1e26d94a43a7c2a4ddb2"
)
REDIS8_DIGEST_RE = re.compile(r"^redis:8-alpine@sha256:[0-9a-f]{64}$")

ADOPTION_RECORD_FILES: tuple[tuple[str, str], ...] = (
    ("docs/decisions/redis-8-feature-adoption.md", "docs/decisions/README.md"),
    ("docs/decisions/redis-8-feature-adoption.en.md", "docs/decisions/README.en.md"),
    ("docs/decisions/redis-8-feature-adoption.tr.md", "docs/decisions/README.tr.md"),
)

REQUIRED_RECORD_PATTERNS: tuple[tuple[str, re.Pattern[str]], ...] = (
    ("7 -> 8 version diff", re.compile(r"7\s*->\s*8")),
    ("pinned redis:8-alpine digest", re.compile(r"redis:8-alpine@sha256:[0-9a-f]{64}")),
    ("HEXPIRE / HSETEX hash field expiration evaluation", re.compile(r"HEXPIRE|HSETEX")),
    ("io-threads evaluation", re.compile(r"io-threads")),
    ("built-in JSON / Vector / Bloom data structures evaluation", re.compile(r"Vector|JSON|Bloom", re.IGNORECASE)),
    ("Redisson compatibility evaluation", re.compile(r"Redisson")),
    ("RLock / RRateLimiter verification", re.compile(r"RLock")),
    ("RRateLimiter verification", re.compile(r"RRateLimiter")),
    ("appendonly / BGSAVE upgrade runbook", re.compile(r"BGSAVE")),
)

DEPLOY_DOC_FILES: tuple[str, ...] = (
    "docs/deploy.md",
    "docs/deploy.en.md",
    "docs/deploy.tr.md",
)

ROOT_README_FILES: tuple[str, ...] = (
    "README.md",
    "README.en.md",
    "README.zh.md",
)


@dataclass(frozen=True)
class Redis8AdoptionReport:
    pinned_image: str
    records_checked: list[str]
    errors: list[str]


def _check_deploy_compose(repo_root: pathlib.Path) -> tuple[str, list[str]]:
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

    redis_svc: Any = doc["services"].get("redis")
    if not isinstance(redis_svc, dict):
        return "", ["deploy/docker-compose.yml: missing 'redis' service definition"]

    errors: list[str] = []
    image = str(redis_svc.get("image") or "").strip()
    if not REDIS8_DIGEST_RE.match(image):
        errors.append(
            f"deploy/docker-compose.yml: expected redis image pinned to redis:8-alpine@sha256:<64-hex>, got '{image}'"
        )

    cmd_raw = redis_svc.get("command") or []
    cmd_tokens = [str(c).strip() for c in (cmd_raw if isinstance(cmd_raw, list) else str(cmd_raw).split())]
    if "--requirepass" not in cmd_tokens:
        errors.append("deploy/docker-compose.yml: redis service command must enforce '--requirepass'")
    if "--appendonly" not in cmd_tokens:
        errors.append("deploy/docker-compose.yml: redis service command must enable '--appendonly yes'")

    return image, errors


def _check_legacy_backend_compose(repo_root: pathlib.Path, expected_image: str) -> list[str]:
    compose_path = repo_root / "backend" / "script" / "docker" / "docker-compose.yml"
    if not compose_path.is_file():
        return ["backend/script/docker/docker-compose.yml: file not found"]

    raw = compose_path.read_text(encoding="utf-8")
    try:
        doc = yaml.safe_load(raw)
    except yaml.YAMLError as exc:
        return [f"backend/script/docker/docker-compose.yml: invalid YAML ({exc})"]

    if not isinstance(doc, dict) or not isinstance(doc.get("services"), dict):
        return ["backend/script/docker/docker-compose.yml: missing top-level services mapping"]

    redis_svc: Any = doc["services"].get("redis")
    if not isinstance(redis_svc, dict):
        return ["backend/script/docker/docker-compose.yml: missing 'redis' service definition"]

    errors: list[str] = []
    image = str(redis_svc.get("image") or "").strip()
    target_img = expected_image if REDIS8_DIGEST_RE.match(expected_image) else PINNED_REDIS8_IMAGE
    if image != target_img:
        errors.append(
            f"backend/script/docker/docker-compose.yml: expected pinned Redis 8 image '{target_img}', got '{image}'"
        )
    return errors


def _check_adoption_records(repo_root: pathlib.Path) -> tuple[list[str], list[str]]:
    checked: list[str] = []
    errors: list[str] = []
    for record_rel, index_rel in ADOPTION_RECORD_FILES:
        rec_path = repo_root / record_rel
        if not rec_path.is_file():
            errors.append(f"{record_rel}: missing Redis 8 feature-adoption record")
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


def _check_docs_and_readmes(repo_root: pathlib.Path) -> list[str]:
    errors: list[str] = []
    for rel in DEPLOY_DOC_FILES:
        path = repo_root / rel
        if not path.is_file():
            errors.append(f"{rel}: file not found")
            continue
        text = path.read_text(encoding="utf-8")
        if "redis:7-alpine" in text or "Redis 7" in text:
            errors.append(f"{rel}: stale 'redis:7-alpine' or 'Redis 7' reference remains")
        if "redis:8-alpine" not in text or "Redis 8" not in text:
            errors.append(f"{rel}: missing 'redis:8-alpine' or 'Redis 8' documentation")

    for rel in ROOT_README_FILES:
        path = repo_root / rel
        if not path.is_file():
            errors.append(f"{rel}: file not found")
            continue
        text = path.read_text(encoding="utf-8")
        if "Redis 7" in text:
            errors.append(f"{rel}: stale 'Redis 7' reference remains")
        if "Redis 8" not in text:
            errors.append(f"{rel}: missing 'Redis 8' stack reference")
    return errors


def verify_repository(repo_root: pathlib.Path) -> Redis8AdoptionReport:
    root = repo_root.resolve()
    pinned_image, deploy_errors = _check_deploy_compose(root)
    legacy_errors = _check_legacy_backend_compose(root, pinned_image)
    records_checked, record_errors = _check_adoption_records(root)
    doc_errors = _check_docs_and_readmes(root)
    return Redis8AdoptionReport(
        pinned_image=pinned_image,
        records_checked=records_checked,
        errors=[*deploy_errors, *legacy_errors, *record_errors, *doc_errors],
    )


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(
        description="Verify Redis 7 -> 8 feature-adoption records, pinned digest, and Compose/doc alignment"
    )
    parser.add_argument("--repo-root", default=str(pathlib.Path(__file__).resolve().parents[1]))
    args = parser.parse_args(argv)

    report = verify_repository(pathlib.Path(args.repo_root).resolve())
    if report.errors:
        print(f"REDIS8_ADOPTION_FAIL ({len(report.errors)} violation(s)):")
        for err in report.errors:
            print(f" - {err}")
        return 1

    print(
        f"REDIS8_ADOPTION_OK: verified {len(report.records_checked)} feature-adoption record(s) "
        f"and pinned image {report.pinned_image}."
    )
    return 0


if __name__ == "__main__":  # pragma: no cover
    raise SystemExit(main())
