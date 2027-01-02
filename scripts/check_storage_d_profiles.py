#!/usr/bin/env python3
"""CI verifier for SMD-48 (Storage migration D: MinIO transition, Silo, MinIO ELS, and AWS S3 profiles).

Verifies:
1. deploy/docker-compose.yml keeps the transition `minio` service intact (pinned @sha256, 127.0.0.1 loopback ports),
   exposes SMARTDOCK_STORAGE_BACKEND / SMARTDOCK_STORAGE_PATH_STYLE / SMARTDOCK_STORAGE_REQUIRED_CAPABILITIES on `backend`,
   defines `silo` (profile `storage-silo`) and `minio-els` (profile `storage-minio-els`) with @sha256 digests,
   loopback-only ports, healthchecks, and resource caps, and defines `aws-s3-config-check` (profile `storage-aws-s3`)
   with replicas: 0 and zero live `amazonaws.com` paid CI traffic.
2. deploy/.env.example documents SMARTDOCK_STORAGE_BACKEND, SILO_IMAGE, MINIO_ELS_IMAGE, and
   SMARTDOCK_STORAGE_AWS_ALLOW_PUBLIC_POLICY.
3. docs/storage-migration/v_draft_d_minio_silo_els_aws.md documents the v_draft -> MVP v0.1 decisions,
   nightly capability matrix verification, and AWS S3 Block Public Access / zero-paid-CI caveats.
4. Backend Java sources register SILO, MINIO_ELS, MINIO, AWS_S3, NIGHTLY_CONTRACT_MATRIX,
   OFFLINE_CONFIG_AND_MOCK_ONLY, verifyNightlyCapabilityProbe, AwsS3CiTrafficGuard, and SKIPPED_BLOCK_PUBLIC_ACCESS.
"""

from __future__ import annotations

import argparse
from dataclasses import dataclass
import pathlib
import re
import sys
from typing import Any

import yaml

SHA256_DEFAULT_RE = re.compile(r"@sha256:[0-9a-f]{64}\b")
ENV_DEFAULT_RE = re.compile(r"^\$\{[A-Za-z_][A-Za-z0-9_]*:-([^}]+)\}$")


@dataclass(frozen=True)
class StorageDGateReport:
    compose_profiles_verified: list[str]
    errors: list[str]


def _resolve_image_ref(raw_image: Any) -> str:
    text = str(raw_image or "").strip()
    match = ENV_DEFAULT_RE.match(text)
    return match.group(1).strip() if match else text


def _check_loopback_ports(service_name: str, svc: dict[str, Any], errors: list[str]) -> None:
    ports = svc.get("ports")
    if not isinstance(ports, list) or not ports:
        errors.append(f"compose service '{service_name}' must declare loopback 127.0.0.1 port bindings")
        return
    for entry in ports:
        port_str = str(entry).strip()
        if not port_str.startswith("127.0.0.1:"):
            errors.append(
                f"compose service '{service_name}' port '{port_str}' must bind strictly to 127.0.0.1"
            )


def _check_storage_service(
    service_name: str,
    expected_profile: str | None,
    services: dict[str, Any],
    verified_profiles: list[str],
    errors: list[str],
) -> None:
    svc = services.get(service_name)
    if not isinstance(svc, dict):
        label = expected_profile or service_name
        errors.append(f"compose missing required service '{service_name}' ({label})")
        return

    if expected_profile is not None:
        profiles = svc.get("profiles")
        if not isinstance(profiles, list) or expected_profile not in profiles:
            errors.append(
                f"compose service '{service_name}' must declare profile '{expected_profile}'"
            )

    resolved_img = _resolve_image_ref(svc.get("image"))
    if not SHA256_DEFAULT_RE.search(resolved_img):
        errors.append(
            f"compose service '{service_name}' image '{svc.get('image')}' must be pinned with @sha256:<64-hex>"
        )

    _check_loopback_ports(service_name, svc, errors)

    if not isinstance(svc.get("healthcheck"), dict):
        errors.append(f"compose service '{service_name}' must define a healthcheck")
    for limit_key in ("mem_limit", "cpus", "pids_limit"):
        if svc.get(limit_key) is None:
            errors.append(f"compose service '{service_name}' missing resource limit '{limit_key}'")

    verified_profiles.append(expected_profile or "minio-transition")


def _check_aws_s3_offline_service(
    services: dict[str, Any],
    verified_profiles: list[str],
    errors: list[str],
) -> None:
    svc = services.get("aws-s3-config-check")
    if not isinstance(svc, dict):
        errors.append("compose missing offline service 'aws-s3-config-check' (storage-aws-s3)")
        return

    profiles = svc.get("profiles")
    if not isinstance(profiles, list) or "storage-aws-s3" not in profiles:
        errors.append("compose service 'aws-s3-config-check' must declare profile 'storage-aws-s3'")

    resolved_img = _resolve_image_ref(svc.get("image"))
    if not SHA256_DEFAULT_RE.search(resolved_img):
        errors.append(
            f"compose service 'aws-s3-config-check' image '{svc.get('image')}' must be pinned with @sha256:<64-hex>"
        )

    deploy_cfg = svc.get("deploy")
    if not isinstance(deploy_cfg, dict) or deploy_cfg.get("replicas") != 0:
        errors.append("compose service 'aws-s3-config-check' must set deploy.replicas: 0 (offline profile)")

    serialized = yaml.safe_dump(svc)
    if "amazonaws.com" in serialized.lower():
        errors.append(
            "compose service 'aws-s3-config-check' must not contact live amazonaws.com endpoints (zero paid CI traffic)"
        )

    verified_profiles.append("storage-aws-s3")


def verify_storage_d_profiles(repo_root: pathlib.Path) -> StorageDGateReport:
    root = repo_root.resolve()
    errors: list[str] = []
    verified_profiles: list[str] = []

    compose_path = root / "deploy" / "docker-compose.yml"
    if not compose_path.is_file():
        errors.append("missing deploy/docker-compose.yml")
    else:
        doc = yaml.safe_load(compose_path.read_text(encoding="utf-8"))
        services = doc.get("services") if isinstance(doc, dict) else None
        if not isinstance(services, dict):
            errors.append("deploy/docker-compose.yml missing services mapping")
        else:
            _check_storage_service("minio", None, services, verified_profiles, errors)
            _check_storage_service("silo", "storage-silo", services, verified_profiles, errors)
            _check_storage_service("minio-els", "storage-minio-els", services, verified_profiles, errors)
            _check_aws_s3_offline_service(services, verified_profiles, errors)

            backend_svc = services.get("backend")
            backend_env = backend_svc.get("environment") if isinstance(backend_svc, dict) else None
            if not isinstance(backend_env, dict):
                errors.append("compose service 'backend' missing environment mapping")
            else:
                for env_key in (
                    "SMARTDOCK_STORAGE_BACKEND",
                    "SMARTDOCK_STORAGE_PATH_STYLE",
                    "SMARTDOCK_STORAGE_REQUIRED_CAPABILITIES",
                ):
                    if env_key not in backend_env:
                        errors.append(f"compose service 'backend' missing environment variable '{env_key}'")

    env_example = root / "deploy" / ".env.example"
    if not env_example.is_file():
        errors.append("missing deploy/.env.example")
    else:
        env_text = env_example.read_text(encoding="utf-8")
        for token in (
            "SMARTDOCK_STORAGE_BACKEND=",
            "SILO_IMAGE=",
            "MINIO_ELS_IMAGE=",
            "SMARTDOCK_STORAGE_AWS_ALLOW_PUBLIC_POLICY=",
        ):
            if token not in env_text:
                errors.append(f"deploy/.env.example missing '{token}'")

    vdraft = root / "docs" / "storage-migration" / "v_draft_d_minio_silo_els_aws.md"
    if not vdraft.is_file():
        errors.append("missing docs/storage-migration/v_draft_d_minio_silo_els_aws.md")
    else:
        doc_text = vdraft.read_text(encoding="utf-8")
        for required_phrase in (
            "storage-silo",
            "storage-minio-els",
            "storage-aws-s3",
            "NIGHTLY_CONTRACT_MATRIX",
            "Block Public Access",
            "SKIPPED_BLOCK_PUBLIC_ACCESS",
            "OFFLINE_CONFIG_AND_MOCK_ONLY",
        ):
            if required_phrase not in doc_text:
                errors.append(f"v_draft_d_minio_silo_els_aws.md missing '{required_phrase}'")

    java_checks = (
        (
            "backend/ruoyi-common/ruoyi-common-oss/src/main/java/org/dromara/common/oss/capability/StorageCapabilityRegistry.java",
            ("SILO", "MINIO_ELS", "MINIO", "AWS_S3", "NIGHTLY_CONTRACT_MATRIX", "OFFLINE_CONFIG_AND_MOCK_ONLY", "verifyNightlyCapabilityProbe"),
        ),
        (
            "backend/ruoyi-common/ruoyi-common-oss/src/main/java/org/dromara/common/oss/capability/AwsS3CiTrafficGuard.java",
            ("AwsS3CiTrafficGuard", "amazonaws.com"),
        ),
        (
            "backend/ruoyi-common/ruoyi-common-oss/src/main/java/org/dromara/common/oss/bootstrap/S3BucketBootstrap.java",
            ("SKIPPED_BLOCK_PUBLIC_ACCESS", "Block Public Access"),
        ),
    )
    for rel_path, tokens in java_checks:
        file_path = root / rel_path
        if not file_path.is_file():
            errors.append(f"missing {rel_path}")
            continue
        content = file_path.read_text(encoding="utf-8")
        for tok in tokens:
            if tok not in content:
                errors.append(f"{rel_path} missing required token '{tok}'")

    return StorageDGateReport(compose_profiles_verified=verified_profiles, errors=errors)


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(description="Verify SMD-48 Card D storage profiles and zero-paid-CI safeguards")
    parser.add_argument("--repo-root", default=str(pathlib.Path(__file__).resolve().parents[1]))
    args = parser.parse_args(argv)

    report = verify_storage_d_profiles(pathlib.Path(args.repo_root))
    if report.errors:
        print(f"STORAGE_D_PROFILES_FAIL ({len(report.errors)} error(s)):")
        for err in report.errors:
            print(f" - {err}")
        return 1

    profiles_csv = ", ".join(report.compose_profiles_verified)
    print(f"STORAGE_D_PROFILES_OK: verified profiles [{profiles_csv}] with zero paid AWS S3 CI traffic.")
    return 0


if __name__ == "__main__":  # pragma: no cover
    raise SystemExit(main())
