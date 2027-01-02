"""Unit and repository acceptance tests for SMD-47 (Storage migration C: Garage & Ceph RGW profiles)."""

from __future__ import annotations

import pathlib

import pytest

import check_storage_c_profiles as gate

REPO_ROOT = pathlib.Path(__file__).resolve().parents[1]


def _write_fixture_repo(root: pathlib.Path) -> None:
    compose = root / "deploy" / "docker-compose.yml"
    compose.parent.mkdir(parents=True, exist_ok=True)
    compose.write_text(
        """name: smartdock
services:
  backend:
    build:
      context: ..
      dockerfile: deploy/backend/Dockerfile
    environment:
      SMARTDOCK_STORAGE_BACKEND: ${SMARTDOCK_STORAGE_BACKEND:-minio}
      SMARTDOCK_STORAGE_PATH_STYLE: ${SMARTDOCK_STORAGE_PATH_STYLE:-}
      SMARTDOCK_STORAGE_REQUIRED_CAPABILITIES: ${SMARTDOCK_STORAGE_REQUIRED_CAPABILITIES:-}
  garage:
    image: ${GARAGE_IMAGE:-dxflrs/garage:v2.1.0@sha256:4c9b34c113e61358466e83fd6e7d66e6d18657ede14b776eb78a93ee8da7cf6a}
    profiles: ["storage-garage"]
    ports:
      - "127.0.0.1:3900:3900"
      - "127.0.0.1:3903:3903"
    healthcheck:
      test: ["CMD-SHELL", "wget -q -O /dev/null http://127.0.0.1:3903/health || exit 1"]
    mem_limit: 512m
    cpus: 1.0
    pids_limit: 256
  ceph-rgw:
    image: ${CEPH_DEMO_IMAGE:-quay.io/ceph/demo:latest-squid-devel@sha256:a900f0034b194f480a492a551a12931105e89df01e948678982b82320c85a12d}
    profiles: ["storage-ceph"]
    ports:
      - "127.0.0.1:8000:8000"
    healthcheck:
      test: ["CMD-SHELL", "curl -sf http://127.0.0.1:8000/ >/dev/null || exit 1"]
    mem_limit: 2g
    cpus: 2.0
    pids_limit: 512
""",
        encoding="utf-8",
    )

    garage_cfg = root / "deploy" / "ops" / "storage" / "garage.toml.example"
    garage_cfg.parent.mkdir(parents=True, exist_ok=True)
    garage_cfg.write_text(
        'replication_factor = 1\n[s3_api]\ns3_region = "us-east-1"\napi_bind_addr = "0.0.0.0:3900"\n',
        encoding="utf-8",
    )

    env_example = root / "deploy" / ".env.example"
    env_example.write_text(
        "SMARTDOCK_STORAGE_BACKEND=minio\nGARAGE_IMAGE=dxflrs/garage:v2.1.0@sha256:4c9b34c113e61358466e83fd6e7d66e6d18657ede14b776eb78a93ee8da7cf6a\n"
        "CEPH_DEMO_IMAGE=quay.io/ceph/demo:latest-squid-devel@sha256:a900f0034b194f480a492a551a12931105e89df01e948678982b82320c85a12d\n",
        encoding="utf-8",
    )

    vdraft = root / "docs" / "storage-migration" / "v_draft_c_garage_ceph.md"
    vdraft.parent.mkdir(parents=True, exist_ok=True)
    vdraft.write_text(
        "# Storage Migration C (v_draft -> MVP v0.1)\n"
        "Garage decision: PRESIGN_GET_DEGRADATION (120s presigned GET) + authenticated backend proxy (/resource/oss/download, /resource/oss/preview).\n"
        "Unsupported on Garage: objectLock, versioning, bucketNotifications, bucketPolicy, anonymousRead.\n"
        "Ceph RGW: storage-ceph single-node demo container (HEAVY_SINGLE_NODE_DEMO_ONLY) with full capability set.\n"
        "Compose profiles: storage-garage and storage-ceph.\n",
        encoding="utf-8",
    )

    reg = (
        root
        / "backend/ruoyi-common/ruoyi-common-oss/src/main/java/org/dromara/common/oss/capability/StorageCapabilityRegistry.java"
    )
    reg.parent.mkdir(parents=True, exist_ok=True)
    reg.write_text(
        "GARAGE PRESIGN_GET_DEGRADATION LIGHTWEIGHT CEPH HEAVY_SINGLE_NODE_DEMO_ONLY DIRECT_PUBLIC_URL",
        encoding="utf-8",
    )

    profile = (
        root
        / "backend/ruoyi-common/ruoyi-common-oss/src/main/java/org/dromara/common/oss/capability/StorageBackendProfile.java"
    )
    profile.write_text(
        "public record StorageBackendProfile PRESIGN_GET_DEGRADATION HEAVY_SINGLE_NODE_DEMO_ONLY",
        encoding="utf-8",
    )

    sys_oss = (
        root
        / "backend/ruoyi-modules/ruoyi-system/src/main/java/org/dromara/system/service/impl/SysOssServiceImpl.java"
    )
    sys_oss.parent.mkdir(parents=True, exist_ok=True)
    sys_oss.write_text(
        "ObjectStoragePort storage = OssFactory.port(oss.getService()); !storage.capabilities().anonymousRead()",
        encoding="utf-8",
    )


def test_live_repository_passes_storage_c_gate() -> None:
    report = gate.verify_storage_c_profiles(REPO_ROOT)
    assert report.errors == [], f"Unexpected errors: {report.errors}"
    assert "storage-garage" in report.compose_profiles_verified
    assert "storage-ceph" in report.compose_profiles_verified


def test_live_repository_gate_is_idempotent(capsys: pytest.CaptureFixture[str]) -> None:
    rc1 = gate.main(["--repo-root", str(REPO_ROOT)])
    out1 = capsys.readouterr().out
    rc2 = gate.main(["--repo-root", str(REPO_ROOT)])
    out2 = capsys.readouterr().out
    assert rc1 == 0
    assert rc2 == 0
    assert out1 == out2


def test_fixture_passes_and_rejects_policy_violations(
    tmp_path: pathlib.Path, capsys: pytest.CaptureFixture[str]
) -> None:
    _write_fixture_repo(tmp_path)
    ok_report = gate.verify_storage_c_profiles(tmp_path)
    assert ok_report.errors == []

    # Violation 1: MinIO healthcheck path + non-loopback port + unpinned image
    bad_compose = tmp_path / "deploy" / "docker-compose.yml"
    bad_compose.write_text(
        """name: smartdock
services:
  backend:
    environment: {}
  garage:
    image: dxflrs/garage:v2.1.0
    profiles: ["storage-garage"]
    ports:
      - "0.0.0.0:3900:3900"
    healthcheck:
      test: ["CMD-SHELL", "curl -sf http://127.0.0.1:3900/minio/health/live"]
""",
        encoding="utf-8",
    )
    (tmp_path / "docs" / "storage-migration" / "v_draft_c_garage_ceph.md").unlink()

    rc = gate.main(["--repo-root", str(tmp_path)])
    captured = capsys.readouterr().out
    assert rc == 1
    assert "FAIL" in captured
    bad_report = gate.verify_storage_c_profiles(tmp_path)
    joined = " | ".join(bad_report.errors)
    assert "sha256" in joined
    assert "127.0.0.1" in joined
    assert "/minio/health/live" in joined
    assert "storage-ceph" in joined
    assert "v_draft_c_garage_ceph.md" in joined
    assert "SMARTDOCK_STORAGE_BACKEND" in joined
