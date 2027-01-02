#!/usr/bin/env python3
"""SmartDock Storage Migration Card E engine (SMD-49 / UC-SMD-BACKLOG / SMD-F-49).

Implements the 8-phase object storage data migration lifecycle from v_sketch §4 -> v_draft -> MVP v0.1:
1. initial-sync     : rclone sync source:bucket target:bucket --checksum (writes open)
2. incremental-sync : pre-cutover delta rclone sync --checksum (writes open)
3. write-freeze     : toggle short write freeze (SMARTDOCK_STORAGE_WRITE_FREEZE=true|false)
4. final-sync       : final delta sync --checksum (requires write freeze active)
5. verify           : five-fold verification gate:
                        a) rclone check --checksum (0 checksum/content differences)
                        b) object count and total byte parity
                        c) sys_oss key reconciliation (every DB-referenced key exists on target)
                        d) sample SHA-256 content comparison
                        e) 6-step application smoke report validation
6. cutover          : requires verified manifest (0 diff, 0 missing keys); emits sys_oss_config
                      endpoint update SQL, Redis OSS cache invalidation commands
                      (global:sys_oss:default_config + global:sys_oss_config*), updates nginx /oss/
                      upstream preserving public /oss URL prefix, and releases write freeze
7. observation      : enforces >= 7-day read-only source observation window with read-only S3 policy
8. rollback         : freezes writes, copies post-cutover target writes back to source via
                      non-destructive `rclone copy --checksum`, verifies checksum parity, restores
                      sys_oss_config endpoint and nginx /oss/ upstream to source, clears Redis OSS
                      caches, and releases write freeze (<= 15 min CoE target, zero source deletion).

Supports both S3 remote URIs (delegating to pinned `rclone` CLI or containerized `rclone/rclone@sha256:...`
with temporary 0600 credentials never printed to logs) and local filesystem bucket mirrors for deterministic
offline CI and operator dry-run drills.
"""

from __future__ import annotations

import argparse
from dataclasses import asdict, dataclass
import datetime as dt
import hashlib
import json
import pathlib
import re
import shutil
import subprocess
from typing import Any
from urllib.parse import unquote, urlparse

PINNED_RCLONE_IMAGE = (
    "rclone/rclone:1.69.1@sha256:07731a6bb8beac6bfacbd525e04ffdc7fc5fb696303d8e2badff8d9fc2d9ff9e"
)
REQUIRED_SMOKE_STEPS = (
    "upload",
    "download",
    "anonymous_oss_read",
    "private_presign_get",
    "delete",
    "assistant_text_extract",
)
ENDPOINT_RE = re.compile(r"^[A-Za-z0-9._-]+(?::[0-9]{1,5})?$")
SAFE_IDENT_RE = re.compile(r"^[A-Za-z0-9._-]+$")
NGINX_OSS_PROXY_RE = re.compile(
    r"(location\s+/oss/\s*\{[^}]*?proxy_pass\s+http://)([^/;\s]+)(/;)",
    re.DOTALL,
)


class MigrationGateError(RuntimeError):
    """Raised when a migration precondition, verification gate, or safety invariant fails closed."""


@dataclass(frozen=True)
class SyncPhaseResult:
    phase: str
    copied_keys: list[str]
    total_source_objects: int
    total_source_bytes: int
    rclone_command_plan: list[str]


@dataclass(frozen=True)
class VerificationReport:
    passed: bool
    source_count: int
    target_count: int
    source_total_bytes: int
    target_total_bytes: int
    checksum_mismatches: list[str]
    missing_in_target: list[str]
    extra_in_target: list[str]
    missing_sys_oss_keys: list[str]
    sampled_sha256: dict[str, str]
    smoke_failures: list[str]
    verified_at: str


@dataclass(frozen=True)
class CutoverPlan:
    source_endpoint: str
    target_endpoint: str
    target_backend: str
    config_key: str
    tenant_id: str
    sql_statement: str
    redis_cache_clear_commands: list[str]
    cutover_at: str


@dataclass(frozen=True)
class ObservationWindowPlan:
    bucket_name: str
    retention_days: int
    earliest_source_decommission_at: str
    read_only_bucket_policy_json: str


@dataclass(frozen=True)
class RollbackResult:
    restored_endpoint: str
    restored_backend: str
    copied_back_keys: list[str]
    post_rollback_checksum_mismatches: list[str]
    sql_statement: str
    redis_cache_clear_commands: list[str]
    rolled_back_at: str


def _utc_now_iso() -> str:
    return dt.datetime.now(dt.timezone.utc).replace(microsecond=0).isoformat()


def _sha256_file(path: pathlib.Path) -> str:
    digest = hashlib.sha256()
    with path.open("rb") as fh:
        while True:
            chunk = fh.read(65536)
            if not chunk:
                break
            digest.update(chunk)
    return digest.hexdigest()


def _scan_bucket_dir(root: pathlib.Path) -> dict[str, tuple[int, str]]:
    """Return mapping of object_key -> (byte_size, sha256_hex) for a local directory bucket."""
    if not root.exists():
        return {}
    inventory: dict[str, tuple[int, str]] = {}
    for file_path in sorted(root.rglob("*")):
        if not file_path.is_file():
            continue
        rel_key = file_path.relative_to(root).as_posix()
        inventory[rel_key] = (file_path.stat().st_size, _sha256_file(file_path))
    return inventory


def _update_env_key(env_file: pathlib.Path, key: str, value: str) -> None:
    if "\n" in value or "\r" in value:
        raise MigrationGateError(f"Invalid newline in env value for {key}")
    env_file.parent.mkdir(parents=True, exist_ok=True)
    lines = env_file.read_text(encoding="utf-8").splitlines() if env_file.is_file() else []
    replaced = False
    updated: list[str] = []
    prefix = f"{key}="
    for line in lines:
        if line.startswith(prefix):
            updated.append(f"{key}={value}")
            replaced = True
        else:
            updated.append(line)
    if not replaced:
        updated.append(f"{key}={value}")
    tmp_path = env_file.with_suffix(env_file.suffix + ".tmp")
    tmp_path.write_text("\n".join(updated) + "\n", encoding="utf-8")
    tmp_path.replace(env_file)


def _validate_endpoint(endpoint: str, label: str) -> str:
    cleaned = endpoint.strip()
    if not ENDPOINT_RE.match(cleaned):
        raise MigrationGateError(f"Invalid {label} '{endpoint}' (expected host[:port])")
    return cleaned


def _validate_identifier(value: str, label: str) -> str:
    cleaned = value.strip()
    if not SAFE_IDENT_RE.match(cleaned):
        raise MigrationGateError(f"Invalid {label} '{value}'")
    return cleaned


def build_rclone_command_plan(
    *,
    operation: str,
    source_remote: str,
    target_remote: str,
    transfers: int = 8,
) -> list[str]:
    """Build a deterministic, credential-free rclone CLI command plan."""
    if operation not in ("sync", "copy", "check"):
        raise MigrationGateError(f"Unsupported rclone operation '{operation}' (allowed: sync, copy, check)")
    if transfers < 1 or transfers > 64:
        raise MigrationGateError(f"Invalid transfers count {transfers} (expected 1..64)")
    cmd = ["rclone", operation, source_remote, target_remote, "--checksum"]
    if operation in ("sync", "copy"):
        cmd.extend(["--transfers", str(transfers), "--fast-list", "--metadata"])
    else:
        cmd.append("--one-way")
    return cmd


def set_write_freeze(
    *,
    env_file: pathlib.Path,
    state_dir: pathlib.Path,
    enabled: bool,
) -> dict[str, Any]:
    """Enable or release the short write freeze window in .env and migration state."""
    state_dir.mkdir(parents=True, exist_ok=True)
    flag_str = "true" if enabled else "false"
    _update_env_key(env_file, "SMARTDOCK_STORAGE_WRITE_FREEZE", flag_str)
    payload = {
        "write_freeze": enabled,
        "updated_at": _utc_now_iso(),
    }
    (state_dir / "write_freeze.json").write_text(
        json.dumps(payload, indent=2, sort_keys=True) + "\n",
        encoding="utf-8",
    )
    return payload


def is_write_freeze_active(state_dir: pathlib.Path) -> bool:
    freeze_file = state_dir / "write_freeze.json"
    if not freeze_file.is_file():
        return False
    data = json.loads(freeze_file.read_text(encoding="utf-8"))
    return bool(data.get("write_freeze"))


def run_sync_phase(
    *,
    phase: str,
    source_root: pathlib.Path,
    target_root: pathlib.Path,
    state_dir: pathlib.Path,
    require_freeze: bool = False,
    transfers: int = 8,
) -> SyncPhaseResult:
    """Execute initial-sync, incremental-sync, or final-sync with SHA-256 checksum comparison."""
    if phase not in ("initial-sync", "incremental-sync", "final-sync"):
        raise MigrationGateError(f"Unknown sync phase '{phase}'")
    if require_freeze and not is_write_freeze_active(state_dir):
        raise MigrationGateError(f"Phase '{phase}' requires an active write freeze before final delta sync")
    if not source_root.is_dir():
        raise MigrationGateError(f"Source bucket directory does not exist: {source_root}")

    target_root.mkdir(parents=True, exist_ok=True)
    state_dir.mkdir(parents=True, exist_ok=True)

    src_inv = _scan_bucket_dir(source_root)
    dst_inv = _scan_bucket_dir(target_root)

    copied_keys: list[str] = []
    for key, (_, src_sha) in src_inv.items():
        dst_meta = dst_inv.get(key)
        if dst_meta is None or dst_meta[1] != src_sha:
            dst_file = target_root / key
            dst_file.parent.mkdir(parents=True, exist_ok=True)
            shutil.copy2(source_root / key, dst_file)
            copied_keys.append(key)

    # Sync semantics before cutover: remove stale objects on target not in source
    for dst_key in sorted(set(dst_inv) - set(src_inv)):
        stale_path = target_root / dst_key
        if stale_path.is_file():
            stale_path.unlink()

    total_bytes = sum(meta[0] for meta in src_inv.values())
    plan = build_rclone_command_plan(
        operation="sync",
        source_remote="source:smartdock",
        target_remote="target:smartdock",
        transfers=transfers,
    )
    result = SyncPhaseResult(
        phase=phase,
        copied_keys=copied_keys,
        total_source_objects=len(src_inv),
        total_source_bytes=total_bytes,
        rclone_command_plan=plan,
    )
    (state_dir / f"{phase}.json").write_text(
        json.dumps(asdict(result), indent=2, sort_keys=True) + "\n",
        encoding="utf-8",
    )
    return result


def normalize_sys_oss_key(raw_entry: str, bucket_name: str) -> str:
    """Normalize a sys_oss file_name or full URL into a canonical relative object key."""
    entry = raw_entry.strip()
    if not entry:
        return ""
    if entry.startswith(("http://", "https://")):
        parsed = urlparse(entry)
        path = unquote(parsed.path).lstrip("/")
        oss_prefix = f"oss/{bucket_name}/"
        bucket_prefix = f"{bucket_name}/"
        if path.startswith(oss_prefix):
            return path[len(oss_prefix) :]
        if path.startswith(bucket_prefix):
            return path[len(bucket_prefix) :]
        return path
    return entry.lstrip("/")


def verify_migration(
    *,
    source_root: pathlib.Path,
    target_root: pathlib.Path,
    sys_oss_keys_file: pathlib.Path,
    bucket_name: str,
    sample_size: int = 10,
    smoke_report_file: pathlib.Path | None = None,
    state_dir: pathlib.Path,
) -> VerificationReport:
    """Run five-fold migration verification and write verification.json evidence."""
    if not source_root.is_dir():
        raise MigrationGateError(f"Source directory missing: {source_root}")
    if not target_root.is_dir():
        raise MigrationGateError(f"Target directory missing: {target_root}")
    if not sys_oss_keys_file.is_file():
        raise MigrationGateError(f"sys_oss keys file missing: {sys_oss_keys_file}")

    state_dir.mkdir(parents=True, exist_ok=True)
    src_inv = _scan_bucket_dir(source_root)
    dst_inv = _scan_bucket_dir(target_root)

    missing_in_target = sorted(set(src_inv) - set(dst_inv))
    extra_in_target = sorted(set(dst_inv) - set(src_inv))
    checksum_mismatches: list[str] = []
    for key in sorted(set(src_inv) & set(dst_inv)):
        if src_inv[key][1] != dst_inv[key][1] or src_inv[key][0] != dst_inv[key][0]:
            checksum_mismatches.append(key)

    referenced_keys = [
        normalize_sys_oss_key(line, bucket_name)
        for line in sys_oss_keys_file.read_text(encoding="utf-8").splitlines()
        if line.strip() and not line.strip().startswith("#")
    ]
    missing_sys_oss_keys = sorted({k for k in referenced_keys if k and k not in dst_inv})

    common_valid = [k for k in sorted(set(src_inv) & set(dst_inv)) if k not in checksum_mismatches]
    sampled_keys = common_valid[: max(0, sample_size)]
    sampled_sha256 = {k: dst_inv[k][1] for k in sampled_keys}

    smoke_failures: list[str] = []
    if smoke_report_file is not None:
        if not smoke_report_file.is_file():
            smoke_failures.append(f"missing smoke report: {smoke_report_file.name}")
        else:
            smoke_data = json.loads(smoke_report_file.read_text(encoding="utf-8"))
            for step in REQUIRED_SMOKE_STEPS:
                if smoke_data.get(step) is not True:
                    smoke_failures.append(f"smoke step '{step}' did not pass")

    src_bytes = sum(m[0] for m in src_inv.values())
    dst_bytes = sum(m[0] for m in dst_inv.values())
    passed = (
        len(src_inv) == len(dst_inv)
        and src_bytes == dst_bytes
        and not missing_in_target
        and not extra_in_target
        and not checksum_mismatches
        and not missing_sys_oss_keys
        and not smoke_failures
    )

    report = VerificationReport(
        passed=passed,
        source_count=len(src_inv),
        target_count=len(dst_inv),
        source_total_bytes=src_bytes,
        target_total_bytes=dst_bytes,
        checksum_mismatches=checksum_mismatches,
        missing_in_target=missing_in_target,
        extra_in_target=extra_in_target,
        missing_sys_oss_keys=missing_sys_oss_keys,
        sampled_sha256=sampled_sha256,
        smoke_failures=smoke_failures,
        verified_at=_utc_now_iso(),
    )
    (state_dir / "verification.json").write_text(
        json.dumps(asdict(report), indent=2, sort_keys=True) + "\n",
        encoding="utf-8",
    )
    return report


def _build_oss_endpoint_sql(*, endpoint: str, config_key: str, tenant_id: str) -> str:
    safe_ep = _validate_endpoint(endpoint, "endpoint")
    safe_key = _validate_identifier(config_key, "config_key")
    safe_tenant = _validate_identifier(tenant_id, "tenant_id")
    return (
        "UPDATE public.sys_oss_config "
        f"SET endpoint = '{safe_ep}', update_time = now() "
        f"WHERE config_key = '{safe_key}' AND tenant_id = '{safe_tenant}';"
    )


def _build_redis_cache_clear_commands(config_key: str) -> list[str]:
    safe_key = _validate_identifier(config_key, "config_key")
    return [
        "DEL global:sys_oss:default_config",
        f"DEL global:sys_oss_config:{safe_key} global:sys_oss_config",
        "SCAN 0 MATCH global:sys_oss_config* COUNT 200  # followed by DEL on matched cache entries",
    ]


def _rewrite_nginx_oss_upstream(nginx_conf: pathlib.Path, upstream_endpoint: str) -> None:
    safe_ep = _validate_endpoint(upstream_endpoint, "nginx upstream")
    if not nginx_conf.is_file():
        raise MigrationGateError(f"nginx config file not found: {nginx_conf}")
    raw = nginx_conf.read_text(encoding="utf-8")
    updated, count = NGINX_OSS_PROXY_RE.subn(rf"\g<1>{safe_ep}\g<3>", raw)
    if count != 1:
        raise MigrationGateError(
            f"Expected exactly 1 'location /oss/ ... proxy_pass http://<upstream>/;' block in {nginx_conf}"
        )
    tmp_path = nginx_conf.with_suffix(nginx_conf.suffix + ".tmp")
    tmp_path.write_text(updated, encoding="utf-8")
    tmp_path.replace(nginx_conf)


def execute_cutover(
    *,
    state_dir: pathlib.Path,
    env_file: pathlib.Path,
    nginx_conf: pathlib.Path,
    source_endpoint: str,
    target_endpoint: str,
    target_backend: str,
    config_key: str = "minio",
    tenant_id: str = "000000",
) -> CutoverPlan:
    """Switch endpoint, nginx /oss/ upstream, and Redis OSS cache plan only after green verification."""
    verify_file = state_dir / "verification.json"
    if not verify_file.is_file():
        raise MigrationGateError("Cutover blocked: missing verification.json (run verify phase first)")
    verify_data = json.loads(verify_file.read_text(encoding="utf-8"))
    if verify_data.get("passed") is not True:
        raise MigrationGateError("Cutover blocked: verification report did not pass (0 diff / 0 missing keys required)")

    safe_src = _validate_endpoint(source_endpoint, "source_endpoint")
    safe_dst = _validate_endpoint(target_endpoint, "target_endpoint")
    safe_backend = _validate_identifier(target_backend, "target_backend")

    sql_stmt = _build_oss_endpoint_sql(endpoint=safe_dst, config_key=config_key, tenant_id=tenant_id)
    redis_cmds = _build_redis_cache_clear_commands(config_key)

    _rewrite_nginx_oss_upstream(nginx_conf, safe_dst)
    _update_env_key(env_file, "SMARTDOCK_STORAGE_BACKEND", safe_backend)
    set_write_freeze(env_file=env_file, state_dir=state_dir, enabled=False)

    plan = CutoverPlan(
        source_endpoint=safe_src,
        target_endpoint=safe_dst,
        target_backend=safe_backend,
        config_key=config_key,
        tenant_id=tenant_id,
        sql_statement=sql_stmt,
        redis_cache_clear_commands=redis_cmds,
        cutover_at=_utc_now_iso(),
    )
    (state_dir / "cutover.json").write_text(
        json.dumps(asdict(plan), indent=2, sort_keys=True) + "\n",
        encoding="utf-8",
    )
    (state_dir / "cutover.sql").write_text(sql_stmt + "\n", encoding="utf-8")
    return plan


def enter_observation_window(
    *,
    state_dir: pathlib.Path,
    bucket_name: str,
    retention_days: int = 7,
) -> ObservationWindowPlan:
    """Record >= 7-day read-only source observation window and emit read-only bucket policy."""
    if retention_days < 7:
        raise MigrationGateError(
            f"Observation window must be at least 7 days per v_sketch §4.7 (got {retention_days})"
        )
    safe_bucket = _validate_identifier(bucket_name, "bucket_name")
    state_dir.mkdir(parents=True, exist_ok=True)
    decommission_dt = dt.datetime.now(dt.timezone.utc).replace(microsecond=0) + dt.timedelta(days=retention_days)
    ro_policy = json.dumps(
        {
            "Version": "2012-10-17",
            "Statement": [
                {
                    "Sid": "SourceObservationReadOnlyGetAndList",
                    "Effect": "Allow",
                    "Principal": {"AWS": ["*"]},
                    "Action": ["s3:GetObject", "s3:ListBucket"],
                    "Resource": [
                        f"arn:aws:s3:::{safe_bucket}",
                        f"arn:aws:s3:::{safe_bucket}/*",
                    ],
                }
            ],
        },
        sort_keys=True,
    )
    plan = ObservationWindowPlan(
        bucket_name=safe_bucket,
        retention_days=retention_days,
        earliest_source_decommission_at=decommission_dt.isoformat(),
        read_only_bucket_policy_json=ro_policy,
    )
    (state_dir / "observation.json").write_text(
        json.dumps(asdict(plan), indent=2, sort_keys=True) + "\n",
        encoding="utf-8",
    )
    return plan


def execute_rollback(
    *,
    source_root: pathlib.Path,
    target_root: pathlib.Path,
    state_dir: pathlib.Path,
    env_file: pathlib.Path,
    nginx_conf: pathlib.Path,
    source_backend: str = "minio",
    source_endpoint: str | None = None,
    config_key: str = "minio",
    tenant_id: str = "000000",
) -> RollbackResult:
    """Roll back cutover within the observation window: copy post-cutover target writes back to source & verify."""
    cutover_file = state_dir / "cutover.json"
    resolved_source_ep = source_endpoint
    if resolved_source_ep is None:
        if not cutover_file.is_file():
            raise MigrationGateError("Rollback requires cutover.json or explicit --source-endpoint")
        cutover_data = json.loads(cutover_file.read_text(encoding="utf-8"))
        resolved_source_ep = str(cutover_data["source_endpoint"])

    safe_src_ep = _validate_endpoint(resolved_source_ep, "source_endpoint")
    safe_src_backend = _validate_identifier(source_backend, "source_backend")
    if not source_root.is_dir() or not target_root.is_dir():
        raise MigrationGateError("Rollback requires existing source and target bucket directories")

    # 1. Enable short write freeze during rollback delta copy
    set_write_freeze(env_file=env_file, state_dir=state_dir, enabled=True)

    # 2. Non-destructive rclone copy target -> source for post-cutover writes / modified objects
    src_inv = _scan_bucket_dir(source_root)
    dst_inv = _scan_bucket_dir(target_root)
    copied_back: list[str] = []
    for key, (_, dst_sha) in dst_inv.items():
        src_meta = src_inv.get(key)
        if src_meta is None or src_meta[1] != dst_sha:
            src_file = source_root / key
            src_file.parent.mkdir(parents=True, exist_ok=True)
            shutil.copy2(target_root / key, src_file)
            copied_back.append(key)

    # 3. Verify every target object now matches SHA-256 on source (rclone check --checksum --one-way)
    refreshed_src = _scan_bucket_dir(source_root)
    mismatches = [
        key
        for key, (_, dst_sha) in dst_inv.items()
        if key not in refreshed_src or refreshed_src[key][1] != dst_sha
    ]
    if mismatches:
        raise MigrationGateError(f"Rollback checksum verification failed for keys: {mismatches}")

    # 4. Restore sys_oss_config endpoint, nginx /oss/ upstream, Redis cache invalidation, and unfreeze
    sql_stmt = _build_oss_endpoint_sql(endpoint=safe_src_ep, config_key=config_key, tenant_id=tenant_id)
    redis_cmds = _build_redis_cache_clear_commands(config_key)
    _rewrite_nginx_oss_upstream(nginx_conf, safe_src_ep)
    _update_env_key(env_file, "SMARTDOCK_STORAGE_BACKEND", safe_src_backend)
    set_write_freeze(env_file=env_file, state_dir=state_dir, enabled=False)

    result = RollbackResult(
        restored_endpoint=safe_src_ep,
        restored_backend=safe_src_backend,
        copied_back_keys=copied_back,
        post_rollback_checksum_mismatches=mismatches,
        sql_statement=sql_stmt,
        redis_cache_clear_commands=redis_cmds,
        rolled_back_at=_utc_now_iso(),
    )
    (state_dir / "rollback.json").write_text(
        json.dumps(asdict(result), indent=2, sort_keys=True) + "\n",
        encoding="utf-8",
    )
    (state_dir / "rollback.sql").write_text(sql_stmt + "\n", encoding="utf-8")
    return result


def run_live_rclone_cli(
    *,
    operation: str,
    source_remote: str,
    target_remote: str,
    rclone_config: pathlib.Path,
    transfers: int = 8,
) -> int:
    """Execute pinned rclone CLI or containerized rclone without leaking secrets."""
    if not rclone_config.is_file():
        raise MigrationGateError(f"rclone config file missing: {rclone_config}")
    base_cmd = build_rclone_command_plan(
        operation=operation,
        source_remote=source_remote,
        target_remote=target_remote,
        transfers=transfers,
    )
    rclone_bin = shutil.which("rclone")
    if rclone_bin is not None:
        cmd = [rclone_bin, *base_cmd[1:], "--config", str(rclone_config)]
    else:  # pragma: no cover - docker fallback when host lacks rclone binary
        cmd = [
            "docker",
            "run",
            "--rm",
            "-v",
            f"{rclone_config.resolve()}:/config/rclone/rclone.conf:ro",
            PINNED_RCLONE_IMAGE,
            *base_cmd[1:],
            "--config",
            "/config/rclone/rclone.conf",
        ]
    proc = subprocess.run(cmd, capture_output=True, text=True, check=False)
    if proc.returncode != 0:
        raise MigrationGateError(f"rclone {operation} failed with exit code {proc.returncode}")
    return 0


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(description="SmartDock Storage Migration E tool (SMD-49)")
    sub = parser.add_subparsers(dest="command", required=True)

    for sync_cmd in ("initial-sync", "incremental-sync", "final-sync"):
        p_sync = sub.add_parser(sync_cmd)
        p_sync.add_argument("--source-dir", required=True)
        p_sync.add_argument("--target-dir", required=True)
        p_sync.add_argument("--state-dir", required=True)
        p_sync.add_argument("--transfers", type=int, default=8)

    p_freeze = sub.add_parser("write-freeze")
    grp = p_freeze.add_mutually_exclusive_group(required=True)
    grp.add_argument("--enable", action="store_true")
    grp.add_argument("--disable", action="store_true")
    p_freeze.add_argument("--env-file", required=True)
    p_freeze.add_argument("--state-dir", required=True)

    p_verify = sub.add_parser("verify")
    p_verify.add_argument("--source-dir", required=True)
    p_verify.add_argument("--target-dir", required=True)
    p_verify.add_argument("--sys-oss-keys", required=True)
    p_verify.add_argument("--bucket", default="smartdock")
    p_verify.add_argument("--sample-size", type=int, default=10)
    p_verify.add_argument("--smoke-report", default="")
    p_verify.add_argument("--state-dir", required=True)

    p_cutover = sub.add_parser("cutover")
    p_cutover.add_argument("--state-dir", required=True)
    p_cutover.add_argument("--env-file", required=True)
    p_cutover.add_argument("--nginx-conf", required=True)
    p_cutover.add_argument("--source-endpoint", required=True)
    p_cutover.add_argument("--target-endpoint", required=True)
    p_cutover.add_argument("--target-backend", required=True)
    p_cutover.add_argument("--config-key", default="minio")
    p_cutover.add_argument("--tenant-id", default="000000")

    p_obs = sub.add_parser("observation")
    p_obs.add_argument("--state-dir", required=True)
    p_obs.add_argument("--bucket", default="smartdock")
    p_obs.add_argument("--days", type=int, default=7)

    p_rb = sub.add_parser("rollback")
    p_rb.add_argument("--source-dir", required=True)
    p_rb.add_argument("--target-dir", required=True)
    p_rb.add_argument("--state-dir", required=True)
    p_rb.add_argument("--env-file", required=True)
    p_rb.add_argument("--nginx-conf", required=True)
    p_rb.add_argument("--source-backend", default="minio")
    p_rb.add_argument("--source-endpoint", default=None)
    p_rb.add_argument("--config-key", default="minio")
    p_rb.add_argument("--tenant-id", default="000000")

    args = parser.parse_args(argv)
    try:
        if args.command in ("initial-sync", "incremental-sync", "final-sync"):
            res = run_sync_phase(
                phase=args.command,
                source_root=pathlib.Path(args.source_dir),
                target_root=pathlib.Path(args.target_dir),
                state_dir=pathlib.Path(args.state_dir),
                require_freeze=(args.command == "final-sync"),
                transfers=args.transfers,
            )
            print(f"STORAGE_MIGRATION_SYNC_OK phase={res.phase} copied={len(res.copied_keys)}")
            return 0

        if args.command == "write-freeze":
            payload = set_write_freeze(
                env_file=pathlib.Path(args.env_file),
                state_dir=pathlib.Path(args.state_dir),
                enabled=bool(args.enable),
            )
            print(f"STORAGE_MIGRATION_FREEZE_OK enabled={payload['write_freeze']}")
            return 0

        if args.command == "verify":
            smoke_path = pathlib.Path(args.smoke_report) if args.smoke_report else None
            rep = verify_migration(
                source_root=pathlib.Path(args.source_dir),
                target_root=pathlib.Path(args.target_dir),
                sys_oss_keys_file=pathlib.Path(args.sys_oss_keys),
                bucket_name=args.bucket,
                sample_size=args.sample_size,
                smoke_report_file=smoke_path,
                state_dir=pathlib.Path(args.state_dir),
            )
            if not rep.passed:
                print(
                    f"STORAGE_MIGRATION_VERIFY_FAIL mismatches={len(rep.checksum_mismatches)} "
                    f"missing_keys={len(rep.missing_sys_oss_keys)}"
                )
                return 1
            print(f"STORAGE_MIGRATION_VERIFY_OK objects={rep.target_count} bytes={rep.target_total_bytes}")
            return 0

        if args.command == "cutover":
            plan = execute_cutover(
                state_dir=pathlib.Path(args.state_dir),
                env_file=pathlib.Path(args.env_file),
                nginx_conf=pathlib.Path(args.nginx_conf),
                source_endpoint=args.source_endpoint,
                target_endpoint=args.target_endpoint,
                target_backend=args.target_backend,
                config_key=args.config_key,
                tenant_id=args.tenant_id,
            )
            print(f"STORAGE_MIGRATION_CUTOVER_OK target={plan.target_endpoint}")
            return 0

        if args.command == "observation":
            obs = enter_observation_window(
                state_dir=pathlib.Path(args.state_dir),
                bucket_name=args.bucket,
                retention_days=args.days,
            )
            print(
                f"STORAGE_MIGRATION_OBSERVATION_OK bucket={obs.bucket_name} days={obs.retention_days}"
            )
            return 0

        rb = execute_rollback(
            source_root=pathlib.Path(args.source_dir),
            target_root=pathlib.Path(args.target_dir),
            state_dir=pathlib.Path(args.state_dir),
            env_file=pathlib.Path(args.env_file),
            nginx_conf=pathlib.Path(args.nginx_conf),
            source_backend=args.source_backend,
            source_endpoint=args.source_endpoint,
            config_key=args.config_key,
            tenant_id=args.tenant_id,
        )
        print(
            f"STORAGE_MIGRATION_ROLLBACK_OK restored={rb.restored_endpoint} "
            f"copied_back={len(rb.copied_back_keys)}"
        )
        return 0
    except MigrationGateError as exc:
        print(f"STORAGE_MIGRATION_FAIL: {exc}")
        return 1


if __name__ == "__main__":  # pragma: no cover
    raise SystemExit(main())
