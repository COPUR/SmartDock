"""Frontend and backend i18n key-parity and zero-Han tests (SMD-16 / UC-SMD-01 / SMD-F01)."""

from __future__ import annotations

import pathlib
import re

REPO_ROOT = pathlib.Path(__file__).resolve().parents[1]
HAN_RE = re.compile(r"[\u4e00-\u9fff]")


def _extract_ts_leaf_keys(path: pathlib.Path) -> dict[str, str]:
    """Extract leaf key -> value pairs from a TypeScript locale bundle."""
    text = path.read_text(encoding="utf-8")
    # Strip single-line comments
    text = re.sub(r"//.*", "", text)
    stack: list[str] = []
    out: dict[str, str] = {}
    pending_key: str | None = None
    for line in text.splitlines():
        s = line.strip()
        if not s or s.startswith("export default"):
            continue
        if pending_key is not None:
            m_val = re.match(r"^(['\"`])(.*)\1,?$", s)
            if m_val:
                out[pending_key] = m_val.group(2)
            pending_key = None
            continue
        m_open = re.match(r"^['\"]?([A-Za-z0-9_.-]+)['\"]?\s*:\s*\{", s)
        if m_open:
            stack.append(m_open.group(1))
            continue
        if s.startswith("}"):
            if stack:
                stack.pop()
            continue
        m_kv = re.match(r"^['\"]?([A-Za-z0-9_.-]+)['\"]?\s*:\s*(['\"`])(.*)\2,?$", s)
        if m_kv:
            key = ".".join(stack + [m_kv.group(1)])
            out[key] = m_kv.group(3)
            continue
        m_konly = re.match(r"^['\"]?([A-Za-z0-9_.-]+)['\"]?\s*:$", s)
        if m_konly:
            pending_key = ".".join(stack + [m_konly.group(1)])
    return out


def _parse_properties(path: pathlib.Path) -> dict[str, str]:
    out: dict[str, str] = {}
    for raw in path.read_text(encoding="utf-8").splitlines():
        line = raw.strip()
        if not line or line.startswith("#") or "=" not in line:
            continue
        k, v = line.split("=", 1)
        out[k.strip()] = v.strip()
    return out


def test_frontend_locale_key_parity_and_zero_han_in_en_tr() -> None:
    lang_dir = REPO_ROOT / "frontend" / "src" / "lang"
    zh = _extract_ts_leaf_keys(lang_dir / "zh_CN.ts")
    en = _extract_ts_leaf_keys(lang_dir / "en_US.ts")
    tr_file = lang_dir / "tr_TR.ts"
    assert tr_file.is_file(), "frontend/src/lang/tr_TR.ts must exist"
    tr = _extract_ts_leaf_keys(tr_file)

    assert len(zh) >= 98
    assert set(zh.keys()) == set(en.keys()), f"zh/en mismatch: {set(zh) ^ set(en)}"
    assert set(zh.keys()) == set(tr.keys()), f"zh/tr mismatch: {set(zh) ^ set(tr)}"

    for k, v in en.items():
        assert not HAN_RE.search(v), f"en_US.ts key {k} contains Han characters: {v!r}"
    for k, v in tr.items():
        assert not HAN_RE.search(v), f"tr_TR.ts key {k} contains Han characters: {v!r}"


def test_frontend_switcher_enum_and_element_plus_wired() -> None:
    enum_text = (REPO_ROOT / "frontend" / "src" / "enums" / "LanguageEnum.ts").read_text(encoding="utf-8")
    assert "tr_TR" in enum_text

    idx_text = (REPO_ROOT / "frontend" / "src" / "lang" / "index.ts").read_text(encoding="utf-8")
    assert "tr_TR" in idx_text
    assert "LanguageEnum.zh_CN" in idx_text

    select_text = (REPO_ROOT / "frontend" / "src" / "components" / "LangSelect" / "index.vue").read_text(encoding="utf-8")
    assert "tr_TR" in select_text
    assert "Türkçe" in select_text

    app_text = (REPO_ROOT / "frontend" / "src" / "store" / "modules" / "app.ts").read_text(encoding="utf-8")
    assert "element-plus/es/locale/lang/tr" in app_text
    assert "tr_TR" in app_text


def test_backend_messages_key_parity_and_zero_han_in_en_tr() -> None:
    i18n_dir = REPO_ROOT / "backend" / "ruoyi-admin" / "src" / "main" / "resources" / "i18n"
    zh = _parse_properties(i18n_dir / "messages_zh_CN.properties")
    en = _parse_properties(i18n_dir / "messages_en_US.properties")
    tr_file = i18n_dir / "messages_tr_TR.properties"
    assert tr_file.is_file(), "messages_tr_TR.properties must exist"
    tr = _parse_properties(tr_file)

    assert len(zh) >= 50
    assert set(zh.keys()) == set(en.keys()), f"backend zh/en mismatch: {set(zh) ^ set(en)}"
    assert set(zh.keys()) == set(tr.keys()), f"backend zh/tr mismatch: {set(zh) ^ set(tr)}"

    for k, v in en.items():
        assert not HAN_RE.search(v), f"messages_en_US.properties key {k} contains Han characters: {v!r}"
    for k, v in tr.items():
        assert not HAN_RE.search(v), f"messages_tr_TR.properties key {k} contains Han characters: {v!r}"
