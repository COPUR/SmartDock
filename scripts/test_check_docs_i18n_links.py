"""Unit and contract tests for scripts/check_docs_i18n_links.py (SMD-44 / UC-SMD-01)."""

from __future__ import annotations

import pathlib

import check_docs_i18n_links as checker

REPO_ROOT = pathlib.Path(__file__).resolve().parents[1]


def test_gherkin_feature_exists_with_smd_44_scenarios():
    feature = REPO_ROOT / "specs" / "features" / "i18n" / "english-comments-and-docs-triplet.feature"
    assert feature.is_file()
    text = feature.read_text(encoding="utf-8")
    for tag in ("@SMD-44", "@UC-SMD-01", "@SMD-FS-01"):
        assert tag in text
    scenarios = [ln.strip() for ln in text.splitlines() if ln.strip().startswith("Scenario:")]
    assert len(scenarios) == 5


def test_slugify_and_heading_extraction_skip_code_fences():
    md = (
        "# Architecture\n"
        "```bash\n"
        "# Not a heading\n"
        "```\n"
        "## Mimari ve Temel Akışlar\n"
        "### 1. Dosya İşleme: Bir Proje Seçin, İşi Asistana Bırakın\n"
    )
    headings = checker.extract_md_headings(md)
    assert "architecture" in headings
    assert "mimari-ve-temel-akışlar" in headings
    assert "1-dosya-işleme-bir-proje-seçin-işi-asistana-bırakın" in headings
    assert "not-a-heading" not in headings
    assert checker.extract_html_ids('<article id="architecture-system"><div id="zoom"></div></article>') == {
        "architecture-system",
        "zoom",
    }


def test_link_checker_rejects_broken_escaping_and_wrong_language_links(tmp_path):
    (tmp_path / "docs").mkdir()
    (tmp_path / "docs" / "usage.md").write_text("# Usage\n", encoding="utf-8")
    (tmp_path / "docs" / "usage.en.md").write_text("# Usage\n", encoding="utf-8")
    (tmp_path / "README.md").write_text("# Root\n", encoding="utf-8")
    (tmp_path / "README.en.md").write_text(
        '<a href="README.md">中文</a>\n'
        "[wrong](docs/usage.md)\n"
        "[broken](docs/missing.en.md)\n"
        "[escape](../../outside.md)\n"
        "[bad-anchor](docs/usage.en.md#nope)\n"
        "[bad-self](#missing-local)\n"
        "[ext](https://example.com)\n",
        encoding="utf-8",
    )

    errs = checker.check_file_links(tmp_path, "README.en.md", lang="en", allowed_other_lang_targets={"README.md"})
    joined = "\n".join(errs)
    assert "wrong-language internal link" in joined
    assert "broken internal link" in joined
    assert "escapes repository root" in joined
    assert "broken cross-file anchor" in joined
    assert "broken same-file anchor" in joined
    assert "example.com" not in joined

    assert checker.check_file_links(tmp_path, "missing.md", lang="en") == ["missing.md: file not found"]


def test_negative_checks_catch_frontend_copies_cjk_alt_html_mermaid_blank_lines_and_safety(tmp_path):
    # Out-of-scope frontend copy
    (tmp_path / "frontend" / "html").mkdir(parents=True)
    (tmp_path / "frontend" / "index.en.html").write_text("<html></html>", encoding="utf-8")
    assert len(checker.check_out_of_scope_frontend_copies(tmp_path)) == 1

    # README stale note & CJK alt text / empty alt
    (tmp_path / "README.en.md").write_text("See docs (all in Chinese).\n", encoding="utf-8")
    (tmp_path / "README.tr.md").write_text(
        '<img src="a.png" alt="中文说明"><img src="b.png" alt="">\n',
        encoding="utf-8",
    )
    r_errs = checker.check_readme_specific_rules(tmp_path)
    assert any("(all in Chinese)" in e for e in r_errs)
    assert any("untranslated CJK alt text" in e for e in r_errs)
    assert any("missing alt text" in e for e in r_errs)

    # Interactive HTML CJK & missing pages
    (tmp_path / "docs").mkdir(exist_ok=True)
    (tmp_path / "docs" / "diagrams.en.html").write_text('<p>原始尺寸</p>\n', encoding="utf-8")
    html_errs = checker.check_interactive_html_no_cjk(tmp_path)
    assert any("untranslated CJK text in interactive HTML page" in e for e in html_errs)
    assert any("missing interactive HTML page" in e for e in html_errs)

    # Mermaid CJK
    (tmp_path / "docs" / "backend-architecture.en.md").write_text(
        "### 5.11 Cards\nIntro line\n| Col |\n|---|\n### A.3 Demo\n```mermaid\ngraph TD\n  A[中文节点]\n```\n",
        encoding="utf-8",
    )
    m_errs = checker.check_mermaid_blocks_translated(tmp_path)
    assert any("untranslated CJK text inside Mermaid diagram" in e for e in m_errs)

    b_errs = checker.check_backend_architecture_blank_lines(tmp_path)
    assert any("section 5.11 table" in e for e in b_errs)
    assert any("section A.3 heading" in e for e in b_errs)

    # Safety doc CJK
    (tmp_path / "deploy").mkdir(exist_ok=True)
    (tmp_path / "deploy" / "README.en.md").write_text("rm -rf data # 不可恢复\n", encoding="utf-8")
    s_errs = checker.check_safety_docs_no_cjk(tmp_path)
    assert any("untranslated CJK text in deploy/sandbox guide" in e for e in s_errs)

    # CLI exits 1 on failing repo
    assert checker.main(["--repo-root", str(tmp_path)]) == 1


def test_live_smartdock_repo_passes_all_smd_44_i18n_and_link_checks():
    errors = checker.run_all_checks(REPO_ROOT)
    assert errors == [], "SMD-44 link/i18n violations:\n" + "\n".join(errors)
    assert checker.main(["--repo-root", str(REPO_ROOT)]) == 0
