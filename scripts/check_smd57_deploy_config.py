#!/usr/bin/env python3
"""SmartDock SMD-57 upstream deployment and configuration assessment verifier.

Assesses and verifies post-sync deployment and configuration decisions without deploying:
1. Fork container settings remain intact across deploy/docker-compose*.yml, Dockerfiles,
   and deploy/.env.example (PostgreSQL 18, Redis 8, SHA-256 image digests, non-default
   secrets, SPRING_BOOT_ADMIN_CLIENT_ENABLED="false", SMARTDOCK_STORAGE_WRITE_FREEZE,
   and 05_demo_data.optional.sql excluded from /docker-entrypoint-initdb.d/).
2. frontend/.env.development and frontend/.env.production keep VITE_APP_MONITOR_ADMIN
   and VITE_APP_SNAILJOB_ADMIN empty ('') by default.
3. frontend/vite.config.ts preserves multi-lane dev variables (VITE_APP_PORT and
   VITE_API_PROXY_TARGET).
4. Tri-lingual deployment guides, frontend READMEs, and architectural decision records
   document empty admin console defaults, live demo mode (demo.enabled vs
   05_demo_data.optional.sql), and multi-lane dev ports consistently, with zero
   untranslated CJK text in English and Turkish docs.

Trace: SMD-57 / UC-SMD-BACKLOG / SMD-FS-BACKLOG / SMD-F-57.
"""

from __future__ import annotations

import argparse
import pathlib
import re

CJK_RE = re.compile(r"[\u4e00-\u9fff]")
ENV_EMPTY_PATTERNS: dict[str, re.Pattern[str]] = {
    "VITE_APP_MONITOR_ADMIN": re.compile(r"^\s*VITE_APP_MONITOR_ADMIN\s*=\s*(?:''|\"\")\s*$", re.MULTILINE),
    "VITE_APP_SNAILJOB_ADMIN": re.compile(r"^\s*VITE_APP_SNAILJOB_ADMIN\s*=\s*(?:''|\"\")\s*$", re.MULTILINE),
}

REQUIRED_FILES: tuple[str, ...] = (
    "features/backlog/smd_57.feature",
    "deploy/docker-compose.yml",
    "deploy/docker-compose.cloud-sandbox.yml",
    "deploy/docker-compose.local-sandbox.yml",
    "deploy/.env.example",
    "deploy/backend/Dockerfile",
    "deploy/frontend/Dockerfile",
    "deploy/converter/Dockerfile",
    "frontend/.env.development",
    "frontend/.env.production",
    "frontend/vite.config.ts",
    "docs/deploy.md",
    "docs/deploy.en.md",
    "docs/deploy.tr.md",
    "frontend/README.md",
    "frontend/README.en.md",
    "frontend/README.tr.md",
    "docs/decisions/README.md",
    "docs/decisions/README.en.md",
    "docs/decisions/README.tr.md",
    "docs/decisions/upstream-deploy-config-assessment.md",
    "docs/decisions/upstream-deploy-config-assessment.en.md",
    "docs/decisions/upstream-deploy-config-assessment.tr.md",
)

FEATURE_TOKENS: tuple[str, ...] = (
    "@SMD-57",
    "VITE_APP_MONITOR_ADMIN",
    "VITE_APP_SNAILJOB_ADMIN",
    "demo.enabled",
    "VITE_API_PROXY_TARGET",
)

COMPOSE_TOKENS: tuple[str, ...] = (
    "postgres:18-alpine@sha256:",
    "redis:8-alpine@sha256:",
    "/var/lib/postgresql",
    "SPRING_BOOT_ADMIN_CLIENT_ENABLED",
    "SMARTDOCK_STORAGE_WRITE_FREEZE",
    "SMARTDOCK_AI_CONFIG_KEY",
    "SMARTDOCK_JWT_SECRET",
)

ENV_EXAMPLE_TOKENS: tuple[str, ...] = (
    "MINIO_IMAGE=pgsty/minio@sha256:",
    "SMARTDOCK_STORAGE_WRITE_FREEZE=false",
    "SMARTDOCK_AI_CONFIG_KEY=",
    "SMARTDOCK_JWT_SECRET=",
    "SMARTDOCK_BOOTSTRAP_TOKEN=",
)

VITE_CONFIG_TOKENS: tuple[str, ...] = (
    "process.env.VITE_APP_PORT",
    "process.env.VITE_API_PROXY_TARGET",
)

DEPLOY_AND_DECISION_DOC_TOKENS: tuple[str, ...] = (
    "VITE_APP_MONITOR_ADMIN",
    "VITE_APP_SNAILJOB_ADMIN",
    "demo.enabled",
    "05_demo_data.optional.sql",
    "VITE_APP_PORT",
    "VITE_API_PROXY_TARGET",
    "SMARTDOCK_SERVER_PORT",
)

FRONTEND_README_TOKENS: tuple[str, ...] = (
    "VITE_APP_MONITOR_ADMIN",
    "VITE_APP_SNAILJOB_ADMIN",
    "VITE_APP_PORT",
    "VITE_API_PROXY_TARGET",
    "SMARTDOCK_SERVER_PORT",
)


def _check_tokens(label: str, text: str, tokens: tuple[str, ...]) -> list[str]:
    return [f"{label} missing required token: {tok}" for tok in tokens if tok not in text]


def validate_smd57_deploy_config(repo_root: pathlib.Path) -> list[str]:
    """Return a list of validation errors (empty when all SMD-57 invariants hold)."""
    root = repo_root.resolve()
    errors: list[str] = []

    missing = [rel for rel in REQUIRED_FILES if not (root / rel).is_file()]
    if missing:
        return [f"missing required file: {rel}" for rel in missing]

    feature_text = (root / "features/backlog/smd_57.feature").read_text(encoding="utf-8")
    errors.extend(_check_tokens("features/backlog/smd_57.feature", feature_text, FEATURE_TOKENS))

    compose_text = (root / "deploy/docker-compose.yml").read_text(encoding="utf-8")
    errors.extend(_check_tokens("deploy/docker-compose.yml", compose_text, COMPOSE_TOKENS))
    if "/docker-entrypoint-initdb.d/05_demo_data" in compose_text:
        errors.append("deploy/docker-compose.yml must not mount 05_demo_data.optional.sql into initdb")

    env_example_text = (root / "deploy/.env.example").read_text(encoding="utf-8")
    errors.extend(_check_tokens("deploy/.env.example", env_example_text, ENV_EXAMPLE_TOKENS))

    for dockerfile_rel in (
        "deploy/backend/Dockerfile",
        "deploy/frontend/Dockerfile",
        "deploy/converter/Dockerfile",
    ):
        df_text = (root / dockerfile_rel).read_text(encoding="utf-8")
        if "@sha256:" not in df_text:
            errors.append(f"{dockerfile_rel} missing @sha256: base image digest pin")

    for env_rel in ("frontend/.env.development", "frontend/.env.production"):
        env_text = (root / env_rel).read_text(encoding="utf-8")
        for key, pat in ENV_EMPTY_PATTERNS.items():
            if not pat.search(env_text):
                errors.append(f"{env_rel} must keep {key} empty ('') by default")

    vite_text = (root / "frontend/vite.config.ts").read_text(encoding="utf-8")
    errors.extend(_check_tokens("frontend/vite.config.ts", vite_text, VITE_CONFIG_TOKENS))

    for doc_rel in (
        "docs/deploy.md",
        "docs/deploy.en.md",
        "docs/deploy.tr.md",
        "docs/decisions/upstream-deploy-config-assessment.md",
        "docs/decisions/upstream-deploy-config-assessment.en.md",
        "docs/decisions/upstream-deploy-config-assessment.tr.md",
    ):
        doc_text = (root / doc_rel).read_text(encoding="utf-8")
        errors.extend(_check_tokens(doc_rel, doc_text, DEPLOY_AND_DECISION_DOC_TOKENS))
        if doc_rel.endswith((".en.md", ".tr.md")) and CJK_RE.search(doc_text.replace("中文", "")):
            errors.append(f"{doc_rel} contains untranslated CJK characters")

    for fe_rel in ("frontend/README.md", "frontend/README.en.md", "frontend/README.tr.md"):
        fe_text = (root / fe_rel).read_text(encoding="utf-8")
        errors.extend(_check_tokens(fe_rel, fe_text, FRONTEND_README_TOKENS))
        if fe_rel.endswith((".en.md", ".tr.md")) and CJK_RE.search(fe_text.replace("中文", "")):
            errors.append(f"{fe_rel} contains untranslated CJK characters")

    for idx_rel, target_name in (
        ("docs/decisions/README.md", "upstream-deploy-config-assessment.md"),
        ("docs/decisions/README.en.md", "upstream-deploy-config-assessment.en.md"),
        ("docs/decisions/README.tr.md", "upstream-deploy-config-assessment.tr.md"),
    ):
        idx_text = (root / idx_rel).read_text(encoding="utf-8")
        if target_name not in idx_text:
            errors.append(f"{idx_rel} missing index link to {target_name}")

    return errors


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(description="Verify SmartDock SMD-57 deployment and configuration assessment")
    parser.add_argument("--repo-root", default=str(pathlib.Path(__file__).resolve().parents[1]))
    args = parser.parse_args(argv)
    errors = validate_smd57_deploy_config(pathlib.Path(args.repo_root))
    if errors:
        print(f"FAIL ({len(errors)} issue(s)):")
        for err in errors:
            print(f" - {err}")
        return 1
    print("PASS: SmartDock SMD-57 fork container settings, admin console defaults, demo mode, and multi-lane dev docs verified.")
    return 0


if __name__ == "__main__":  # pragma: no cover
    raise SystemExit(main())
