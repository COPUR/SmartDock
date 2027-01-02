#!/usr/bin/env python3
"""CI verifier for SMD-50 (Storage migration F: storage contract test matrix).

Audits:
1. Shared Java contract test suite `StorageContractSuiteTest.java` and `StorageHexagonalArchitectureTest.java`.
2. Matrix runner `scripts/storage_contract_matrix.py` supporting `--mode pr` (SeaweedFS only, <= 5 min)
   and `--mode nightly` (all 7 self-hosted Compose profiles including Ceph single-node demo container
   `quay.io/ceph/demo`, plus `aws-s3` offline/mock-only with zero paid CI traffic), capability &
   degradation checks, migration/rollback drill, and Turkish (`tr_TR`) UI journey checks.
3. `deploy/docker-compose.yml` defines @sha256-pinned, 127.0.0.1 loopback-bound profiles for
   `storage-seaweedfs`, `storage-rustfs`, `storage-garage`, `storage-ceph`, `storage-silo`,
   `storage-minio-els`, `minio` transition, and offline `storage-aws-s3`.
4. `docs/storage-migration/v_draft_f_contract_test_matrix.md` documents the `v_draft` -> MVP `v0.1`
   contract matrix architecture and CoE budgets.
"""

from __future__ import annotations

import argparse
from dataclasses import dataclass
import pathlib
import sys

import storage_contract_matrix as matrix


@dataclass(frozen=True)
class StorageFGateReport:
    profiles_verified: list[str]
    errors: list[str]


def verify_storage_f_matrix(repo_root: pathlib.Path) -> StorageFGateReport:
    root = repo_root.resolve()
    errors: list[str] = []
    profiles_verified: list[str] = []

    required_files = (
        "scripts/storage_contract_matrix.py",
        "backend/ruoyi-common/ruoyi-common-oss/src/test/java/org/dromara/common/oss/StorageContractSuiteTest.java",
        "backend/ruoyi-admin/src/test/java/org/dromara/test/arch/StorageHexagonalArchitectureTest.java",
        "docs/storage-migration/v_draft_f_contract_test_matrix.md",
        "deploy/ops/storage/garage.toml.example",
    )
    for rel in required_files:
        if not (root / rel).is_file():
            errors.append(f"missing {rel}")

    suite_java = (
        root
        / "backend/ruoyi-common/ruoyi-common-oss/src/test/java/org/dromara/common/oss/StorageContractSuiteTest.java"
    )
    if suite_java.is_file():
        java_text = suite_java.read_text(encoding="utf-8")
        for token in (
            "Content-MD5",
            "X-Amz-Signature=",
            "PER_PR_CONTRACT",
            "NIGHTLY_CONTRACT_MATRIX",
            "OFFLINE_CONFIG_AND_MOCK_ONLY",
            "UnsupportedCapabilityException",
        ):
            if token not in java_text:
                errors.append(f"StorageContractSuiteTest.java missing '{token}'")

    vdraft = root / "docs" / "storage-migration" / "v_draft_f_contract_test_matrix.md"
    if vdraft.is_file():
        doc_text = vdraft.read_text(encoding="utf-8")
        for phrase in (
            "storage-seaweedfs",
            "storage-ceph",
            "quay.io/ceph/demo",
            "5 minutes",
            "45 minutes",
            "tr_TR",
            "OFFLINE_CONFIG_AND_MOCK_ONLY",
        ):
            if phrase not in doc_text:
                errors.append(f"v_draft_f_contract_test_matrix.md missing '{phrase}'")

    try:
        pr_plan = matrix.build_matrix_plan(root, mode="pr")
        if [t.backend for t in pr_plan.live_targets] != ["seaweedfs"]:
            errors.append("PR contract mode must target seaweedfs exclusively")
        nightly_plan = matrix.build_matrix_plan(root, mode="nightly")
        for target in nightly_plan.live_targets:
            profiles_verified.append(target.compose_profile)
        for target in nightly_plan.offline_targets:
            profiles_verified.append(target.compose_profile)
    except matrix.ContractMatrixError as exc:
        errors.append(str(exc))

    if (root / "frontend").is_dir():
        ui_rep = matrix.verify_ui_storage_journey(root)
        if not ui_rep.passed:
            errors.append(f"UI storage journey check failed: {ui_rep.details}")

    return StorageFGateReport(profiles_verified=profiles_verified, errors=errors)


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(description="Verify SMD-50 Storage Contract Test Matrix")
    parser.add_argument("--repo-root", default=str(pathlib.Path(__file__).resolve().parents[1]))
    args = parser.parse_args(argv)

    report = verify_storage_f_matrix(pathlib.Path(args.repo_root))
    if report.errors:
        print(f"STORAGE_F_MATRIX_FAIL ({len(report.errors)} error(s)):")
        for err in report.errors:
            print(f" - {err}")
        return 1

    profiles_csv = ", ".join(report.profiles_verified)
    print(f"STORAGE_F_MATRIX_OK: verified contract matrix profiles [{profiles_csv}].")
    return 0


if __name__ == "__main__":  # pragma: no cover
    raise SystemExit(main())
