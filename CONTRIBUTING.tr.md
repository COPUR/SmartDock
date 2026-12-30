[中文](CONTRIBUTING.md) | [English](CONTRIBUTING.en.md) | **Türkçe**

# Katkıda Bulunma Rehberi

SmartDock'a gösterdiğiniz ilgi için teşekkür ederiz. Bu belge dış katkıda bulunanlara yöneliktir; depo içindeki yapay zeka ajanlarının çalışma kuralları için [AGENTS.md](AGENTS.tr.md) dosyasına bakın.

## Önce Issue Açın

- Bir hata bildirmeden veya özellik önermeden önce, aynı konuda açılmış bir kayıt olup olmadığını görmek için Issues bölümünde arama yapın; yoksa şablonu kullanarak yeni bir Issue açın.
- Büyük değişiklikler (yeni modüller, API veya tablo şeması değişiklikleri, bağımlılık yükseltmeleri) için emeklerin boşa gitmemesi adına önce bir Issue açarak tartışın ve yön netleştikten sonra kod yazmaya başlayın.
- Küçük yazım hatası veya kırık bağlantı düzeltmeleri için önce Issue açmadan doğrudan PR açabilirsiniz.

## Geliştirme Süreci

1. Bu depoyu forklayın, en güncel `master` dalından yeni bir dal oluşturun ve `<type>/<kısa-konu>` biçiminde adlandırın:
   - type değeri `feat`, `fix`, `docs`, `chore`, `test`, `refactor`, `perf`, `ci` olabilir
   - Örnek: `fix/analytics-funnel-empty`, `docs/deploy-redis-prefix`
2. Yalnızca ilgili görev kapsamındaki dosyaları değiştirin; ilgisiz kodları yeniden yapılandırmayın ve birbiriyle ilgisiz birden fazla değişikliği tek bir PR'da birleştirmeyin.
3. Commit mesajlarında Conventional Commits biçimini kullanın: `<type>(<scope>): <açık-başlık>`.
4. Yerelde doğrulayın (en azından değişikliklerinizle ilgili olanları çalıştırın):
   - Arka uç birim testleri: `cd backend && mvn test -DskipTests=false -P local`
   - Ön uç birim testleri ve derleme: `cd frontend && npm test && npm run build:prod`
   - Arayüz/etkileşim değişikliklerinde: değişiklik öncesi ve sonrası ekran görüntülerini ekleyin; istatistik değişikliklerinde: hesaplama tanımını ve sayıları açıkça belirtin
5. `master` dalına PR açın ve şablonu doldurun.
6. Birleştirme sonrasında dalı silin (hem yerel hem uzak); uzun ömürlü dallar bırakmayın.

## PR Kontrol Listesi

- [ ] Commit mesajları Conventional Commits kurallarına uygun
- [ ] Yalnızca bu göreve ait dosyaları içeriyor (`git add -A` / `git add .` yok)
- [ ] Arka uç derlemesi + birim testleri başarılı; ön uç `npm test` ve `npm run build:prod` başarılı
- [ ] Arayüz değişikliklerine öncesi/sonrası ekran görüntüleri eklendi; istatistik değişikliklerine hesaplama tanımı eklendi
- [ ] Tablo şeması değişikliklerinde hem `backend/script/sql/baseline/` hem de `migration/` güncellendi
- [ ] Günlükler, ekran görüntüleri ve yapılandırma örnekleri hassas verilerden arındırıldı (gizli anahtar, iç ağ adresi, gerçek kişi/şirket adı yok)
- [ ] Derleme çıktıları, bağımlılık dizinleri veya gizli anahtar dosyaları commit edilmedi
- [ ] Ağırlıklı olarak yapay zeka tarafından üretilen kodlar satır satır incelendi ve PR açıklamasında belirtildi

## Veriler ve Gizli Anahtarlar

- Kod, SQL, seed verileri veya dokümantasyon örneklerine gerçek gizli anahtar, token, iç ağ adresi ya da üretim verisi yazmayın.
- Demo verilerini deponun kendi seed betikleriyle oluşturun; gerçek kullanıcı verilerini commit etmeyin.

## Lisans

Bu proje [Apache License 2.0](LICENSE) kapsamında lisanslanmıştır. PR göndererek katkılarınızın bu lisans altında lisanslanmasını kabul etmiş olursunuz.
