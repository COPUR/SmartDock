#!/usr/bin/env python3
"""Epic E7 Feature-Gated Platform & Dependency Upgrades CI verifier (SMD-7 / SMD-34).

Enforces:
1. Tri-lingual Epic E7 governance & RuoYi-Vue-Plus 6.x exclusion no-adoption ADR under
   docs/decisions/e7-platform-upgrade-roadmap.{md,en.md,tr.md} and links in
   docs/decisions/README.{md,en.md,tr.md}.
2. Declarative manifest docs/decisions/e7-upgrade-gates.yml defining the ordered core
   chain (SMD-34 -> SMD-35 Java 25 LTS -> SMD-36 Spring Boot 4.2 -> SMD-37 Spring AI 2.1.1)
   and independent tracks (SMD-38 PostgreSQL 18, SMD-39 Redis 8, SMD-40 Vite 8) with strict
   prerequisite ordering (no downstream core card completed while upstream is incomplete).
3. Completed tracks carry existing tri-lingual adoption records and executable verifier scripts.
4. Multi-tenancy preservation invariant: backend/pom.xml must NOT adopt RuoYi-Vue-Plus 6.x
   and TenantHelper.java must remain intact.
5. Live version sequencing guard against backend/pom.xml and frontend/package.json:
   Spring Boot 4.x requires Java >= 25; Spring AI 2.x requires Spring Boot >= 4.0.
"""

from __future__ import annotations

import argparse
from dataclasses import dataclass
import json
import pathlib
import re
from typing import Any
import xml.etree.ElementTree as ET

import yaml

MANIFEST_REL = "docs/decisions/e7-upgrade-gates.yml"
TENANT_HELPER_REL = (
    "backend/ruoyi-common/ruoyi-common-tenant/src/main/java/"
    "org/dromara/common/tenant/helper/TenantHelper.java"
)

EXPECTED_CORE_CHAIN = ["SMD-34", "SMD-35", "SMD-36", "SMD-37"]
EXPECTED_INDEPENDENT = ["SMD-38", "SMD-39", "SMD-40"]
ALLOWED_STATUSES = {"planned", "in_progress", "completed", "no_adoption"}

ROADMAP_DOCS: tuple[tuple[str, str], ...] = (
    ("docs/decisions/e7-platform-upgrade-roadmap.md", "docs/decisions/README.md"),
    ("docs/decisions/e7-platform-upgrade-roadmap.en.md", "docs/decisions/README.en.md"),
    ("docs/decisions/e7-platform-upgrade-roadmap.tr.md", "docs/decisions/README.tr.md"),
)

REQUIRED_ROADMAP_PATTERNS: tuple[tuple[str, re.Pattern[str]], ...] = (
    ("RuoYi-Vue-Plus 6.x exclusion", re.compile(r"RuoYi-Vue-Plus\s+6\.x", re.IGNORECASE)),
    ("No-Adoption decision", re.compile(r"No-Adoption", re.IGNORECASE)),
    ("TenantHelper multi-tenancy invariant", re.compile(r"TenantHelper")),
    ("Java 25 LTS core step", re.compile(r"Java\s+25\s+LTS")),
    ("Spring Boot 4.2 core step", re.compile(r"Spring\s+Boot\s+4\.2")),
    ("Jackson 3 evaluation", re.compile(r"Jackson\s+3")),
    ("Tomcat/Jetty evaluation", re.compile(r"Tomcat/Jetty")),
    ("Spring AI 2.1.1 core step", re.compile(r"Spring\s+AI\s+2\.1\.1")),
    ("PostgreSQL 18 independent track", re.compile(r"PostgreSQL\s+18")),
    ("Redis 8 independent track", re.compile(r"Redis\s+8")),
    ("Vite 8 independent track", re.compile(r"Vite\s+8")),
)

_RUOYI6_RE = re.compile(r"ruoyi-vue-plus[^\n<]{0,24}\b6\.\d", re.IGNORECASE)
_MAJOR_RE = re.compile(r"^[^0-9]*([0-9]+)")


@dataclass(frozen=True)
class E7UpgradeGateReport:
    core_chain_cards: list[str]
    independent_cards: list[str]
    live_versions: dict[str, str]
    records_checked: list[str]
    errors: list[str]


def _parse_major(ver: str) -> int:
    m = _MAJOR_RE.match(str(ver or "").strip())
    return int(m.group(1)) if m else 0


def _read_live_versions(repo_root: pathlib.Path) -> tuple[dict[str, str], list[str]]:
    versions: dict[str, str] = {}
    errors: list[str] = []

    pom_path = repo_root / "backend" / "pom.xml"
    if not pom_path.is_file():
        errors.append("backend/pom.xml: file not found")
    else:
        raw_pom = pom_path.read_text(encoding="utf-8")
        if _RUOYI6_RE.search(raw_pom):
            errors.append(
                "backend/pom.xml: RuoYi-Vue-Plus 6.x reference violates SMD-34 no-adoption ADR preserving multi-tenancy"
            )
        root = ET.fromstring(raw_pom)
        ns = {"m": "http://maven.apache.org/POM/4.0.0"}
        props = root.find("m:properties", ns)
        if props is None:
            errors.append("backend/pom.xml: missing <properties> section")
        else:
            for tag, key in (
                ("java.version", "java"),
                ("spring-boot.version", "spring_boot"),
                ("spring-ai.version", "spring_ai"),
            ):
                el = props.find(f"m:{tag}", ns)
                val = (el.text or "").strip() if el is not None else ""
                if not val:
                    errors.append(f"backend/pom.xml: missing property <{tag}>")
                else:
                    versions[key] = val

    pkg_path = repo_root / "frontend" / "package.json"
    if not pkg_path.is_file():
        errors.append("frontend/package.json: file not found")
    else:
        pkg = json.loads(pkg_path.read_text(encoding="utf-8"))
        vite_ver = str((pkg.get("devDependencies") or {}).get("vite") or (pkg.get("dependencies") or {}).get("vite") or "").strip()
        if not vite_ver:
            errors.append("frontend/package.json: missing vite version")
        else:
            versions["vite"] = vite_ver

    if not (repo_root / TENANT_HELPER_REL).is_file():
        errors.append(f"{TENANT_HELPER_REL}: missing multi-tenancy helper required by SMD-34 no-adoption ADR")

    # Enforce strict live core runtime sequence
    java_major = _parse_major(versions.get("java", ""))
    sb_major = _parse_major(versions.get("spring_boot", ""))
    sai_major = _parse_major(versions.get("spring_ai", ""))
    if sb_major >= 4 and java_major < 25:
        errors.append(
            f"backend/pom.xml: Spring Boot 4.x ({versions.get('spring_boot')}) requires Java 25 LTS first (found Java {versions.get('java')})"
        )
    if sai_major >= 2 and sb_major < 4:
        errors.append(
            f"backend/pom.xml: Spring AI 2.x ({versions.get('spring_ai')}) requires Spring Boot 4.2 first (found Spring Boot {versions.get('spring_boot')})"
        )

    return versions, errors


def _check_trilingual_roadmap(repo_root: pathlib.Path) -> tuple[list[str], list[str]]:
    checked: list[str] = []
    errors: list[str] = []
    for doc_rel, readme_rel in ROADMAP_DOCS:
        doc_path = repo_root / doc_rel
        if not doc_path.is_file():
            errors.append(f"{doc_rel}: missing Epic E7 roadmap & RuoYi 6.x no-adoption ADR")
        else:
            checked.append(doc_rel)
            text = doc_path.read_text(encoding="utf-8")
            for label, pat in REQUIRED_ROADMAP_PATTERNS:
                if not pat.search(text):
                    errors.append(f"{doc_rel}: missing required topic ({label})")

        readme_path = repo_root / readme_rel
        basename = pathlib.Path(doc_rel).name
        if not readme_path.is_file():
            errors.append(f"{readme_rel}: decision index not found")
        elif basename not in readme_path.read_text(encoding="utf-8"):
            errors.append(f"{readme_rel}: missing index link to '{basename}'")

    return checked, errors


def _check_manifest(repo_root: pathlib.Path) -> tuple[list[str], list[str], list[str]]:
    mf_path = repo_root / MANIFEST_REL
    if not mf_path.is_file():
        return [], [], [f"{MANIFEST_REL}: file not found"]

    try:
        doc = yaml.safe_load(mf_path.read_text(encoding="utf-8"))
    except yaml.YAMLError as exc:
        return [], [], [f"{MANIFEST_REL}: invalid YAML ({exc})"]

    if not isinstance(doc, dict):
        return [], [], [f"{MANIFEST_REL}: top-level document must be a mapping"]

    errors: list[str] = []
    if str(doc.get("epic") or "").strip() != "SMD-7":
        errors.append(f"{MANIFEST_REL}: epic must be 'SMD-7'")

    gov = doc.get("governance") or {}
    if gov.get("separation_of_duties") != "drafter_not_approver" or gov.get("require_feature_adoption_record") is not True:
        errors.append(f"{MANIFEST_REL}: governance must enforce drafter_not_approver and require_feature_adoption_record=true")

    core_raw = doc.get("core_chain")
    indep_raw = doc.get("independent_tracks")
    if not isinstance(core_raw, list) or not isinstance(indep_raw, list):
        return [], [], errors + [f"{MANIFEST_REL}: core_chain and independent_tracks must be lists"]

    core_cards = [str(item.get("card") or "") for item in core_raw if isinstance(item, dict)]
    indep_cards = [str(item.get("card") or "") for item in indep_raw if isinstance(item, dict)]
    if core_cards != EXPECTED_CORE_CHAIN:
        errors.append(f"{MANIFEST_REL}: core_chain must be {EXPECTED_CORE_CHAIN}, got {core_cards}")
    if indep_cards != EXPECTED_INDEPENDENT:
        errors.append(f"{MANIFEST_REL}: independent_tracks must be {EXPECTED_INDEPENDENT}, got {indep_cards}")

    status_by_card: dict[str, str] = {}
    for entry in core_raw + indep_raw:
        if not isinstance(entry, dict):
            errors.append(f"{MANIFEST_REL}: track entry must be a mapping")
            continue
        card = str(entry.get("card") or "")
        st = str(entry.get("status") or "")
        if st not in ALLOWED_STATUSES:
            errors.append(f"{MANIFEST_REL}: {card} has invalid status '{st}'")
        status_by_card[card] = st

        if card == "SMD-34":
            if st != "no_adoption" or entry.get("decision") != "no_adoption":
                errors.append(f"{MANIFEST_REL}: SMD-34 must stay status=no_adoption / decision=no_adoption")
            if "multi-tenancy" not in str(entry.get("rationale") or "").lower():
                errors.append(f"{MANIFEST_REL}: SMD-34 rationale must document multi-tenancy preservation")

        if st in ("completed", "no_adoption"):
            recs = entry.get("adoption_records") or []
            if len(recs) < 3:
                errors.append(f"{MANIFEST_REL}: {card} ({st}) must declare tri-lingual adoption_records")
            for rel in recs:
                if not (repo_root / str(rel)).is_file():
                    errors.append(f"{MANIFEST_REL}: {card} adoption record missing: {rel}")

        if st == "completed":
            verifier = str(entry.get("verifier") or "").strip()
            if not verifier or not (repo_root / verifier).is_file():
                errors.append(f"{MANIFEST_REL}: completed track {card} missing executable verifier '{verifier}'")

    # Enforce strict prerequisite ordering across core_chain
    for entry in core_raw:
        if not isinstance(entry, dict):
            continue
        card = str(entry.get("card") or "")
        prereq = str(entry.get("prerequisite") or "").strip()
        if prereq and status_by_card.get(card) in ("in_progress", "completed"):
            if status_by_card.get(prereq) not in ("completed", "no_adoption"):
                errors.append(
                    f"{MANIFEST_REL}: {card} cannot be '{status_by_card.get(card)}' while prerequisite {prereq} is '{status_by_card.get(prereq)}'"
                )

    return core_cards, indep_cards, errors


def verify_e7_upgrade_gates(repo_root: pathlib.Path) -> E7UpgradeGateReport:
    """Validate Epic E7 upgrade manifest, tri-lingual no-adoption ADR, and live version sequencing."""
    core_cards, indep_cards, mf_errors = _check_manifest(repo_root)
    records_checked, doc_errors = _check_trilingual_roadmap(repo_root)
    live_versions, live_errors = _read_live_versions(repo_root)
    return E7UpgradeGateReport(
        core_chain_cards=core_cards,
        independent_cards=indep_cards,
        live_versions=live_versions,
        records_checked=records_checked,
        errors=mf_errors + doc_errors + live_errors,
    )


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(description="Verify SmartDock Epic E7 feature-gated platform upgrade gates")
    parser.add_argument("--repo-root", default=str(pathlib.Path(__file__).resolve().parents[1]))
    args = parser.parse_args(argv)

    report = verify_e7_upgrade_gates(pathlib.Path(args.repo_root).resolve())
    if report.errors:
        print("Epic E7 upgrade gate: FAIL")
        for err in report.errors:
            print(f"  - {err}")
        return 1

    print(
        f"Epic E7 upgrade gate: PASS "
        f"(core={','.join(report.core_chain_cards)}; "
        f"independent={','.join(report.independent_cards)}; "
        f"live={report.live_versions})"
    )
    return 0


if __name__ == "__main__":  # pragma: no cover
    raise SystemExit(main())
