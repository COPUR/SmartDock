#!/usr/bin/env python3
"""Supply-chain container digest policy verifier for SmartDock (SMD-24 / UC-SMD-03 / SMD-F09).

Enforces immutable @sha256:<64-hex> image digests across all Dockerfiles and
Docker Compose manifests in the repository, plus optional Trivy configuration scanning.
"""

from __future__ import annotations

import argparse
from dataclasses import dataclass
import pathlib
import re
import shutil
import subprocess
import sys
from typing import Any

import yaml

SHA256_REF_RE = re.compile(r"^[^\s@]+@sha256:[0-9a-f]{64}$")
FROM_RE = re.compile(
    r"^\s*FROM\s+(?:--[A-Za-z0-9_-]+=[^\s]+\s+)*([^\s#]+)(?:\s+AS\s+([A-Za-z0-9._-]+))?\s*$",
    re.IGNORECASE,
)
ARG_RE = re.compile(r"^\s*ARG\s+([A-Za-z_][A-Za-z0-9_]*)(?:=(.*))?\s*$", re.IGNORECASE)
ENV_SUBST_RE = re.compile(r"^\$\{([A-Za-z_][A-Za-z0-9_]*)(?::-([^}]*))?\}$")
SIMPLE_VAR_RE = re.compile(r"^\$([A-Za-z_][A-Za-z0-9_]*)$")
EXCLUDED_DIRS = frozenset({".git", "node_modules", "target", "dist", ".workshop", ".venv"})


class _ComposeYamlLoader(yaml.SafeLoader):
    """YAML SafeLoader accepting Docker Compose override tags such as !reset and !override."""


def _passthrough_compose_tag(loader: yaml.SafeLoader, node: yaml.Node) -> Any:
    if isinstance(node, yaml.SequenceNode):
        return loader.construct_sequence(node)
    if isinstance(node, yaml.MappingNode):
        return loader.construct_mapping(node)
    return loader.construct_scalar(node)  # type: ignore[arg-type]


for _tag in ("!reset", "!override"):
    _ComposeYamlLoader.add_constructor(_tag, _passthrough_compose_tag)


@dataclass(frozen=True)
class RepoDigestReport:
    dockerfiles_checked: list[str]
    compose_files_checked: list[str]
    errors: list[str]


def is_valid_pinned_image(image_ref: str) -> bool:
    """Return True iff image_ref ends with an immutable @sha256:<64 lowercase hex> digest."""
    ref = image_ref.strip().strip("\"'")
    return bool(SHA256_REF_RE.match(ref))


def _resolve_env_or_arg(expr: str, scope: dict[str, str | None] | None = None) -> tuple[str | None, str | None]:
    """Resolve ${VAR:-default} or ${VAR} against an optional ARG scope. Returns (resolved, error_reason)."""
    cleaned = expr.strip().strip("\"'")
    m = ENV_SUBST_RE.match(cleaned)
    if m:
        var_name, default_val = m.group(1), m.group(2)
        if scope is not None and var_name in scope and scope[var_name]:
            return scope[var_name], None
        if default_val is not None and default_val.strip():
            return default_val.strip(), None
        return None, f"variable ${{{var_name}}} has no pinned default value"
    m_simple = SIMPLE_VAR_RE.match(cleaned)
    if m_simple:
        var_name = m_simple.group(1)
        if scope is not None and scope.get(var_name):
            return scope[var_name], None
        return None, f"variable ${var_name} has no pinned default value"
    return cleaned, None


def check_dockerfile(dockerfile_path: pathlib.Path, *, repo_root: pathlib.Path) -> list[str]:
    """Validate that every FROM instruction in a Dockerfile resolves to scratch, a prior stage, or @sha256:<64hex>."""
    rel = dockerfile_path.resolve().relative_to(repo_root.resolve()).as_posix()
    errors: list[str] = []
    global_args: dict[str, str | None] = {}
    current_args: dict[str, str | None] = {}
    seen_first_from = False
    stages: set[str] = set()

    for lineno, raw_line in enumerate(dockerfile_path.read_text(encoding="utf-8").splitlines(), start=1):
        stripped = raw_line.strip()
        if not stripped or stripped.startswith("#"):
            continue
        arg_m = ARG_RE.match(stripped)
        if arg_m:
            name = arg_m.group(1)
            val = arg_m.group(2).strip().strip("\"'") if arg_m.group(2) is not None else None
            if not seen_first_from:
                global_args[name] = val
            current_args[name] = val if val is not None else global_args.get(name)
            continue

        from_m = FROM_RE.match(stripped)
        if not from_m:
            continue
        seen_first_from = True
        raw_ref, stage_alias = from_m.group(1), from_m.group(2)
        lookup_scope = {**global_args, **current_args}
        resolved, err = _resolve_env_or_arg(raw_ref, lookup_scope)
        if err is not None or resolved is None:
            errors.append(f"{rel}:{lineno}: FROM {raw_ref} ({err or 'unresolved'})")
        elif resolved.lower() != "scratch" and resolved not in stages and not is_valid_pinned_image(resolved):
            errors.append(f"{rel}:{lineno}: unpinned base image '{resolved}' (expected <tag>@sha256:<64-hex>)")

        current_args = {}
        if stage_alias:
            stages.add(stage_alias)

    return errors


def _resolve_build_dockerfile(compose_dir: pathlib.Path, build_cfg: Any) -> pathlib.Path | None:
    if isinstance(build_cfg, str):
        return (compose_dir / build_cfg / "Dockerfile").resolve()
    if isinstance(build_cfg, dict):
        ctx = str(build_cfg.get("context") or ".")
        df = str(build_cfg.get("dockerfile") or "Dockerfile")
        candidate = (compose_dir / ctx / df).resolve()
        if candidate.is_file():
            return candidate
        return (compose_dir / df).resolve()
    return None


def check_compose_file(compose_path: pathlib.Path, *, repo_root: pathlib.Path) -> list[str]:
    """Validate that every external image and BASE_IMAGE build arg in a Compose file is SHA-256 pinned."""
    rel = compose_path.resolve().relative_to(repo_root.resolve()).as_posix()
    raw = compose_path.read_text(encoding="utf-8")
    try:
        doc = yaml.load(raw, Loader=_ComposeYamlLoader)
    except yaml.YAMLError as exc:
        return [f"{rel}: invalid YAML ({exc})"]
    if not isinstance(doc, dict):
        return []

    services = doc.get("services")
    if not isinstance(services, dict):
        return []

    errors: list[str] = []
    compose_dir = compose_path.resolve().parent

    for svc_name, svc in services.items():
        if not isinstance(svc, dict):
            continue
        has_build = "build" in svc
        build_cfg = svc.get("build")

        if has_build:
            df_path = _resolve_build_dockerfile(compose_dir, build_cfg)
            if df_path is None or not df_path.is_file():
                errors.append(f"{rel}: service '{svc_name}' build Dockerfile not found ({build_cfg!r})")
            if isinstance(build_cfg, dict) and isinstance(build_cfg.get("args"), dict):
                for arg_key, arg_val in build_cfg["args"].items():
                    if "BASE_IMAGE" in str(arg_key).upper() and arg_val is not None:
                        resolved, err = _resolve_env_or_arg(str(arg_val))
                        if err is not None or resolved is None or not is_valid_pinned_image(resolved):
                            errors.append(
                                f"{rel}: service '{svc_name}' build.args.{arg_key} unpinned '{arg_val}' "
                                f"({err or 'expected @sha256:<64-hex>'})"
                            )
            continue

        if "image" not in svc:
            continue
        raw_img = str(svc.get("image") or "").strip()
        resolved, err = _resolve_env_or_arg(raw_img)
        if err is not None or resolved is None or not is_valid_pinned_image(resolved):
            errors.append(
                f"{rel}: service '{svc_name}' unpinned image '{raw_img}' "
                f"({err or 'expected <tag>@sha256:<64-hex>'})"
            )

    return errors


def discover_container_files(repo_root: pathlib.Path) -> tuple[list[pathlib.Path], list[pathlib.Path]]:
    root = repo_root.resolve()
    dockerfiles: list[pathlib.Path] = []
    compose_files: list[pathlib.Path] = []

    for path in sorted(root.rglob("*")):
        if not path.is_file():
            continue
        rel_parts = path.relative_to(root).parts
        if any(part in EXCLUDED_DIRS for part in rel_parts):
            continue
        name_l = path.name.lower()
        rel_posix = path.relative_to(root).as_posix()
        if name_l == "dockerfile" or name_l.endswith(".dockerfile"):
            dockerfiles.append(path)
        elif ("compose" in name_l and name_l.endswith((".yml", ".yaml"))) or rel_posix.endswith(
            "script/docker/database.yml"
        ):
            compose_files.append(path)

    return dockerfiles, compose_files


def scan_repository(repo_root: pathlib.Path) -> RepoDigestReport:
    root = repo_root.resolve()
    dockerfiles, compose_files = discover_container_files(root)
    errors: list[str] = []
    for df in dockerfiles:
        errors.extend(check_dockerfile(df, repo_root=root))
    for cf in compose_files:
        errors.extend(check_compose_file(cf, repo_root=root))
    return RepoDigestReport(
        dockerfiles_checked=[p.relative_to(root).as_posix() for p in dockerfiles],
        compose_files_checked=[p.relative_to(root).as_posix() for p in compose_files],
        errors=errors,
    )


def run_trivy_config_check(repo_root: pathlib.Path) -> list[str]:
    """Run Trivy CRITICAL Dockerfile/config check when trivy CLI is installed."""
    trivy_bin = shutil.which("trivy")
    if trivy_bin is None:
        return []
    cmd = [
        trivy_bin,
        "config",
        str(repo_root.resolve()),
        "--severity",
        "CRITICAL",
        "--exit-code",
        "1",
        "--skip-check-update",
        "--skip-version-check",
    ]
    proc = subprocess.run(cmd, capture_output=True, text=True, check=False)
    if proc.returncode != 0:
        tail = (proc.stderr or proc.stdout).strip().splitlines()[-3:]
        return [f"trivy config failed (exit {proc.returncode}): {' | '.join(tail)}"]
    return []


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(description="Verify immutable SHA-256 digests across Dockerfiles & Compose files")
    parser.add_argument("--repo-root", default=str(pathlib.Path(__file__).resolve().parents[1]))
    parser.add_argument("--trivy", action="store_true", help="Also run Trivy CRITICAL config scan if installed")
    args = parser.parse_args(argv)

    root = pathlib.Path(args.repo_root).resolve()
    report = scan_repository(root)
    errors = list(report.errors)
    if args.trivy:
        errors.extend(run_trivy_config_check(root))

    if errors:
        print(f"CONTAINER_DIGEST_FAIL ({len(errors)} violation(s)):")
        for err in errors:
            print(f" - {err}")
        return 1

    print(
        f"CONTAINER_DIGEST_OK: verified {len(report.dockerfiles_checked)} Dockerfile(s) "
        f"and {len(report.compose_files_checked)} Compose manifest(s) pinned to @sha256 digests."
    )
    return 0


if __name__ == "__main__":  # pragma: no cover
    raise SystemExit(main())
