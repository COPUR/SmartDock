"""Unit and repository acceptance tests for SMD-48 (Storage migration D: MinIO transition, Silo, MinIO ELS, AWS S3)."""

from __future__ import annotations

import pathlib

import pytest

import check_storage_d_profiles as gate

REPO_ROOT = pathlib.Path(__file__).resolve().parents[1]


def _write_fixture_repo(root: pathlib.Path) -> None:
    compose = root / "deploy" / "docker-compose.yml"
    compose.parent.mkdir(parents=True, exist_ok=True)
    compose.write_text(
        """name: smartdock
services:
  minio:
    image: ${MINIO_IMAGE:-pgsty/minio:RELEASE.2026-02-14T12-00-00Z@sha256:00c404465c4e7c4fd716d98caec2928e9e0f82c3548615662fdd3866ea9a28c0}
    ports:
      - "127.0.0.1:9000:9000"
      - "127.0.0.1:9001:9001"
    healthcheck:
      test: ["CMD-SHELL", "curl -sf http://127.0.0.1:9000/minio/health/live || exit 1"]
    mem_limit: 512m
    cpus: 1.0
    pids_limit: 256
  backend:
    build:
      context: ..
      dockerfile: deploy/backend/Dockerfile
    environment:
      SMARTDOCK_STORAGE_BACKEND: ${SMARTDOCK_STORAGE_BACKEND:-minio}
      SMARTDOCK_STORAGE_PATH_STYLE: ${SMARTDOCK_STORAGE_PATH_STYLE:-}
      SMARTDOCK_STORAGE_REQUIRED_CAPABILITIES: ${SMARTDOCK_STORAGE_REQUIRED_CAPABILITIES:-}
  silo:
    image: ${SILO_IMAGE:-pgsty/silo:RELEASE.2026-12-26T00-00-00Z@sha256:4689ceceda2aa0fd266c3c25036442a5c3af47abff78598a29c6df567c0942b8}
    profiles: ["storage-silo"]
    ports:
      - "127.0.0.1:9000:9000"
      - "127.0.0.1:9001:9001"
    healthcheck:
      test: ["CMD-SHELL", "curl -sf http://127.0.0.1:9000/minio/health/live || exit 1"]
    mem_limit: 512m
    cpus: 1.0
    pids_limit: 256
  minio-els:
    image: ${MINIO_ELS_IMAGE:-pgsty/minio:RELEASE.2026-02-14T12-00-00Z@sha256:00c404465c4e7c4fd716d98caec2928e9e0f82c3548615662fdd3866ea9a28c0}
    profiles: ["storage-minio-els"]
    ports:
      - "127.0.0.1:9000:9000"
      - "127.0.0.1:9001:9001"
    healthcheck:
      test: ["CMD-SHELL", "curl -sf http://127.0.0.1:9000/minio/health/live || exit 1"]
    mem_limit: 512m
    cpus: 1.0
    pids_limit: 256
  aws-s3-config-check:
    image: ${AWS_S3_CHECK_IMAGE:-python:3.12-slim@sha256:df5f432ededef71dda688441d1e57f631b2427541ac6cce5cf65da41745d3f76}
    profiles: ["storage-aws-s3"]
    deploy:
      replicas: 0
    command: ["python3", "-c", "print('aws-s3 offline config profile: zero paid CI traffic')"]
    mem_limit: 128m
    cpus: 0.25
    pids_limit: 64
""",
        encoding="utf-8",
    )

    env_example = root / "deploy" / ".env.example"
    env_example.write_text(
        "SMARTDOCK_STORAGE_BACKEND=minio\nSILO_IMAGE=pgsty/silo\nMINIO_ELS_IMAGE=pgsty/minio\nSMARTDOCK_STORAGE_AWS_ALLOW_PUBLIC_POLICY=false\n",
        encoding="utf-8",
    )

    vdraft = root / "docs" / "storage-migration" / "v_draft_d_minio_silo_els_aws.md"
    vdraft.parent.mkdir(parents=True, exist_ok=True)
    vdraft.write_text(
        "# Storage Migration D (v_draft -> MVP v0.1)\n"
        "Profiles: storage-minio (transition pgsty/minio), storage-silo, storage-minio-els, storage-aws-s3.\n"
        "Nightly matrix verification: NIGHTLY_CONTRACT_MATRIX verifies Silo and MinIO ELS capabilities.\n"
        "AWS S3: virtual-hosted default (pathStyle=false) or path-style override, Block Public Access caveat (SKIPPED_BLOCK_PUBLIC_ACCESS / CloudFront / presigned GET), OFFLINE_CONFIG_AND_MOCK_ONLY with zero paid CI traffic.\n",
        encoding="utf-8",
    )

    reg = (
        root
        / "backend/ruoyi-common/ruoyi-common-oss/src/main/java/org/dromara/common/oss/capability/StorageCapabilityRegistry.java"
    )
    reg.parent.mkdir(parents=True, exist_ok=True)
    reg.write_text(
        "SILO MINIO_ELS MINIO AWS_S3 NIGHTLY_CONTRACT_MATRIX OFFLINE_CONFIG_AND_MOCK_ONLY verifyNightlyCapabilityProbe",
        encoding="utf-8",
    )

    guard = (
        root
        / "backend/ruoyi-common/ruoyi-common-oss/src/main/java/org/dromara/common/oss/capability/AwsS3CiTrafficGuard.java"
    )
    guard.write_text(
        "public final class AwsS3CiTrafficGuard amazonaws.com zero paid test traffic in CI",
        encoding="utf-8",
    )

    bootstrap = (
        root
        / "backend/ruoyi-common/ruoyi-common-oss/src/main/java/org/dromara/common/oss/bootstrap/S3BucketBootstrap.java"
    )
    bootstrap.parent.mkdir(parents=True, exist_ok=True)
    bootstrap.write_text(
        "SKIPPED_BLOCK_PUBLIC_ACCESS Block Public Access",
        encoding="utf-8",
    )


def test_live_repository_passes_storage_d_gate() -> None:
    report = gate.verify_storage_d_profiles(REPO_ROOT)
    assert report.errors == [], f"Unexpected errors: {report.errors}"
    assert set(report.compose_profiles_verified) >= {
        "minio-transition",
        "storage-silo",
        "storage-minio-els",
        "storage-aws-s3",
    }


def test_live_repository_gate_is_idempotent(capsys: pytest.CaptureFixture[str]) -> None:
    rc1 = gate.main(["--repo-root", str(REPO_ROOT)])
    out1 = capsys.readouterr().out
    rc2 = gate.main(["--repo-root", str(REPO_ROOT)])
    out2 = capsys.readouterr().out
    assert rc1 == 0
    assert rc2 == 0
    assert out1 == out2


def test_fixture_passes_and_rejects_paid_ci_or_unpinned_violations(
    tmp_path: pathlib.Path, capsys: pytest.CaptureFixture[str]
) -> None:
    _write_fixture_repo(tmp_path)
    assert gate.verify_storage_d_profiles(tmp_path).errors == []

    # Break compose: remove minio transition, unpin silo, bind 0.0.0.0, and put live amazonaws.com in aws-s3 check!
    (tmp_path / "deploy" / "docker-compose.yml").write_text(
        """name: smartdock
services:
  backend:
    environment: {}
  silo:
    image: pgsty/silo:latest
    profiles: ["storage-silo"]
    ports:
      - "0.0.0.0:9000:9000"
  aws-s3-config-check:
    image: python:3.12-slim@sha256:df5f432ededef71dda688441d1e57f631b2427541ac6cce5cf65da41745d3f76
    profiles: ["storage-aws-s3"]
    command: ["curl", "https://s3.us-east-1.amazonaws.com/paid-bucket"]
""",
        encoding="utf-8",
    )
    (tmp_path / "docs" / "storage-migration" / "v_draft_d_minio_silo_els_aws.md").unlink()

    rc = gate.main(["--repo-root", str(tmp_path)])
    out = capsys.readouterr().out
    assert rc == 1
    assert "FAIL" in out
    errs = " | ".join(gate.verify_storage_d_profiles(tmp_path).errors)
    assert "minio" in errs
    assert "sha256" in errs
    assert "127.0.0.1" in errs
    assert "amazonaws.com" in errs
    assert "storage-minio-els" in errs
    assert "v_draft_d_minio_silo_els_aws.md" in errs


def test_missing_files_and_incomplete_tokens_fail_closed(tmp_path: pathlib.Path) -> None:
    empty_report = gate.verify_storage_d_profiles(tmp_path)
    assert any("missing deploy/docker-compose.yml" in e for e in empty_report.errors)
    assert any("missing deploy/.env.example" in e for e in empty_report.errors)

    _write_fixture_repo(tmp_path)
    (tmp_path / "deploy" / ".env.example").write_text("SMARTDOCK_STORAGE_BACKEND=minio\n", encoding="utf-8")
    (tmp_path / "docs" / "storage-migration" / "v_draft_d_minio_silo_els_aws.md").write_text(
        "# incomplete doc\n", encoding="utf-8"
    )
    (
        tmp_path
        / "backend/ruoyi-common/ruoyi-common-oss/src/main/java/org/dromara/common/oss/capability/AwsS3CiTrafficGuard.java"
    ).write_text("class Empty {}\n", encoding="utf-8")

    partial_report = gate.verify_storage_d_profiles(tmp_path)
    joined = " | ".join(partial_report.errors)
    assert "SILO_IMAGE=" in joined
    assert "NIGHTLY_CONTRACT_MATRIX" in joined
    assert "amazonaws.com" in joined
