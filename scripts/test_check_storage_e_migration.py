"""Unit, E2E simulation, and repository acceptance tests for SMD-49 (Storage migration E: data migration tooling)."""

from __future__ import annotations

import hashlib
import json
import pathlib
import subprocess

import pytest

import check_storage_e_migration as gate
import storage_migration_e as mig

REPO_ROOT = pathlib.Path(__file__).resolve().parents[1]


def _write_bytes(path: pathlib.Path, content: bytes) -> str:
    path.parent.mkdir(parents=True, exist_ok=True)
    path.write_bytes(content)
    return hashlib.sha256(content).hexdigest()


def test_live_repository_passes_storage_e_gate_and_is_idempotent(
    capsys: pytest.CaptureFixture[str],
) -> None:
    report = gate.verify_storage_e_migration(REPO_ROOT)
    assert report.errors == [], f"Unexpected errors: {report.errors}"
    assert set(report.phases_verified) >= {
        "initial-sync",
        "incremental-sync",
        "write-freeze",
        "final-sync",
        "verify",
        "cutover",
        "observation",
        "rollback",
    }

    rc1 = gate.main(["--repo-root", str(REPO_ROOT)])
    out1 = capsys.readouterr().out
    rc2 = gate.main(["--repo-root", str(REPO_ROOT)])
    out2 = capsys.readouterr().out
    assert rc1 == 0
    assert rc2 == 0
    assert out1 == out2


def test_end_to_end_migration_lifecycle_sync_verify_cutover_observation_and_rollback(
    tmp_path: pathlib.Path,
) -> None:
    src_bucket = tmp_path / "source" / "smartdock"
    dst_bucket = tmp_path / "target" / "smartdock"
    state_dir = tmp_path / "state"
    env_file = tmp_path / ".env"
    nginx_conf = tmp_path / "nginx.conf"

    env_file.write_text(
        "SMARTDOCK_STORAGE_BACKEND=minio\nSMARTDOCK_STORAGE_WRITE_FREEZE=false\n",
        encoding="utf-8",
    )
    nginx_conf.write_text(
        "server {\n"
        "    location /oss/ {\n"
        "        proxy_pass http://minio:9000/;\n"
        "    }\n"
        "}\n",
        encoding="utf-8",
    )

    # Seed initial objects in source
    _write_bytes(src_bucket / "2027/01/01/a.txt", b"alpha-initial")
    _write_bytes(src_bucket / "2027/01/01/b.pdf", b"%PDF-1.4 beta-doc")

    # 1. Initial sync (writes open)
    r_init = mig.run_sync_phase(
        phase="initial-sync",
        source_root=src_bucket,
        target_root=dst_bucket,
        state_dir=state_dir,
        require_freeze=False,
    )
    assert r_init.copied_keys == ["2027/01/01/a.txt", "2027/01/01/b.pdf"]
    assert (dst_bucket / "2027/01/01/a.txt").read_bytes() == b"alpha-initial"

    # Live traffic writes c.txt before freeze -> incremental sync catches up
    _write_bytes(src_bucket / "2027/01/01/c.txt", b"charlie-incremental")
    r_inc = mig.run_sync_phase(
        phase="incremental-sync",
        source_root=src_bucket,
        target_root=dst_bucket,
        state_dir=state_dir,
        require_freeze=False,
    )
    assert r_inc.copied_keys == ["2027/01/01/c.txt"]

    # Last write lands right before short write freeze
    _write_bytes(src_bucket / "2027/01/01/d.txt", b"delta-before-freeze")

    # Attempting final-sync without write freeze must fail closed!
    with pytest.raises(mig.MigrationGateError, match="write freeze"):
        mig.run_sync_phase(
            phase="final-sync",
            source_root=src_bucket,
            target_root=dst_bucket,
            state_dir=state_dir,
            require_freeze=True,
        )

    # 2. Enable short write freeze & run final-sync
    mig.set_write_freeze(env_file=env_file, state_dir=state_dir, enabled=True)
    assert "SMARTDOCK_STORAGE_WRITE_FREEZE=true" in env_file.read_text(encoding="utf-8")

    r_final = mig.run_sync_phase(
        phase="final-sync",
        source_root=src_bucket,
        target_root=dst_bucket,
        state_dir=state_dir,
        require_freeze=True,
    )
    assert r_final.copied_keys == ["2027/01/01/d.txt"]

    # Idempotent re-run of final-sync copies 0 files
    r_final_again = mig.run_sync_phase(
        phase="final-sync",
        source_root=src_bucket,
        target_root=dst_bucket,
        state_dir=state_dir,
        require_freeze=True,
    )
    assert r_final_again.copied_keys == []

    # 3. Five-fold verification (checksums, count/bytes, sys_oss keys, sample SHA-256, smoke)
    sys_oss_keys_file = tmp_path / "sys_oss_keys.txt"
    sys_oss_keys_file.write_text(
        "2027/01/01/a.txt\n2027/01/01/b.pdf\nhttp://127.0.0.1/oss/smartdock/2027/01/01/c.txt\n2027/01/01/d.txt\n",
        encoding="utf-8",
    )
    smoke_report_file = tmp_path / "smoke.json"
    smoke_report_file.write_text(
        json.dumps(
            {
                "upload": True,
                "download": True,
                "anonymous_oss_read": True,
                "private_presign_get": True,
                "delete": True,
                "assistant_text_extract": True,
            }
        ),
        encoding="utf-8",
    )

    v_report = mig.verify_migration(
        source_root=src_bucket,
        target_root=dst_bucket,
        sys_oss_keys_file=sys_oss_keys_file,
        bucket_name="smartdock",
        sample_size=3,
        smoke_report_file=smoke_report_file,
        state_dir=state_dir,
    )
    assert v_report.passed is True
    assert v_report.checksum_mismatches == []
    assert v_report.missing_sys_oss_keys == []
    assert v_report.source_count == 4
    assert v_report.target_count == 4
    assert v_report.source_total_bytes == v_report.target_total_bytes
    assert len(v_report.sampled_sha256) == 3

    # 4. Cutover (updates endpoint plan, nginx /oss/ upstream, Redis cache clear script, releases write freeze)
    cutover = mig.execute_cutover(
        state_dir=state_dir,
        env_file=env_file,
        nginx_conf=nginx_conf,
        source_endpoint="minio:9000",
        target_endpoint="seaweedfs:8333",
        target_backend="seaweedfs",
        config_key="minio",
        tenant_id="000000",
    )
    assert cutover.target_endpoint == "seaweedfs:8333"
    assert "proxy_pass http://seaweedfs:8333/;" in nginx_conf.read_text(encoding="utf-8")
    assert "SMARTDOCK_STORAGE_BACKEND=seaweedfs" in env_file.read_text(encoding="utf-8")
    assert "SMARTDOCK_STORAGE_WRITE_FREEZE=false" in env_file.read_text(encoding="utf-8")
    assert "global:sys_oss:default_config" in cutover.redis_cache_clear_commands[0]
    assert "global:sys_oss_config" in " ".join(cutover.redis_cache_clear_commands)
    assert "endpoint = 'seaweedfs:8333'" in cutover.sql_statement

    # 5. Observation window (>= 7 days, source read-only policy)
    obs = mig.enter_observation_window(
        state_dir=state_dir,
        bucket_name="smartdock",
        retention_days=7,
    )
    assert obs.retention_days == 7
    assert '"s3:GetObject"' in obs.read_only_bucket_policy_json
    assert '"s3:PutObject"' not in obs.read_only_bucket_policy_json

    # Simulate post-cutover writes landing ONLY on target during observation window
    _write_bytes(dst_bucket / "2027/01/02/post-cutover-1.txt", b"new-after-cutover-1")
    _write_bytes(dst_bucket / "2027/01/02/post-cutover-2.txt", b"new-after-cutover-2")
    assert not (src_bucket / "2027/01/02/post-cutover-1.txt").exists()

    # 6. Rollback: freeze writes -> copy post-cutover writes target->source -> verify checksum parity -> restore source
    rb = mig.execute_rollback(
        source_root=src_bucket,
        target_root=dst_bucket,
        state_dir=state_dir,
        env_file=env_file,
        nginx_conf=nginx_conf,
        source_backend="minio",
        config_key="minio",
        tenant_id="000000",
    )
    assert sorted(rb.copied_back_keys) == [
        "2027/01/02/post-cutover-1.txt",
        "2027/01/02/post-cutover-2.txt",
    ]
    assert (src_bucket / "2027/01/02/post-cutover-1.txt").read_bytes() == b"new-after-cutover-1"
    assert "proxy_pass http://minio:9000/;" in nginx_conf.read_text(encoding="utf-8")
    assert "SMARTDOCK_STORAGE_BACKEND=minio" in env_file.read_text(encoding="utf-8")
    assert "SMARTDOCK_STORAGE_WRITE_FREEZE=false" in env_file.read_text(encoding="utf-8")
    assert rb.post_rollback_checksum_mismatches == []


def test_verification_and_cutover_fail_closed_on_drift_missing_keys_or_bad_inputs(
    tmp_path: pathlib.Path,
) -> None:
    src_bucket = tmp_path / "src"
    dst_bucket = tmp_path / "dst"
    state_dir = tmp_path / "state"
    env_file = tmp_path / ".env"
    nginx_conf = tmp_path / "nginx.conf"
    env_file.write_text("SMARTDOCK_STORAGE_BACKEND=minio\n", encoding="utf-8")
    nginx_conf.write_text("location /oss/ { proxy_pass http://minio:9000/; }\n", encoding="utf-8")

    _write_bytes(src_bucket / "k1.txt", b"good-bytes")
    _write_bytes(dst_bucket / "k1.txt", b"corrupted!")

    keys_file = tmp_path / "keys.txt"
    keys_file.write_text("k1.txt\nmissing-in-target.txt\n", encoding="utf-8")

    bad_smoke = tmp_path / "bad_smoke.json"
    bad_smoke.write_text(json.dumps({"upload": True, "download": False}), encoding="utf-8")

    v_bad = mig.verify_migration(
        source_root=src_bucket,
        target_root=dst_bucket,
        sys_oss_keys_file=keys_file,
        bucket_name="smartdock",
        sample_size=2,
        smoke_report_file=bad_smoke,
        state_dir=state_dir,
    )
    assert v_bad.passed is False
    assert "k1.txt" in v_bad.checksum_mismatches
    assert "missing-in-target.txt" in v_bad.missing_sys_oss_keys
    assert v_bad.smoke_failures

    # Cutover must refuse to proceed when verification failed!
    with pytest.raises(mig.MigrationGateError, match="verification"):
        mig.execute_cutover(
            state_dir=state_dir,
            env_file=env_file,
            nginx_conf=nginx_conf,
            source_endpoint="minio:9000",
            target_endpoint="seaweedfs:8333",
            target_backend="seaweedfs",
            config_key="minio",
            tenant_id="000000",
        )
    # Nginx upstream remained untouched (zero partial state)
    assert "http://minio:9000/;" in nginx_conf.read_text(encoding="utf-8")

    # Observation window rejects < 7 days
    with pytest.raises(mig.MigrationGateError, match="7"):
        mig.enter_observation_window(state_dir=state_dir, bucket_name="smartdock", retention_days=2)

    # Rclone command builder redacts credentials and uses --checksum
    cmd_plan = mig.build_rclone_command_plan(
        operation="sync",
        source_remote="source:smartdock",
        target_remote="target:smartdock",
        transfers=8,
    )
    assert "--checksum" in cmd_plan
    assert "sync" in cmd_plan

    with pytest.raises(mig.MigrationGateError):
        mig.build_rclone_command_plan(
            operation="purge",
            source_remote="source:smartdock",
            target_remote="target:smartdock",
        )


def test_cli_entrypoints_and_shell_wrapper_execute_cleanly(tmp_path: pathlib.Path) -> None:
    src = tmp_path / "src"
    dst = tmp_path / "dst"
    state = tmp_path / "state"
    env_file = tmp_path / ".env"
    nginx_conf = tmp_path / "nginx.conf"
    keys_file = tmp_path / "keys.txt"
    env_file.write_text("SMARTDOCK_STORAGE_BACKEND=minio\n", encoding="utf-8")
    nginx_conf.write_text("location /oss/ {\n    proxy_pass http://minio:9000/;\n}\n", encoding="utf-8")
    _write_bytes(src / "doc.txt", b"cli-payload")
    keys_file.write_text("doc.txt\n", encoding="utf-8")

    wrapper = REPO_ROOT / "deploy" / "scripts" / "migrate-storage.sh"
    assert wrapper.is_file()

    assert mig.main(["initial-sync", "--source-dir", str(src), "--target-dir", str(dst), "--state-dir", str(state)]) == 0
    assert mig.main(["write-freeze", "--enable", "--env-file", str(env_file), "--state-dir", str(state)]) == 0
    assert mig.main(["final-sync", "--source-dir", str(src), "--target-dir", str(dst), "--state-dir", str(state)]) == 0
    assert (
        mig.main(
            [
                "verify",
                "--source-dir",
                str(src),
                "--target-dir",
                str(dst),
                "--sys-oss-keys",
                str(keys_file),
                "--bucket",
                "smartdock",
                "--state-dir",
                str(state),
            ]
        )
        == 0
    )
    assert (
        mig.main(
            [
                "cutover",
                "--state-dir",
                str(state),
                "--env-file",
                str(env_file),
                "--nginx-conf",
                str(nginx_conf),
                "--source-endpoint",
                "minio:9000",
                "--target-endpoint",
                "seaweedfs:8333",
                "--target-backend",
                "seaweedfs",
            ]
        )
        == 0
    )
    assert mig.main(["observation", "--state-dir", str(state), "--bucket", "smartdock", "--days", "7"]) == 0
    assert (
        mig.main(
            [
                "rollback",
                "--source-dir",
                str(src),
                "--target-dir",
                str(dst),
                "--state-dir",
                str(state),
                "--env-file",
                str(env_file),
                "--nginx-conf",
                str(nginx_conf),
                "--source-backend",
                "minio",
            ]
        )
        == 0
    )

    help_proc = subprocess.run(["bash", str(wrapper), "--help"], capture_output=True, text=True, check=False)
    assert help_proc.returncode == 0
    assert "initial-sync" in help_proc.stdout
    assert "rollback" in help_proc.stdout


def test_gate_rejects_missing_runbook_sections_or_missing_scripts(
    tmp_path: pathlib.Path, capsys: pytest.CaptureFixture[str]
) -> None:
    rc = gate.main(["--repo-root", str(tmp_path)])
    out = capsys.readouterr().out
    assert rc == 1
    assert "FAIL" in out
    joined = " | ".join(gate.verify_storage_e_migration(tmp_path).errors)
    assert "migrate-storage.sh" in joined
    assert "storage_migration_e.py" in joined
    assert "v_draft_e_data_migration_runbook.md" in joined
    assert "StorageWriteFreezeGuard.java" in joined
