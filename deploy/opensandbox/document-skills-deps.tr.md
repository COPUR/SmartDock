[中文](document-skills-deps.md) | [English](document-skills-deps.en.md) | **Türkçe**

# Belge Becerisi Korumalı Alan Bağımlılıkları (Q14, 2026-12-16)

`ruoyi-assistant` içindeki classpath `skills/{docx,pdf,pptx,xlsx}` ve yardımcı betikler
`resources/scripts/zcode_libreoffice.py` aşağıdaki sistem/dil bağımlılıklarını gerektirir. Lütfen bunları temel imaj oluşturma aşamasında önceden kurun,
**oturum çalışma zamanında ağ üzerinden kurulum yapmayın**; bu çalışmada yalnızca dokümantasyon eklenmektedir, imaj oluşturulmamaktadır.

| Kategori | Bağımlılıklar |
|------|------|
| Python | Python 3; `python-docx`, `python-pptx`, `openpyxl`, `pypdf`, `pdfplumber`, `reportlab`, `PyMuPDF`, `pikepdf`, `markitdown` (PPT okuma için isteğe bağlı) |
| Node | Node.js; `docx`, `pptxgenjs` (beceri betiklerinde referans alındığı şekilde) |
| Dönüştürme | LibreOffice (`soffice`, headless modda kullanılabilir); Pandoc; Poppler (`pdftoppm`, `pdftotext`, `pdfimages`, `pdfinfo`); `qpdf` |
| Yazı Tipleri | Çince yazı tipleri (Noto CJK / Source Han Sans vb.), Çince belgeler işlenirken eksik karakter oluşmasını önlemek için |
| İsteğe Bağlı (talebe göre, varsayılan olarak kurulmaz) | Playwright/Chromium (HTML→PDF/afiş), Tectonic (LaTeX→PDF); boyutu büyüktür, ilk kullanımdan önce kullanıcı onayı gerektirir |

Becerilerin kendi bağımlılıkları için betik kontrol giriş noktaları: `zcode_libreoffice.py check`, `env_setup/env_check.sh`,
`pdf/scripts/pdf.py env.check`. Çince imajı önceden kurarken yazı tipi ve paket yollarının headless kullanıcısı altında okunabilir olmasına dikkat edin.

4 görüntüleyici (`docx-viewer` / `pdf-viewer` / `pptx-viewer` / `xlsx-viewer`) masaüstü kenar çubuğu barındırıcısına bağımlıdır;
bu dağıtımda kurulmaz ve imajda yapılandırılmaz; beceri kitaplığında `status=unported` ile gri olarak işaretlenir.
Lisans etiketleme çakışması (plugin.json Apache-2.0 vs SKILL.md Proprietary vs LICENSE.txt Apache-2.0)
için bkz. `backend/ruoyi-modules/ruoyi-assistant/src/main/resources/skills/DOCUMENT-SKILLS-NOTICE.md`.
