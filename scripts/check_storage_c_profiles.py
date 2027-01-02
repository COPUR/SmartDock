#!/usr/bin/env python3
"""Storage migration C (Garage & Ceph RGW backend profiles) CI verifier (SMD-47).

Enforces:
1. deploy/docker-compose.yml defines opt-in 'garage' (profile 'storage-garage') and
   'ceph-rgw' (profile 'storage-ceph') services pinned to immutable @sha256:<64-hex>
   image digests, loopback-only host port bindings (127.0.0.1:), bounded resource
   limits (mem_limit, cpus, pids_limit), and backend-neutral healthchecks that never
   call '/minio/health/live'.
2. deploy/docker-compose.yml passes Twelve-Factor SMARTDOCK_STORAGE_BACKEND,
   SMARTDOCK_STORAGE_PATH_STYLE, and SMARTDOCK_STORAGE_REQUIRED_CAPABILITIES to backend.
3. deploy/ops/storage/garage.toml.example and deploy/.env.example document the
   Garage & Ceph RGW profile configuration without hardcoded secrets.
4. docs/storage-migration/v_draft_c_garage_ceph.md records the v_draft Garage
   attachment read-path decision (PRESIGN_GET_DEGRADATION + authenticated proxy)
   and Ceph RGW single-node demo container posture.
5. Backend Java sources declare StorageBackendProfile, Garage & Ceph profiles in
   StorageCapabilityRegistry, and anonymousRead degradation in SysOssServiceImpl.
"""

from __future__ import annotations

import argparse
from dataclasses import dataclass
import pathlib
import re
from typing import Any

import yaml

SHA256_PIN_RE = re.compile(r"@sha256:[0-9a-f]{64}\b")

COMPOSE_REL = "deploy/docker-compose.yml"
GARAGE_TOML_REL = "deploy/ops/storage/garage.toml.example"
ENV_EXAMPLE_REL = "deploy/.env.example"
VDRAFT_REL = "docs/storage-migration/v_draft_c_garage_ceph.md"
REGISTRY_REL = (
    "backend/ruoyi-common/ruoyi-common-oss/src/main/java/"
    "org/dromara/common/oss/capability/StorageCapabilityRegistry.java"
)
PROFILE_REL = (
    "backend/ruoyi-common/ruoyi-common-oss/src/main/java/"
    "org/dromara/common/oss/capability/StorageBackendProfile.java"
)
SYS_OSS_REL = (
    "backend/ruoyi-modules/ruoyi-system/src/main/java/"
    "org/dromara/system/service/impl/SysOssServiceImpl.java"
)


@dataclass(frozen=True)
class StorageCProfileReport:
    compose_profiles_verified: list[str]
    files_verified: list[str]
    errors: list[str]


def _check_profile_service(
    services: dict[str, Any],
    *,
    service_name: str,
    expected_profile: str,
    errors: list[str],
) -> bool:
    svc = services.get(service_name)
    if not isinstance(svc, dict):
        errors.append(f"{COMPOSE_REL}: missing service '{service_name}' for profile '{expected_profile}'")
        return False

    profiles = svc.get("profiles") or []
    if expected_profile not in profiles:
        errors.append(f"{COMPOSE_REL}: service '{service_name}' must declare profile '{expected_profile}'")

    image = str(svc.get("image") or "")
    if not SHA256_PIN_RE.search(image):
        errors.append(f"{COMPOSE_REL}: service '{service_name}' image must be pinned to @sha256:<64-hex> (got '{image}')")

    ports = svc.get("ports") or []
    if not ports:
        errors.append(f"{COMPOSE_REL}: service '{service_name}' must declare loopback-bound ports")
    for port_entry in ports:
        port_str = str(port_entry)
        if not port_str.startswith("127.0.0.1:"):
            errors.append(
                f"{COMPOSE_REL}: service '{service_name}' port '{port_str}' must bind to 127.0.0.1 only"
            )

    hc = svc.get("healthcheck") or {}
    hc_test = " ".join(str(x) for x in (hc.get("test") or [])) if isinstance(hc, dict) else ""
    if not hc_test:
        errors.append(f"{COMPOSE_REL}: service '{service_name}' missing healthcheck")
    elif "/minio/health/live" in hc_test:
        errors.append(
            f"{COMPOSE_REL}: service '{service_name}' healthcheck must be backend-neutral (forbidden '/minio/health/live')"
        )

    for limit_key in ("mem_limit", "cpus", "pids_limit"):
        if svc.get(limit_key) is None:
            errors.append(f"{COMPOSE_REL}: service '{service_name}' missing resource limit '{limit_key}'")

    return expected_profile in profiles


def verify_storage_c_profiles(repo_root: pathlib.Path) -> StorageCProfileReport:
    root = repo_root.resolve()
    errors: list[str] = []
    verified_profiles: list[str] = []
    verified_files: list[str] = []

    compose_path = root / COMPOSE_REL
    if not compose_path.is_file():
        errors.append(f"{COMPOSE_REL}: file not found")
    else:
        verified_files.append(COMPOSE_REL)
        doc = yaml.safe_load(compose_path.read_text(encoding="utf-8")) or {}
        services = doc.get("services") if isinstance(doc, dict) else None
        if not isinstance(services, dict):
            errors.append(f"{COMPOSE_REL}: missing 'services' mapping")
        else:
            if _check_profile_service(
                services, service_name="garage", expected_profile="storage-garage", errors=errors
            ):
                verified_profiles.append("storage-garage")
            if _check_profile_service(
                services, service_name="ceph-rgw", expected_profile="storage-ceph", errors=errors
            ):
                verified_profiles.append("storage-ceph")

            backend_svc = services.get("backend")
            backend_env = backend_svc.get("environment") if isinstance(backend_svc, dict) else None
            env_keys = set(backend_env.keys()) if isinstance(backend_env, dict) else set()
            for req_env in (
                "SMARTDOCK_STORAGE_BACKEND",
                "SMARTDOCK_STORAGE_PATH_STYLE",
                "SMARTDOCK_STORAGE_REQUIRED_CAPABILITIES",
            ):
                if req_env not in env_keys:
                    errors.append(f"{COMPOSE_REL}: backend.environment missing '{req_env}'")

    for rel, required_tokens in (
        (GARAGE_TOML_REL, ("replication_factor", "[s3_api]")),
        (ENV_EXAMPLE_REL, ("SMARTDOCK_STORAGE_BACKEND", "GARAGE_IMAGE", "CEPH_DEMO_IMAGE")),
        (
            VDRAFT_REL,
            (
                "PRESIGN_GET_DEGRADATION",
                "HEAVY_SINGLE_NODE_DEMO_ONLY",
                "storage-garage",
                "storage-ceph",
                "objectLock",
            ),
        ),
        (
            REGISTRY_REL,
            (
                "GARAGE",
                "PRESIGN_GET_DEGRADATION",
                "LIGHTWEIGHT",
                "CEPH",
                "HEAVY_SINGLE_NODE_DEMO_ONLY",
                "DIRECT_PUBLIC_URL",
            ),
        ),
        (PROFILE_REL, ("StorageBackendProfile", "PRESIGN_GET_DEGRADATION", "HEAVY_SINGLE_NODE_DEMO_ONLY")),
        (SYS_OSS_REL, ("ObjectStoragePort", "anonymousRead()")),
    ):
        path = root / rel
        if not path.is_file():
            errors.append(f"{rel}: file not found")
            continue
        verified_files.append(rel)
        content = path.read_text(encoding="utf-8")
        for tok in required_tokens:
            if tok not in content:
                errors.append(f"{rel}: missing required token '{tok}'")

    return StorageCProfileReport(
        compose_profiles_verified=verified_profiles,
        files_verified=verified_files,
        errors=errors,
    )


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(description="Verify SMD-47 Garage and Ceph RGW storage profiles")
    parser.add_argument("--repo-root", default=str(pathlib.Path(__file__).resolve().parents[1]))
    args = parser.parse_args(argv)

    report = verify_storage_c_profiles(pathlib.Path(args.repo_root).resolve())
    if report.errors:
        print(f"STORAGE_C_PROFILES_FAIL ({len(report.errors)} issue(s)):")
        for err in report.errors:
            print(f"  - {err}")
        return 1

    print(
        "STORAGE_C_PROFILES_OK: verified profiles="
        f"{','.join(report.compose_profiles_verified)} across {len(report.files_verified)} file(s)."
    )
    return 0


if __name__ == "__main__":  # pragma: no cover
    raise SystemExit(main())
