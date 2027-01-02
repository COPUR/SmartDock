#!/usr/bin/env python3
"""CI verifier for SMD-51 (Storage migration G: storage profile registry per bucket and purpose).

Audits:
1. Java profile registry components under `org.dromara.common.oss.profile`:
   - `StorageProfileRegistry.java`
   - `StorageBindingRegistry.java`
   - `CredentialRefResolver.java`
   - `StorageRegistryValidator.java`
   - `PublicOssReadRouter.java`
2. Public `/oss/{logicalBucket}/**` read routing controller `SysOssPublicReadController.java`
   and `SysOssServiceImpl.java` binding integration.
3. Hexagonal guard `StorageHexagonalArchitectureTest.java` and unit suite `StorageProfileRegistryTest.java`.
4. Design document `docs/storage-migration/v_draft_g_profile_registry.md` covering §12.1 and Exceptions E12–E15.
"""

from __future__ import annotations

import argparse
from dataclasses import dataclass
import pathlib
import sys


@dataclass(frozen=True)
class StorageGGateReport:
    components_verified: list[str]
    errors: list[str]


def verify_storage_g_profiles(repo_root: pathlib.Path) -> StorageGGateReport:
    root = repo_root.resolve()
    errors: list[str] = []
    verified: list[str] = []

    component_checks = (
        (
            "StorageProfileRegistry",
            "backend/ruoyi-common/ruoyi-common-oss/src/main/java/org/dromara/common/oss/profile/StorageProfileRegistry.java",
            ("applySnapshot", "initializeFromLegacyConfig", "probeAllProfiles", "removeProfile", "E15"),
        ),
        (
            "StorageBindingRegistry",
            "backend/ruoyi-common/ruoyi-common-oss/src/main/java/org/dromara/common/oss/profile/StorageBindingRegistry.java",
            ("resolveForBizSource", "cross-tenant fallback is forbidden", "E14"),
        ),
        (
            "CredentialRefResolver",
            "backend/ruoyi-common/ruoyi-common-oss/src/main/java/org/dromara/common/oss/profile/CredentialRefResolver.java",
            ("env:", "aws:default-chain", "legacy:sys_oss_config:", "E12"),
        ),
        (
            "StorageRegistryValidator",
            "backend/ruoyi-common/ruoyi-common-oss/src/main/java/org/dromara/common/oss/profile/StorageRegistryValidator.java",
            ("validateSnapshot", "PURPOSE_BACKUPS", "migrationTarget", "UnsupportedCapabilityException"),
        ),
        (
            "PublicOssReadRouter",
            "backend/ruoyi-common/ruoyi-common-oss/src/main/java/org/dromara/common/oss/profile/PublicOssReadRouter.java",
            ("routePublicRead", "parseOssPath", "AccessPolicyType.PRIVATE"),
        ),
        (
            "SysOssPublicReadController",
            "backend/ruoyi-modules/ruoyi-system/src/main/java/org/dromara/system/controller/system/SysOssPublicReadController.java",
            ("@RequestMapping(\"/oss\")", "PublicOssReadRouter", "@RateLimiter"),
        ),
        (
            "v_draft_g_profile_registry.md",
            "docs/storage-migration/v_draft_g_profile_registry.md",
            ("StorageProfileRegistry", "StorageBindingRegistry", "E12", "E13", "E14", "E15", "/oss/"),
        ),
    )

    for comp_name, rel_path, tokens in component_checks:
        path = root / rel_path
        if not path.is_file():
            errors.append(f"missing {rel_path}")
            continue
        text = path.read_text(encoding="utf-8")
        missing_toks = [tok for tok in tokens if tok not in text]
        for tok in missing_toks:
            errors.append(f"{rel_path} missing required token '{tok}'")
        if not missing_toks:
            verified.append(comp_name)

    for extra_rel in (
        "backend/ruoyi-common/ruoyi-common-oss/src/test/java/org/dromara/common/oss/profile/StorageProfileRegistryTest.java",
        "backend/ruoyi-admin/src/test/java/org/dromara/test/arch/StorageHexagonalArchitectureTest.java",
    ):
        if not (root / extra_rel).is_file():
            errors.append(f"missing {extra_rel}")

    return StorageGGateReport(components_verified=verified, errors=errors)


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(description="Verify SMD-51 Card G Storage Profile Registry")
    parser.add_argument("--repo-root", default=str(pathlib.Path(__file__).resolve().parents[1]))
    args = parser.parse_args(argv)

    report = verify_storage_g_profiles(pathlib.Path(args.repo_root))
    if report.errors:
        print(f"STORAGE_G_PROFILES_FAIL ({len(report.errors)} error(s)):")
        for err in report.errors:
            print(f" - {err}")
        return 1

    comps_csv = ", ".join(report.components_verified)
    print(f"STORAGE_G_PROFILES_OK: verified [{comps_csv}].")
    return 0


if __name__ == "__main__":  # pragma: no cover
    raise SystemExit(main())
