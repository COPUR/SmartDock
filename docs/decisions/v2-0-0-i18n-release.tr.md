[中文](v2-0-0-i18n-release.md) | [English](v2-0-0-i18n-release.en.md) | **Türkçe**

# SmartDock `v2.0.0-i18n` Üç Dilli Sürüm Hizalaması ve Etiketli GitHub Yayını Yönergesi (`SMD-43`)

- **İzlenebilirlik**: `SMD-43` / `UC-SMD-07` / `SMD-FS-09` / `SMD-F24`
- **Sürüm ve Git Etiketi**: `2.0.0-i18n` / `v2.0.0-i18n` (hedef ana dal: `master`)
- **Otomatik Doğrulayıcı ve Paket Üreticisi**: `scripts/check_v2_release.py` (`scripts/ci_gate.py` içine entegre)

---

## 1. Tekil Sürüm Kaynağı ve Katmanlar Arası Sürüm Hizalaması

Maven modülleri, Spring yapılandırması, ön uç paketi ve dağıtım arşivleri arasında sürüm kaymasını önlemek amacıyla `scripts/check_v2_release.py` her PR CI koşusunda aşağıdaki tüm bildirimlerin `2.0.0-i18n` olmasını zorunlu tutar:

| Dosya | Alan / Görev | Hedef Değer |
|---|---|---|
| `VERSION` | Kök dizin tekil SemVer sürüm kaynağı | `2.0.0-i18n` |
| `backend/pom.xml` | Çok modüllü Maven `<revision>` | `2.0.0-i18n` |
| `backend/ruoyi-common/ruoyi-common-bom/pom.xml` | Ortak BOM `<revision>` | `2.0.0-i18n` |
| `backend/ruoyi-admin/src/main/resources/application.yml` | `smartdock.market.app-version` pazar uyumluluk tabanı | `2.0.0-i18n` |
| `frontend/package.json` | Ön uç paket `version` alanı | `2.0.0-i18n` |
| `deploy/scripts/package.sh` | `VERSION` dosyasından okunan varsayılan arşiv `TAG` değeri | `v2.0.0-i18n` |

---

## 2. Üç Dilli Sürüm Notlarında Zorunlu Altı Sütun

Kök dizindeki `CHANGELOG.md` (`zh-CN`), `CHANGELOG.en.md` (`en-US`) ve `CHANGELOG.tr.md` (`tr-TR`) dosyaları hata-güvenli (fail-closed) olarak şu altı sütunu içermelidir:

1. **Çok Dilli Destek** (`zh-CN` / `en-US` / `tr-TR` arayüz, arka uç mesaj paketleri ve dokümantasyon dil kapısı);
2. **Güvenlik Düzeltmeleri ve Tedarik Zinciri Sıkılaştırması** (açılışta anahtar/JWT doğrulaması, `@sha256:` konteyner özeti sabitlemesi, 40 haneli SHA GitHub Action sabitlemesi, izin listesiz `gitleaks`);
3. **Doğruluk ve Tutarlılık Garantileri** (HITL yazma onayı, `eventUid` ve `@RepeatSubmit` eşkuvvetliliği, çift hatlı kredi/cüzdan marj korumaları, uzman ekibi `plan_json` eksik üye mutabakatı);
4. **Sandbox Sıkılaştırması** (varsayılan kapalı, ağsız ve salt okunur yerel Docker rotası ile `docker.sock` temasını kesen OpenSandbox HTTP servis rotası);
5. **Gözlemlenebilirlik ve CI Kalite Kapıları** (sanal iş parçacığı `traceId` MDC yayılımı, tur bazlı araç/kredi telemetrisi ve `>=85%` kapsama kapısı);
6. **LTS ve Veri Katmanı Yükseltmeleri** (Java 21 LTS, Spring Boot 3.5.14, PostgreSQL 18, Redis 8 + Redisson 3.52.0, Vue 3.5.30).

---

## 3. Açıklamalı Git Etiketi ve GitHub Yayını Yönergesi (Birleştirme Sonrası)

PR `master` dalına birleştirilip tüm CI kapıları yeşile döndükten sonra aşağıdaki deterministik komutlarla etiket ve GitHub Release oluşturulur (birleşmemiş özellik dallarından erken etiket gönderilmez):

```bash
# 1. Sürüm hazırlığını doğrula ve birleşik üç dilli GitHub Release paketini üret
python3 scripts/check_v2_release.py --write-release-bundle deploy/release/v2.0.0-i18n-github

# 2. Güncel master üzerinde açıklamalı (annotated) etiketi oluştur ve gönder
git checkout master && git pull --ff-only
git tag -a v2.0.0-i18n -m "SmartDock v2.0.0-i18n"
git push origin v2.0.0-i18n

# 3. Uzak etiketi doğrulayarak üç dilli GitHub Release yayınını oluştur
gh release create v2.0.0-i18n \
  --verify-tag \
  --title "SmartDock v2.0.0-i18n" \
  --notes-file deploy/release/v2.0.0-i18n-github/RELEASE_NOTES_v2.0.0-i18n.md
```
