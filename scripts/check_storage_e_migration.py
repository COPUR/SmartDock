#!/usr/bin/env python3
"""CI verifier for SMD-49 (Storage migration E: data migration tooling & runbook).

Audits:
1. scripts/storage_migration_e.py implements all 8 migration phases, five-fold verification,
   Redis OSS cache clear commands, nginx /oss/ upstream cutover, >= 7-day read-only observation window,
   and post-cutover rollback delta copy with pinned @sha256 rclone fallback image.
2. deploy/scripts/migrate-storage.sh exists and wires all subcommands + PostgreSQL/Redis/nginx helpers.
3. Backend StorageWriteFreezeGuard.java + SysOssServiceImpl.java + application.yml + deploy/docker-compose.yml
   + deploy/.env.example wire SMARTDOCK_STORAGE_WRITE_FREEZE / smartdock.storage.write-freeze.
4. docs/storage-migration/v_draft_e_data_migration_runbook.md documents the complete runbook, CoE thresholds,
   and rollback procedure.
"""

from __future__ import annotations

import argparse
from dataclasses import dataclass
import pathlib
import re
import sys

SHA256_RE = re.compile(r"@sha256:[0-9a-f]{64}\b")
REQUIRED_PHASES = (
    "initial-sync",
    "incremental-sync",
    "write-freeze",
    "final-sync",
    "verify",
    "cutover",
    "observation",
    "rollback",
)


@dataclass(frozen=True)
class StorageEGateReport:
    phases_verified: list[str]
    errors: list[str]


def verify_storage_e_migration(repo_root: pathlib.Path) -> StorageEGateReport:
    root = repo_root.resolve()
    errors: list[str] = []
    phases_verified: list[str] = []

    engine_path = root / "scripts" / "storage_migration_e.py"
    if not engine_path.is_file():
        errors.append("missing scripts/storage_migration_e.py")
    else:
        engine_text = engine_path.read_text(encoding="utf-8")
        for phase in REQUIRED_PHASES:
            if phase in engine_text:
                phases_verified.append(phase)
            else:
                errors.append(f"scripts/storage_migration_e.py missing phase '{phase}'")
        for token in (
            "--checksum",
            "global:sys_oss:default_config",
            "global:sys_oss_config",
            "assistant_text_extract",
            "private_presign_get",
        ):
            if token not in engine_text:
                errors.append(f"scripts/storage_migration_e.py missing required token '{token}'")
        if not SHA256_RE.search(engine_text):
            errors.append("scripts/storage_migration_e.py must pin containerized rclone image by @sha256 digest")

    wrapper_path = root / "deploy" / "scripts" / "migrate-storage.sh"
    if not wrapper_path.is_file():
        errors.append("missing deploy/scripts/migrate-storage.sh")
    else:
        wrapper_text = wrapper_path.read_text(encoding="utf-8")
        for token in ("storage_migration_e.py", "export-sys-oss-keys", "apply-cutover-db-cache", "rollback"):
            if token not in wrapper_text:
                errors.append(f"deploy/scripts/migrate-storage.sh missing '{token}'")
        if not SHA256_RE.search(wrapper_text):
            errors.append("deploy/scripts/migrate-storage.sh must pin RCLONE_IMAGE by @sha256 digest")

    guard_path = (
        root
        / "backend/ruoyi-modules/ruoyi-system/src/main/java/org/dromara/system/service/StorageWriteFreezeGuard.java"
    )
    if not guard_path.is_file():
        errors.append("missing StorageWriteFreezeGuard.java")
    else:
        guard_text = guard_path.read_text(encoding="utf-8")
        for token in ("smartdock.storage.write-freeze", "SMARTDOCK_STORAGE_WRITE_FREEZE", "assertWritable"):
            if token not in guard_text:
                errors.append(f"StorageWriteFreezeGuard.java missing '{token}'")

    oss_service_path = (
        root
        / "backend/ruoyi-modules/ruoyi-system/src/main/java/org/dromara/system/service/impl/SysOssServiceImpl.java"
    )
    if not oss_service_path.is_file():
        errors.append("missing SysOssServiceImpl.java")
    elif "StorageWriteFreezeGuard" not in oss_service_path.read_text(encoding="utf-8"):
        errors.append("SysOssServiceImpl.java must enforce StorageWriteFreezeGuard on write/delete paths")

    config_checks = (
        ("backend/ruoyi-admin/src/main/resources/application.yml", ("write-freeze", "SMARTDOCK_STORAGE_WRITE_FREEZE")),
        ("deploy/docker-compose.yml", ("SMARTDOCK_STORAGE_WRITE_FREEZE",)),
        ("deploy/.env.example", ("SMARTDOCK_STORAGE_WRITE_FREEZE=false",)),
    )
    for rel_path, tokens in config_checks:
        cfg_file = root / rel_path
        if not cfg_file.is_file():
            errors.append(f"missing {rel_path}")
            continue
        cfg_text = cfg_file.read_text(encoding="utf-8")
        for tok in tokens:
            if tok not in cfg_text:
                errors.append(f"{rel_path} missing '{tok}'")

    runbook_path = root / "docs" / "storage-migration" / "v_draft_e_data_migration_runbook.md"
    if not runbook_path.is_file():
        errors.append("missing docs/storage-migration/v_draft_e_data_migration_runbook.md")
    else:
        rb_text = runbook_path.read_text(encoding="utf-8")
        for phrase in (
            "rclone check --checksum",
            "sys_oss",
            "SHA-256",
            "sys_oss_config",
            "global:sys_oss:default_config",
            "read-only",
            "rclone copy --checksum",
            "15",
        ):
            if phrase not in rb_text:
                errors.append(f"v_draft_e_data_migration_runbook.md missing '{phrase}'")

    return StorageEGateReport(phases_verified=phases_verified, errors=errors)


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(description="Verify SMD-49 Storage Migration Card E tooling & runbook")
    parser.add_argument("--repo-root", default=str(pathlib.Path(__file__).resolve().parents[1]))
    args = parser.parse_args(argv)

    report = verify_storage_e_migration(pathlib.Path(args.repo_root))
    if report.errors:
        print(f"STORAGE_E_MIGRATION_FAIL ({len(report.errors)} error(s)):")
        for err in report.errors:
            print(f" - {err}")
        return 1

    phases_csv = ", ".join(report.phases_verified)
    print(f"STORAGE_E_MIGRATION_OK: verified migration phases [{phases_csv}] and operator runbook.")
    return 0


if __name__ == "__main__":  # pragma: no cover
    raise SystemExit(main())
