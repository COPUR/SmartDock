[中文](document-skills-deps.md) | **English** | [Türkçe](document-skills-deps.tr.md)

# Document Skill Sandbox Dependencies (Q14, 2026-12-16)

The `ruoyi-assistant` classpath `skills/{docx,pdf,pptx,xlsx}` and companion scripts
`resources/scripts/zcode_libreoffice.py` require the following system/language dependencies. Pre-install them during the base image build stage, and
**do not install them over the network at session runtime**; this update only documents the requirements without building the image.

| Category | Dependencies |
|------|------|
| Python | Python 3; `python-docx`, `python-pptx`, `openpyxl`, `pypdf`, `pdfplumber`, `reportlab`, `PyMuPDF`, `pikepdf`, `markitdown` (optional for PPT reading) |
| Node | Node.js; `docx`, `pptxgenjs` (as referenced by skill scripts) |
| Conversion | LibreOffice (`soffice`, available in headless mode); Pandoc; Poppler (`pdftoppm`, `pdftotext`, `pdfimages`, `pdfinfo`); `qpdf` |
| Fonts | Chinese fonts (Noto CJK / Source Han Sans, etc.), to prevent missing characters when rendering Chinese documents |
| Optional (on-demand, not installed by default) | Playwright/Chromium (HTML→PDF/poster), Tectonic (LaTeX→PDF); large footprint, requires user confirmation before first use |

Script check entry points for the skills' own dependencies: `zcode_libreoffice.py check`, `env_setup/env_check.sh`,
`pdf/scripts/pdf.py env.check`. When pre-installing the Chinese image, ensure that font and package paths are readable under the headless user.

The 4 viewers (`docx-viewer` / `pdf-viewer` / `pptx-viewer` / `xlsx-viewer`) depend on the desktop sidebar host,
so they are neither installed in this deployment nor configured in the image; they are grayed out with `status=unported` in the skill library.
For the license labeling conflict (plugin.json Apache-2.0 vs SKILL.md Proprietary vs LICENSE.txt Apache-2.0),
see `backend/ruoyi-modules/ruoyi-assistant/src/main/resources/skills/DOCUMENT-SKILLS-NOTICE.md`.
