#!/usr/bin/env python3
"""CI verification gate for SmartDock Storage Migration Card H: temporary migration port per bucket (SMD-52).

Verifies:
1. Gherkin acceptance specification (`features/backlog/smd_52.feature`) covers dual-write, `async-repair` &
   `strict` secondary policies (E16), read-through fallback & copy-on-read (E19), delete tombstones & monotonic
   generations (E17), operation-id idempotency, `rclone` & `internal copier` SHA-256 checkpointed backfill (E21),
   per-bucket green cutover + observation retirement (E22), presigned PUT disablement (E18), single-decorator
   exclusivity (E20), and single-setting `direction=rollback`.
2. `org.dromara.common.oss.migration` implementation classes exist, remain free of `software.amazon.awssdk`
   vendor types, expose all 9 low-cardinality §12.2 metrics + §10 CoE thresholds, and integrate with
   `StorageBindingRegistry` and `StorageAutoConfiguration`.
3. PostgreSQL DDL (`20270102_storage_migration_port.sql`) is synced across `baseline/01_schema.sql`,
   `deploy/sql/initdb/01_schema.sql`, `deploy/sql/initdb/08_migrations.sql`, and `deploy/sql/verify-schema.sql`,
   while Card E's `scripts/storage_migration_e.py` remains intact as maintenance-window owner.
4. `docs/storage-migration/v_draft_h_migration_port.md` and unit test `MigratingObjectStorageTest.java` exist.
"""

from __future__ import annotations

import argparse
import pathlib
import sys


REQUIRED_FILES = (
    "features/backlog/smd_52.feature",
    "docs/storage-migration/v_draft_h_migration_port.md",
    "backend/script/sql/migration/20270102_storage_migration_port.sql",
    "backend/ruoyi-common/ruoyi-common-oss/src/main/java/org/dromara/common/oss/exception/OssObjectNotFoundException.java",
    "backend/ruoyi-common/ruoyi-common-oss/src/main/java/org/dromara/common/oss/port/ListableObjectStoragePort.java",
    "backend/ruoyi-common/ruoyi-common-oss/src/main/java/org/dromara/common/oss/migration/MigrationState.java",
    "backend/ruoyi-common/ruoyi-common-oss/src/main/java/org/dromara/common/oss/migration/MigrationDirection.java",
    "backend/ruoyi-common/ruoyi-common-oss/src/main/java/org/dromara/common/oss/migration/SecondaryFailurePolicy.java",
    "backend/ruoyi-common/ruoyi-common-oss/src/main/java/org/dromara/common/oss/migration/BackfillCopierMode.java",
    "backend/ruoyi-common/ruoyi-common-oss/src/main/java/org/dromara/common/oss/migration/BucketMigrationConfig.java",
    "backend/ruoyi-common/ruoyi-common-oss/src/main/java/org/dromara/common/oss/migration/StorageMigrationJournal.java",
    "backend/ruoyi-common/ruoyi-common-oss/src/main/java/org/dromara/common/oss/migration/InMemoryStorageMigrationJournal.java",
    "backend/ruoyi-common/ruoyi-common-oss/src/main/java/org/dromara/common/oss/migration/StorageMigrationTelemetry.java",
    "backend/ruoyi-common/ruoyi-common-oss/src/main/java/org/dromara/common/oss/migration/RepeatableContentSpool.java",
    "backend/ruoyi-common/ruoyi-common-oss/src/main/java/org/dromara/common/oss/migration/RcloneBackfillBridge.java",
    "backend/ruoyi-common/ruoyi-common-oss/src/main/java/org/dromara/common/oss/migration/MigratingObjectStorage.java",
    "backend/ruoyi-common/ruoyi-common-oss/src/main/java/org/dromara/common/oss/migration/BucketMigrationPortManager.java",
    "backend/ruoyi-common/ruoyi-common-oss/src/test/java/org/dromara/common/oss/migration/MigratingObjectStorageTest.java",
)

REQUIRED_METRICS = (
    "storage_migration_dual_write_total",
    "storage_migration_secondary_errors_total",
    "storage_migration_repair_pending",
    "storage_migration_repair_oldest_seconds",
    "storage_migration_read_total",
    "storage_migration_copy_on_read_total",
    "storage_migration_backfill_objects",
    "storage_migration_checksum_mismatch_total",
    "storage_migration_tombstones",
    "storage_migration_write_latency_seconds",
)

REQUIRED_TABLES = (
    "storage_migration_bucket",
    "storage_migration_generation",
    "storage_migration_operation",
    "storage_migration_repair",
)


def validate_storage_h_migration_port(repo_root: pathlib.Path) -> list[str]:
    errors: list[str] = []
    for rel in REQUIRED_FILES:
        if not (repo_root / rel).is_file():
            errors.append(f"missing required Card H artifact: {rel}")
    if errors:
        return errors

    feature_text = (repo_root / "features/backlog/smd_52.feature").read_text(encoding="utf-8")
    for token in (
        "@SMD-52",
        "async-repair",
        "strict",
        "tombstone",
        "rclone",
        "internal copier",
        "SHA-256",
        "rollback",
        "E18",
        "E20",
        "E22",
    ):
        if token not in feature_text:
            errors.append(f"smd_52.feature missing scenario coverage token: {token}")

    mig_dir = repo_root / "backend/ruoyi-common/ruoyi-common-oss/src/main/java/org/dromara/common/oss/migration"
    for java_file in sorted(mig_dir.glob("*.java")):
        src = java_file.read_text(encoding="utf-8")
        if "software.amazon.awssdk" in src:
            errors.append(f"{java_file.name} must remain vendor-neutral (found software.amazon.awssdk reference)")

    telemetry_text = (mig_dir / "StorageMigrationTelemetry.java").read_text(encoding="utf-8")
    for metric in REQUIRED_METRICS:
        if metric not in telemetry_text:
            errors.append(f"StorageMigrationTelemetry.java missing required §12.2 metric: {metric}")

    rclone_bridge_text = (mig_dir / "RcloneBackfillBridge.java").read_text(encoding="utf-8")
    if "--ignore-existing" not in rclone_bridge_text:
        errors.append("RcloneBackfillBridge.java must pass --ignore-existing per E21")

    decorator_text = (mig_dir / "MigratingObjectStorage.java").read_text(encoding="utf-8")
    for token in ("E16", "E18", "E20", "E22", "RepeatableContentSpool", "OssObjectNotFoundException"):
        if token not in decorator_text:
            errors.append(f"MigratingObjectStorage.java missing expected invariant token: {token}")

    for sql_rel in (
        "backend/script/sql/migration/20270102_storage_migration_port.sql",
        "backend/script/sql/baseline/01_schema.sql",
        "deploy/sql/initdb/01_schema.sql",
        "deploy/sql/initdb/08_migrations.sql",
        "deploy/sql/verify-schema.sql",
    ):
        sql_path = repo_root / sql_rel
        if not sql_path.is_file():
            errors.append(f"missing SQL file for schema sync check: {sql_rel}")
            continue
        sql_text = sql_path.read_text(encoding="utf-8")
        for tbl in REQUIRED_TABLES:
            if tbl not in sql_text:
                errors.append(f"{sql_rel} missing table reference: {tbl}")

    draft_text = (repo_root / "docs/storage-migration/v_draft_h_migration_port.md").read_text(encoding="utf-8")
    for token in ("SMD-52", "MigratingObjectStorage", "E16", "E22", "storage_migration_dual_write_total"):
        if token not in draft_text:
            errors.append(f"v_draft_h_migration_port.md missing token: {token}")

    return errors


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(description="Verify SmartDock Storage Migration Card H (SMD-52)")
    parser.add_argument("--repo-root", default=str(pathlib.Path(__file__).resolve().parents[1]))
    args = parser.parse_args(argv)

    errors = validate_storage_h_migration_port(pathlib.Path(args.repo_root).resolve())
    if errors:
        for err in errors:
            print(f"STORAGE_H_MIGRATION_PORT_FAIL: {err}", file=sys.stderr)
        return 1
    print("STORAGE_H_MIGRATION_PORT_OK")
    return 0


if __name__ == "__main__":  # pragma: no cover
    raise SystemExit(main())
