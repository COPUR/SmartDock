#!/usr/bin/env python3
"""SmartDock v2.0.0-i18n tri-lingual CHANGELOG, version sync, and release bundle verifier (SMD-43).

Enforces:
1. Synchronized version `2.0.0-i18n` across root `VERSION`, `backend/pom.xml`,
   `backend/ruoyi-common/ruoyi-common-bom/pom.xml`, `backend/ruoyi-admin/src/main/resources/application.yml`
   (`smartdock.market.app-version`), `frontend/package.json`, and `deploy/scripts/package.sh`.
2. Root tri-lingual changelogs (`CHANGELOG.md` zh-CN, `CHANGELOG.en.md` en-US, `CHANGELOG.tr.md` tr-TR)
   documenting `[2.0.0-i18n]` / `v2.0.0-i18n` across all six required release pillars (multi-language support,
   security fixes, correctness guarantees, sandbox hardening, observability, and LTS/datastore stack upgrades),
   with cross-language links, zero untranslated CJK text in EN/TR, and links from root READMEs.
3. Tri-lingual release readiness runbooks under `docs/decisions/v2-0-0-i18n-release.{md,en.md,tr.md}`
   indexed in `docs/decisions/README.{md,en.md,tr.md}`, plus Apache-2.0 `LICENSE` / `NOTICE` integrity.
4. Deterministic, idempotent `--write-release-bundle` builder producing combined tri-lingual GitHub
   Release notes and `release-manifest.json` without pushing premature git tags before merge.
"""

from __future__ import annotations

import argparse
from dataclasses import dataclass
import hashlib
import json
import pathlib
import re
from typing import Any
import xml.etree.ElementTree as ET

import yaml

TARGET_VERSION = "2.0.0-i18n"
TARGET_TAG = f"v{TARGET_VERSION}"
CJK_RE = re.compile(r"[\u4e00-\u9fff]")

CHANGELOG_SPECS: tuple[tuple[str, str, str, tuple[tuple[str, re.Pattern[str]], ...]], ...] = (
    (
        "zh-CN",
        "CHANGELOG.md",
        "README.zh.md",
        (
            ("multi-language support", re.compile(r"zh-CN.*en-US.*tr-TR|多语言|三语", re.DOTALL)),
            ("security & supply-chain", re.compile(r"gitleaks|@sha256:|SMARTDOCK_JWT_SECRET")),
            ("correctness & idempotency", re.compile(r"HITL|event_uid|eventUid|幂等")),
            ("sandbox hardening", re.compile(r"OpenSandbox")),
            ("observability & CI gates", re.compile(r"traceId|85%")),
            ("LTS & datastore upgrades", re.compile(r"Java 21.*PostgreSQL 18.*Redis 8", re.DOTALL)),
        ),
    ),
    (
        "en-US",
        "CHANGELOG.en.md",
        "README.en.md",
        (
            ("multi-language support", re.compile(r"zh-CN.*en-US.*tr-TR", re.DOTALL)),
            ("security & supply-chain", re.compile(r"gitleaks|@sha256:|SMARTDOCK_JWT_SECRET")),
            ("correctness & idempotency", re.compile(r"HITL|event_uid|eventUid|idempot", re.IGNORECASE)),
            ("sandbox hardening", re.compile(r"OpenSandbox")),
            ("observability & CI gates", re.compile(r"traceId|85%")),
            ("LTS & datastore upgrades", re.compile(r"Java 21.*PostgreSQL 18.*Redis 8", re.DOTALL)),
        ),
    ),
    (
        "tr-TR",
        "CHANGELOG.tr.md",
        "README.md",
        (
            ("multi-language support", re.compile(r"zh-CN.*en-US.*tr-TR", re.DOTALL)),
            ("security & supply-chain", re.compile(r"gitleaks|@sha256:|SMARTDOCK_JWT_SECRET")),
            ("correctness & idempotency", re.compile(r"HITL|event_uid|eventUid|[Ee]şkuvvet")),
            ("sandbox hardening", re.compile(r"OpenSandbox")),
            ("observability & CI gates", re.compile(r"traceId|85%")),
            ("LTS & datastore upgrades", re.compile(r"Java 21.*PostgreSQL 18.*Redis 8", re.DOTALL)),
        ),
    ),
)

DECISION_RUNBOOKS: tuple[tuple[str, str], ...] = (
    ("docs/decisions/v2-0-0-i18n-release.md", "docs/decisions/README.md"),
    ("docs/decisions/v2-0-0-i18n-release.en.md", "docs/decisions/README.en.md"),
    ("docs/decisions/v2-0-0-i18n-release.tr.md", "docs/decisions/README.tr.md"),
)


@dataclass(frozen=True)
class ReleaseReadinessReport:
    version: str
    tag: str
    changelogs_checked: list[str]
    errors: list[str]


@dataclass(frozen=True)
class ReleaseBundleResult:
    notes_path: str
    manifest_path: str
    release_notes_sha256: str
    changed: bool


def _sha256_bytes(data: bytes) -> str:
    return hashlib.sha256(data).hexdigest()


def _read_pom_revision(pom_path: pathlib.Path) -> tuple[str | None, str | None]:
    if not pom_path.is_file():
        return None, f"{pom_path.name}: file not found"
    try:
        root = ET.fromstring(pom_path.read_text(encoding="utf-8"))
    except ET.ParseError as exc:
        return None, f"{pom_path.as_posix()}: invalid XML ({exc})"
    for elem in root.iter():
        tag = elem.tag.rsplit("}", 1)[-1]
        if tag == "revision" and elem.text:
            return elem.text.strip(), None
    return None, f"{pom_path.as_posix()}: missing <revision> property"


def _check_versions(repo_root: pathlib.Path) -> list[str]:
    errors: list[str] = []

    version_file = repo_root / "VERSION"
    if not version_file.is_file():
        errors.append("VERSION: file not found at repository root")
    else:
        ver_val = version_file.read_text(encoding="utf-8").strip()
        if ver_val != TARGET_VERSION:
            errors.append(f"VERSION: expected {TARGET_VERSION!r}, got {ver_val!r}")

    for rel_pom in ("backend/pom.xml", "backend/ruoyi-common/ruoyi-common-bom/pom.xml"):
        rev, err = _read_pom_revision(repo_root / rel_pom)
        if err:
            errors.append(err)
        elif rev != TARGET_VERSION:
            errors.append(f"{rel_pom}: expected <revision>{TARGET_VERSION}</revision>, got {rev!r}")

    app_yml = repo_root / "backend" / "ruoyi-admin" / "src" / "main" / "resources" / "application.yml"
    if not app_yml.is_file():
        errors.append("backend/ruoyi-admin/src/main/resources/application.yml: file not found")
    else:
        filtered_yml = re.sub(r"@([A-Za-z0-9_.-]+)@", r'"@\1@"', app_yml.read_text(encoding="utf-8"))
        try:
            raw_docs = list(yaml.safe_load_all(filtered_yml))
            docs = [d for d in raw_docs if isinstance(d, dict)]
            if not docs:
                errors.append("application.yml: expected at least one YAML mapping document")
        except yaml.YAMLError as exc:
            errors.append(f"application.yml: invalid YAML ({exc})")
            docs = []
        if docs:
            app_ver = None
            for d in docs:
                cand = ((d.get("smartdock") or {}).get("market") or {}).get("app-version")
                if cand is not None:
                    app_ver = cand
                    break
            if str(app_ver or "").strip() != TARGET_VERSION:
                errors.append(
                    f"application.yml: expected smartdock.market.app-version={TARGET_VERSION!r}, got {app_ver!r}"
                )

    pkg_json = repo_root / "frontend" / "package.json"
    if not pkg_json.is_file():
        errors.append("frontend/package.json: file not found")
    else:
        data = json.loads(pkg_json.read_text(encoding="utf-8"))
        fe_ver = str(data.get("version") or "").strip()
        if fe_ver != TARGET_VERSION:
            errors.append(f"frontend/package.json: expected version {TARGET_VERSION!r}, got {fe_ver!r}")

    pkg_sh = repo_root / "deploy" / "scripts" / "package.sh"
    if not pkg_sh.is_file() or "$ROOT/VERSION" not in pkg_sh.read_text(encoding="utf-8"):
        errors.append("deploy/scripts/package.sh: must derive default TAG from $ROOT/VERSION")

    return errors


def _check_changelogs_and_docs(repo_root: pathlib.Path) -> tuple[list[str], list[str]]:
    checked: list[str] = []
    errors: list[str] = []

    for locale, cl_name, readme_name, pillars in CHANGELOG_SPECS:
        cl_path = repo_root / cl_name
        if not cl_path.is_file():
            errors.append(f"{cl_name}: missing {locale} changelog")
            continue
        checked.append(cl_name)
        text = cl_path.read_text(encoding="utf-8")

        if f"[{TARGET_VERSION}]" not in text or TARGET_TAG not in text:
            errors.append(f"{cl_name}: missing [{TARGET_VERSION}] / {TARGET_TAG} heading")

        for other in ("CHANGELOG.md", "CHANGELOG.en.md", "CHANGELOG.tr.md"):
            if other != cl_name and other not in text:
                errors.append(f"{cl_name}: missing cross-language link to {other}")

        for label, pat in pillars:
            if not pat.search(text):
                errors.append(f"{cl_name}: missing required release pillar ({label})")

        if locale in ("en-US", "tr-TR"):
            scrubbed = text.replace("中文", "")
            if CJK_RE.search(scrubbed):
                errors.append(f"{cl_name}: untranslated CJK characters detected in {locale} changelog")

        readme_path = repo_root / readme_name
        if not readme_path.is_file() or cl_name not in readme_path.read_text(encoding="utf-8"):
            errors.append(f"{readme_name}: must link to localized {cl_name}")

    for runbook_rel, index_rel in DECISION_RUNBOOKS:
        rb_path = repo_root / runbook_rel
        idx_path = repo_root / index_rel
        if not rb_path.is_file():
            errors.append(f"{runbook_rel}: missing release runbook")
        else:
            rb_text = rb_path.read_text(encoding="utf-8")
            for token in (TARGET_TAG, "git tag -a", "--verify-tag"):
                if token not in rb_text:
                    errors.append(f"{runbook_rel}: missing required release instruction {token!r}")
        if not idx_path.is_file() or pathlib.Path(runbook_rel).name not in idx_path.read_text(encoding="utf-8"):
            errors.append(f"{index_rel}: missing index link to {pathlib.Path(runbook_rel).name}")

    lic = repo_root / "LICENSE"
    notice = repo_root / "NOTICE"
    if not lic.is_file() or not lic.read_text(encoding="utf-8").strip():
        errors.append("LICENSE: missing or empty")
    if not notice.is_file() or "SmartDock" not in notice.read_text(encoding="utf-8"):
        errors.append("NOTICE: missing or incomplete attribution")

    return checked, errors


def verify_release(repo_root: pathlib.Path) -> ReleaseReadinessReport:
    root = repo_root.resolve()
    ver_errors = _check_versions(root)
    checked, doc_errors = _check_changelogs_and_docs(root)
    return ReleaseReadinessReport(
        version=TARGET_VERSION,
        tag=TARGET_TAG,
        changelogs_checked=checked,
        errors=ver_errors + doc_errors,
    )


def _write_if_changed(path: pathlib.Path, content: bytes) -> bool:
    if path.is_file() and path.read_bytes() == content:
        return False
    path.parent.mkdir(parents=True, exist_ok=True)
    path.write_bytes(content)
    return True


def prepare_release_bundle(repo_root: pathlib.Path, output_dir: pathlib.Path) -> ReleaseBundleResult:
    """Assemble deterministic tri-lingual GitHub Release notes + SHA-256 manifest idempotently."""
    root = repo_root.resolve()
    report = verify_release(root)
    if report.errors:
        raise ValueError(
            f"Cannot prepare {TARGET_VERSION} release bundle; {len(report.errors)} check(s) failed: "
            + "; ".join(report.errors)
        )

    changelog_digests: dict[str, str] = {}
    sections: list[str] = [
        f"# SmartDock `{TARGET_TAG}` — Tri-Lingual Release Notes (`tr-TR` / `en-US` / `zh-CN`)",
        "",
    ]
    for locale, cl_name in (
        ("tr-TR", "CHANGELOG.tr.md"),
        ("en-US", "CHANGELOG.en.md"),
        ("zh-CN", "CHANGELOG.md"),
    ):
        raw = (root / cl_name).read_bytes()
        changelog_digests[locale] = _sha256_bytes(raw)
        body_lines = [
            ln
            for ln in raw.decode("utf-8").splitlines()
            if "CHANGELOG." not in ln
        ]
        sections.extend([f"---", "", f"<!-- locale: {locale} -->", *body_lines, ""])

    notes_bytes = ("\n".join(sections).rstrip() + "\n").encode("utf-8")
    notes_sha = _sha256_bytes(notes_bytes)
    notes_filename = f"RELEASE_NOTES_{TARGET_TAG}.md"

    manifest_obj: dict[str, Any] = {
        "schema_version": 1,
        "product": "SmartDock",
        "version": TARGET_VERSION,
        "tag": TARGET_TAG,
        "target_branch": "master",
        "changelog_sha256": changelog_digests,
        "release_notes_file": notes_filename,
        "release_notes_sha256": notes_sha,
        "git_tag_command": f'git tag -a {TARGET_TAG} -m "SmartDock {TARGET_TAG}"',
        "gh_release_command": (
            f'gh release create {TARGET_TAG} --verify-tag --title "SmartDock {TARGET_TAG}" '
            f"--notes-file {notes_filename}"
        ),
    }
    manifest_bytes = (json.dumps(manifest_obj, indent=2, sort_keys=True) + "\n").encode("utf-8")

    notes_path = output_dir / notes_filename
    manifest_path = output_dir / "release-manifest.json"
    c1 = _write_if_changed(notes_path, notes_bytes)
    c2 = _write_if_changed(manifest_path, manifest_bytes)
    return ReleaseBundleResult(
        notes_path=str(notes_path),
        manifest_path=str(manifest_path),
        release_notes_sha256=notes_sha,
        changed=c1 or c2,
    )


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(description="Verify SmartDock v2.0.0-i18n release readiness and bundle")
    parser.add_argument("--repo-root", default=str(pathlib.Path(__file__).resolve().parents[1]))
    parser.add_argument("--write-release-bundle", default="", help="Optional output directory for GitHub Release bundle")
    args = parser.parse_args(argv)

    root = pathlib.Path(args.repo_root).resolve()
    report = verify_release(root)
    if report.errors:
        print(f"FAIL ({len(report.errors)} issue(s)):")
        for err in report.errors:
            print(f" - {err}")
        return 1

    if args.write_release_bundle.strip():
        res = prepare_release_bundle(root, pathlib.Path(args.write_release_bundle).resolve())
        print(
            f"PASS: SmartDock {report.tag} verified and release bundle prepared at "
            f"{res.notes_path} (sha256={res.release_notes_sha256[:12]}..., changed={res.changed})."
        )
        return 0

    print(
        f"PASS: SmartDock {report.tag} tri-lingual CHANGELOGs ({', '.join(report.changelogs_checked)}), "
        f"stack version ({report.version}), and release runbooks verified."
    )
    return 0


if __name__ == "__main__":  # pragma: no cover
    raise SystemExit(main())
