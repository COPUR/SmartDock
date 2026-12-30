#!/usr/bin/env python3
"""SmartDock documentation i18n link, anchor, UI-string, Mermaid, and safety-warning gate (SMD-44).

Validates README.en.md, README.tr.md, docs/diagrams.en.html, docs/diagrams.tr.html,
interactive decision boards, architecture diagrams/blank lines, and safety warnings.
"""

from __future__ import annotations

import argparse
import pathlib
import re
import sys
import urllib.parse

CJK_RE = re.compile(r"[\u4e00-\u9fff]")
EXTERNAL_RE = re.compile(r"^(?:[a-z][a-z0-9+.-]*:|//)", re.I)
IMAGE_EXT_RE = re.compile(r"\.(?:svg|png|jpe?g|gif|webp|avif)$", re.I)
MD_LINK_RE = re.compile(r"(?<!!)\[[^\]]*\]\(([^)\s]+)(?:\s+\"[^\"]*\")?\)")
HTML_HREF_RE = re.compile(r"<a\b[^>]*\bhref=\"([^\"]+)\"", re.I)
IMG_TAG_RE = re.compile(r"<img\b[^>]*>", re.I)
ALT_ATTR_RE = re.compile(r"\balt=\"([^\"]*)\"", re.I)
SRC_ATTR_RE = re.compile(r"\bsrc=\"([^\"]*)\"", re.I)
HTML_ID_RE = re.compile(r"\bid=\"([^\"]+)\"")
HEADING_RE = re.compile(r"^(#{1,6})\s+(.+?)\s*#*\s*$")
FENCE_RE = re.compile(r"^\s*(?:```|~~~)(\S*)")

FORBIDDEN_FRONTEND_COPIES: tuple[str, ...] = (
    "frontend/index.en.html",
    "frontend/index.tr.html",
    "frontend/html/ie.en.html",
    "frontend/html/ie.tr.html",
)

INTERACTIVE_HTML_PAGES: tuple[str, ...] = (
    "docs/diagrams.en.html",
    "docs/diagrams.tr.html",
    "docs/decisions/20261026-polish-board.en.html",
    "docs/decisions/20261026-polish-board.tr.html",
    "docs/decisions/20261028-caps-best-design-board.en.html",
    "docs/decisions/20261028-caps-best-design-board.tr.html",
)

SAFETY_DOC_FILES: tuple[str, ...] = (
    "deploy/README.en.md",
    "deploy/README.tr.md",
    "deploy/sql/initdb/README.en.md",
    "deploy/sql/initdb/README.tr.md",
    "docs/deploy.en.md",
    "docs/deploy.tr.md",
    "docs/sandbox.en.md",
    "docs/sandbox.tr.md",
)

MERMAID_DOC_FILES: tuple[str, ...] = (
    "docs/backend-architecture.en.md",
    "docs/backend-architecture.tr.md",
    "docs/frontend-architecture.en.md",
    "docs/frontend-architecture.tr.md",
)


def slugify_heading(text: str) -> str:
    """Match GitHub/Gitee Markdown heading anchor slugs (Unicode-aware, including Turkish İ)."""
    cleaned = re.sub(r"<[^>]*>", "", text).replace("`", "").lower().replace("\u0307", "")
    kept = "".join(
        ch for ch in cleaned if ch.isalnum() or ch in ("_", "-", " ") or (0x0300 <= ord(ch) <= 0x036F)
    )
    return re.sub(r"\s+", "-", kept.strip())


def extract_md_headings(md_text: str) -> set[str]:
    """Return all heading anchor slugs in a Markdown document outside fenced code blocks."""
    slugs: set[str] = set()
    in_fence = False
    for line in md_text.splitlines():
        if FENCE_RE.match(line):
            in_fence = not in_fence
            continue
        if in_fence:
            continue
        m = HEADING_RE.match(line)
        if m:
            slugs.add(slugify_heading(m.group(2)))
    return slugs


def extract_html_ids(html_text: str) -> set[str]:
    return {m.group(1) for m in HTML_ID_RE.finditer(html_text)}


def extract_links(text: str, *, is_html: bool) -> list[str]:
    urls: list[str] = []
    if not is_html:
        for m in MD_LINK_RE.finditer(text):
            url = m.group(1)
            if not IMAGE_EXT_RE.search(url.split("#", 1)[0]):
                urls.append(url)
    for m in HTML_HREF_RE.finditer(text):
        url = m.group(1)
        if not IMAGE_EXT_RE.search(url.split("#", 1)[0]):
            urls.append(url)
    return urls


def _language_variant_path(target: pathlib.Path, lang: str) -> pathlib.Path | None:
    """Return the expected .<lang>.<ext> counterpart if target is an untranslated .md/.html file."""
    suffix = target.suffix.lower()
    if suffix not in (".md", ".html"):
        return None
    if target.name.endswith(f".{lang}{suffix}"):
        return None
    stem = target.stem
    if stem.endswith(".en") or stem.endswith(".tr"):
        return None
    candidate = target.with_name(f"{stem}.{lang}{suffix}")
    return candidate if candidate.is_file() else None


def check_file_links(
    repo_root: pathlib.Path,
    rel_path: str,
    *,
    lang: str,
    allowed_other_lang_targets: set[str] | None = None,
) -> list[str]:
    """Validate existence, anchor resolution, and same-language targeting for internal doc links."""
    errors: list[str] = []
    root = repo_root.resolve()
    src = (root / rel_path).resolve()
    if not src.is_file():
        return [f"{rel_path}: file not found"]

    text = src.read_text(encoding="utf-8")
    is_html = src.suffix.lower() == ".html"
    allowed = allowed_other_lang_targets or set()
    anchor_cache: dict[pathlib.Path, set[str]] = {}

    def anchors_for(p: pathlib.Path) -> set[str]:
        if p not in anchor_cache:
            content = p.read_text(encoding="utf-8")
            anchor_cache[p] = extract_html_ids(content) if p.suffix.lower() == ".html" else extract_md_headings(content)
        return anchor_cache[p]

    for url in extract_links(text, is_html=is_html):
        if EXTERNAL_RE.match(url):
            continue
        bare, _, frag = url.partition("#")
        if bare:
            target = (src.parent / bare).resolve()
            try:
                rel_target = target.relative_to(root).as_posix()
            except ValueError:
                errors.append(f"{rel_path}: link escapes repository root: {url}")
                continue
            if not target.exists():
                errors.append(f"{rel_path}: broken internal link: {url}")
                continue
            if rel_target not in allowed:
                localized = _language_variant_path(target, lang)
                if localized is not None:
                    errors.append(
                        f"{rel_path}: wrong-language internal link {url} "
                        f"(expected {localized.relative_to(root).as_posix()})"
                    )
            if frag:
                decoded = urllib.parse.unquote(frag)
                if decoded not in anchors_for(target):
                    errors.append(f"{rel_path}: broken cross-file anchor: {url}")
        elif frag:
            decoded = urllib.parse.unquote(frag)
            if decoded not in anchors_for(src):
                errors.append(f"{rel_path}: broken same-file anchor: #{frag}")
    return errors


def check_out_of_scope_frontend_copies(repo_root: pathlib.Path) -> list[str]:
    errors: list[str] = []
    for rel in FORBIDDEN_FRONTEND_COPIES:
        if (repo_root / rel).exists():
            errors.append(f"{rel}: out-of-scope frontend index translation must be removed (belongs to SMD-17)")
    return errors


def check_readme_specific_rules(repo_root: pathlib.Path) -> list[str]:
    errors: list[str] = []
    en_path = repo_root / "README.en.md"
    if en_path.is_file():
        en_text = en_path.read_text(encoding="utf-8")
        if "(all in Chinese)" in en_text:
            errors.append("README.en.md: stale '(all in Chinese)' note must be removed")
    tr_path = repo_root / "README.tr.md"
    if tr_path.is_file():
        tr_text = tr_path.read_text(encoding="utf-8")
        for m in IMG_TAG_RE.finditer(tr_text):
            tag = m.group(0)
            alt_m = ALT_ATTR_RE.search(tag)
            src_m = SRC_ATTR_RE.search(tag)
            src_val = src_m.group(1) if src_m else "<unknown>"
            if not alt_m or not alt_m.group(1).strip():
                errors.append(f"README.tr.md: missing alt text on image {src_val}")
            elif CJK_RE.search(alt_m.group(1)):
                errors.append(f"README.tr.md: untranslated CJK alt text on image {src_val}")
    return errors


def check_interactive_html_no_cjk(repo_root: pathlib.Path) -> list[str]:
    errors: list[str] = []
    for rel in INTERACTIVE_HTML_PAGES:
        p = repo_root / rel
        if not p.is_file():
            errors.append(f"{rel}: missing interactive HTML page")
            continue
        for idx, line in enumerate(p.read_text(encoding="utf-8").splitlines(), start=1):
            if CJK_RE.search(line.replace("中文", "")):
                errors.append(f"{rel}:{idx}: untranslated CJK text in interactive HTML page")
    return errors


def check_mermaid_blocks_translated(repo_root: pathlib.Path) -> list[str]:
    errors: list[str] = []
    for rel in MERMAID_DOC_FILES:
        p = repo_root / rel
        if not p.is_file():
            errors.append(f"{rel}: missing architecture doc")
            continue
        in_mermaid = False
        for idx, line in enumerate(p.read_text(encoding="utf-8").splitlines(), start=1):
            fm = FENCE_RE.match(line)
            if fm:
                if not in_mermaid and fm.group(1).lower() == "mermaid":
                    in_mermaid = True
                elif in_mermaid:
                    in_mermaid = False
                continue
            if in_mermaid and CJK_RE.search(line):
                errors.append(f"{rel}:{idx}: untranslated CJK text inside Mermaid diagram")
    return errors


def check_backend_architecture_blank_lines(repo_root: pathlib.Path) -> list[str]:
    errors: list[str] = []
    for rel in ("docs/backend-architecture.en.md", "docs/backend-architecture.tr.md"):
        p = repo_root / rel
        if not p.is_file():
            errors.append(f"{rel}: missing file")
            continue
        lines = p.read_text(encoding="utf-8").splitlines()
        found_511 = False
        found_a3 = False
        for i, ln in enumerate(lines):
            if ln.startswith("### 5.11"):
                found_511 = True
                for j in range(i + 1, min(i + 8, len(lines))):
                    if lines[j].startswith("| "):
                        if j > 0 and lines[j - 1].strip() != "":
                            errors.append(f"{rel}:{j + 1}: missing blank line before section 5.11 table")
                        break
            if ln.startswith("### A.3"):
                found_a3 = True
                if i > 0 and lines[i - 1].strip() != "":
                    errors.append(f"{rel}:{i + 1}: missing blank line before section A.3 heading")
        if not found_511:
            errors.append(f"{rel}: section 5.11 heading not found")
        if not found_a3:
            errors.append(f"{rel}: section A.3 heading not found")
    return errors


def check_safety_docs_no_cjk(repo_root: pathlib.Path) -> list[str]:
    errors: list[str] = []
    for rel in SAFETY_DOC_FILES:
        p = repo_root / rel
        if not p.is_file():
            errors.append(f"{rel}: missing safety doc")
            continue
        for idx, line in enumerate(p.read_text(encoding="utf-8").splitlines(), start=1):
            if CJK_RE.search(line.replace("中文", "")):
                errors.append(f"{rel}:{idx}: untranslated CJK text in deploy/sandbox guide")
    return errors


def run_all_checks(repo_root: pathlib.Path) -> list[str]:
    errors: list[str] = []
    errors.extend(check_out_of_scope_frontend_copies(repo_root))
    errors.extend(
        check_file_links(
            repo_root,
            "README.en.md",
            lang="en",
            allowed_other_lang_targets={"README.md", "README.tr.md"},
        )
    )
    errors.extend(
        check_file_links(
            repo_root,
            "README.tr.md",
            lang="tr",
            allowed_other_lang_targets={"README.md", "README.en.md"},
        )
    )
    errors.extend(
        check_file_links(
            repo_root,
            "docs/diagrams.en.html",
            lang="en",
            allowed_other_lang_targets={"docs/diagrams.html", "docs/diagrams.tr.html"},
        )
    )
    errors.extend(
        check_file_links(
            repo_root,
            "docs/diagrams.tr.html",
            lang="tr",
            allowed_other_lang_targets={"docs/diagrams.html", "docs/diagrams.en.html"},
        )
    )
    errors.extend(check_readme_specific_rules(repo_root))
    errors.extend(check_interactive_html_no_cjk(repo_root))
    errors.extend(check_mermaid_blocks_translated(repo_root))
    errors.extend(check_backend_architecture_blank_lines(repo_root))
    errors.extend(check_safety_docs_no_cjk(repo_root))
    return errors


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(description="Validate SmartDock EN/TR documentation links and i18n gates")
    parser.add_argument("--repo-root", default=str(pathlib.Path(__file__).resolve().parents[1]))
    args = parser.parse_args(argv)
    root = pathlib.Path(args.repo_root).resolve()
    errors = run_all_checks(root)
    if errors:
        print(f"FAIL ({len(errors)} issue(s)):")
        for err in errors:
            print(f" - {err}")
        return 1
    print("PASS: EN/TR README & diagram links, anchors, UI strings, alt texts, Mermaid blocks, blank lines, and safety warnings verified.")
    return 0


if __name__ == "__main__":  # pragma: no cover
    raise SystemExit(main())
