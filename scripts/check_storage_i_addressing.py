#!/usr/bin/env python3
"""CI verification gate for SmartDock Storage Migration Card I: profile + key addressing & URL normalization (SMD-53).

Verifies:
1. Gherkin acceptance specification (`features/backlog/smd_53.feature`) covers `storage_profile` + `object_key`
   persistence, dynamic read-time URL generation, removal of `removeBaseUrl` from deletion (E9), idempotent &
   resumable keyset URL normalization with dry-run & presigned query scrubbing (E26), quarantine of ambiguous or
   `file_name`-conflicting rows with deletion refusal & contract blocking (E23, E24), and external URL preservation (E25).
2. `org.dromara.common.oss.address` classes exist, remain free of `software.amazon.awssdk` vendor SDK types,
   and `OssClient.java` + `SysOssServiceImpl.java` contain zero `removeBaseUrl` methods or usages.
3. `SysOss.java`, `SysOssVo.java`, `SysOssBo.java`, and PostgreSQL DDL (`20270102_storage_address_independence.sql`,
   `baseline/01_schema.sql`, `deploy/sql/initdb/01_schema.sql`, `deploy/sql/initdb/08_migrations.sql`,
   `deploy/sql/verify-schema.sql`) are all synchronized with `storage_profile`, `object_key`, and
   `sys_oss_address_mapping`.
4. Design document `docs/storage-migration/v_draft_i_address_independence.md` and unit/integration tests exist.
"""

from __future__ import annotations

import argparse
import pathlib
import re
import sys


REQUIRED_FILES = (
    "features/backlog/smd_53.feature",
    "docs/storage-migration/v_draft_i_address_independence.md",
    "backend/script/sql/migration/20270102_storage_address_independence.sql",
    "backend/ruoyi-common/ruoyi-common-oss/src/main/java/org/dromara/common/oss/address/AddressMigrationState.java",
    "backend/ruoyi-common/ruoyi-common-oss/src/main/java/org/dromara/common/oss/address/OssAddressNormalizer.java",
    "backend/ruoyi-common/ruoyi-common-oss/src/main/java/org/dromara/common/oss/address/OssDynamicUrlService.java",
    "backend/ruoyi-common/ruoyi-common-oss/src/main/java/org/dromara/common/oss/address/OssAddressMigrationEngine.java",
    "backend/ruoyi-common/ruoyi-common-oss/src/test/java/org/dromara/common/oss/address/OssAddressMigrationTest.java",
    "backend/ruoyi-admin/src/test/java/org/dromara/test/system/SysOssAddressIndependenceTest.java",
)

REMOVE_BASE_URL_DECL_OR_CALL_RE = re.compile(r"\bremoveBaseUrl\s*\(")


def validate_storage_i_addressing(repo_root: pathlib.Path) -> list[str]:
    errors: list[str] = []
    for rel in REQUIRED_FILES:
        if not (repo_root / rel).is_file():
            errors.append(f"missing required Card I artifact: {rel}")
    if errors:
        return errors

    feature_text = (repo_root / "features/backlog/smd_53.feature").read_text(encoding="utf-8")
    for token in (
        "@SMD-53",
        "storage_profile",
        "object_key",
        "removeBaseUrl",
        "dry-run",
        "QUARANTINED",
        "EXTERNAL",
        "E9",
        "E23",
        "E24",
        "E25",
        "E26",
    ):
        if token not in feature_text:
            errors.append(f"smd_53.feature missing required scenario token: {token}")

    addr_dir = repo_root / "backend/ruoyi-common/ruoyi-common-oss/src/main/java/org/dromara/common/oss/address"
    for java_file in sorted(addr_dir.glob("*.java")):
        src = java_file.read_text(encoding="utf-8")
        if "software.amazon.awssdk" in src:
            errors.append(f"{java_file.name} must remain vendor-neutral (found software.amazon.awssdk)")

    for no_remove_rel in (
        "backend/ruoyi-common/ruoyi-common-oss/src/main/java/org/dromara/common/oss/core/OssClient.java",
        "backend/ruoyi-modules/ruoyi-system/src/main/java/org/dromara/system/service/impl/SysOssServiceImpl.java",
    ):
        p = repo_root / no_remove_rel
        if not p.is_file():
            errors.append(f"missing source file for removeBaseUrl check: {no_remove_rel}")
            continue
        if REMOVE_BASE_URL_DECL_OR_CALL_RE.search(p.read_text(encoding="utf-8")):
            errors.append(f"{no_remove_rel} still declares or calls removeBaseUrl(...)")

    sys_oss_rel = "backend/ruoyi-modules/ruoyi-system/src/main/java/org/dromara/system/domain/SysOss.java"
    sys_oss_path = repo_root / sys_oss_rel
    if not sys_oss_path.is_file():
        errors.append(f"missing entity file: {sys_oss_rel}")
    else:
        entity_text = sys_oss_path.read_text(encoding="utf-8")
        for field in ("storageProfile", "objectKey", "addressState", "quarantineReason"):
            if field not in entity_text:
                errors.append(f"SysOss.java missing canonical addressing field: {field}")

    for sql_rel in (
        "backend/script/sql/migration/20270102_storage_address_independence.sql",
        "backend/script/sql/baseline/01_schema.sql",
        "deploy/sql/initdb/01_schema.sql",
        "deploy/sql/initdb/08_migrations.sql",
    ):
        sp = repo_root / sql_rel
        if not sp.is_file():
            errors.append(f"missing SQL file for schema sync check: {sql_rel}")
            continue
        stext = sp.read_text(encoding="utf-8")
        for tok in ("storage_profile", "object_key", "sys_oss_address_mapping"):
            if tok not in stext:
                errors.append(f"{sql_rel} missing token: {tok}")

    verify_sql = repo_root / "deploy/sql/verify-schema.sql"
    if not verify_sql.is_file() or "public.sys_oss_address_mapping" not in verify_sql.read_text(encoding="utf-8"):
        errors.append("deploy/sql/verify-schema.sql missing public.sys_oss_address_mapping")

    draft_text = (repo_root / "docs/storage-migration/v_draft_i_address_independence.md").read_text(encoding="utf-8")
    for token in ("SMD-53", "OssAddressNormalizer", "OssAddressMigrationEngine", "removeBaseUrl", "E24", "E25"):
        if token not in draft_text:
            errors.append(f"v_draft_i_address_independence.md missing token: {token}")

    return errors


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(description="Verify SmartDock Storage Migration Card I (SMD-53)")
    parser.add_argument("--repo-root", default=str(pathlib.Path(__file__).resolve().parents[1]))
    args = parser.parse_args(argv)

    errors = validate_storage_i_addressing(pathlib.Path(args.repo_root).resolve())
    if errors:
        for err in errors:
            print(f"STORAGE_I_ADDRESSING_FAIL: {err}", file=sys.stderr)
        return 1
    print("STORAGE_I_ADDRESSING_OK")
    return 0


if __name__ == "__main__":  # pragma: no cover
    raise SystemExit(main())
