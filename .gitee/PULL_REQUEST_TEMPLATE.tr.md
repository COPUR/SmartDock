[中文](PULL_REQUEST_TEMPLATE.zh-CN.md) | [English](PULL_REQUEST_TEMPLATE.en.md) | **Türkçe**

## İlgili Issue
Closes #

## Ne Değişti / Neden
<!-- Mevcut sorun → değişiklik → ortaya çıkan davranış; tek paragrafta anlatın, adım adım günlük tutmayın -->

## Nasıl Doğrulandı (yalnızca gerçekten çalıştırılanları yazın)
- [ ] Arka uç: `cd backend && mvn test -DskipTests=false -P local`
- [ ] Ön uç: `cd frontend && npm test && npm run build:prod`
- [ ] Canlı doğrulama: Hesap → Sayfa → Adımlar → Beklenen sonuç
- [ ] Arayüz değişiklikleri: Öncesi / sonrası ekran görüntülerini ekleyin
- [ ] İstatistik değişiklikleri: Hesaplama kriterlerini ve sayıları ekleyin

## Tür ve Etki Alanı
- [ ] feat [ ] fix [ ] docs [ ] refactor [ ] perf [ ] chore
- Etki: Ön uç / Arka uç / Veritabanı / Yapılandırma / Asistan / Profil / Analitik
- Kırıcı değişiklik: Yok / Var (geçiş yöntemini açıklayın)

## Kontrol Listesi
- [ ] Commit mesajları Conventional Commits kurallarına uygun
- [ ] Yalnızca bu göreve ait dosyaları içeriyor (`git add -A` yok)
- [ ] Gizli anahtar / iç ağ adresi / gerçek kişi adı yok (günlükler ve ekran görüntüleri maskelendi)
- [ ] Tablo şeması değişiklikleri baseline + migration ile senkronize edildi
- [ ] Ağırlıklı olarak AI tarafından üretilen kodlar satır satır incelendi ve açıklamada belirtildi
