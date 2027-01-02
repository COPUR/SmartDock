[中文](README.md) | [English](README.en.md) | **Türkçe**

# Karar Kayıtları Dizini

Burada **tasarım aşamasındaki kararların anlık görüntüleri** yer alır: neden değişiklik yapıldığı, o sırada hangi seçeneklerin bulunduğu, her birinin maliyetinin ne olduğu ve sonunda hangisinin seçildiği.

## Önce Netleştirelim: Bu Nedir, Ne Değildir?

- **Nedir**: Bir arayüz, etkileşim veya ölçüt üzerinde işe koyulmadan önce birden fazla seçeneğin ortaya konup karşılaştırıldığı süreç kaydıdır. Öncesi-sonrası karşılaştırma görselleri içerir.
- **Ne değildir**: Gereksinim dokümanı, API dokümanı veya kullanım kılavuzu değildir. Mevcut davranış için her zaman kod ve [Yol Haritası](../roadmap.tr.md) esas alınır.
- **Neden yalnızca bu kadarı var**: Günlük geliştirme sürecindeki plan taslakları, geçici betikler ve iç ortam bilgileri (iç ağ adresleri ile yerel makine yolları içerdiğinden) depoya dahil edilmez. Yalnızca **sonuçları uzun vadeli referans değeri taşıyan** kararlar hassas verilerden arındırıldıktan sonra burada arşivlenir.

"O sırada hangi sürümlerin tartışıldığını" değil de "belirli bir tanım veya ölçütün neden böyle olduğunu" görmek istiyorsanız [Tasarım Ödünleşimleri](../design-decisions.tr.md) belgesini okuyun.

## Dizin

| Tarih | Karar | Kapsam |
|---|---|---|
| 2026-10-26 | [Denetim Kapanışı: Eksik İş Akışları ve Menü Eksikleri Nasıl Düzeltilir](20261026-audit-closeout-board.tr.html) (8 soru, 12 canlı ekran görüntüsüyle) | Davetle kayıt, OSS açma/kapama yetkileri, rol bağlama, demo verileri, şema doğrulama |
| 2026-10-26 | [İnce Ayar Denetimi: Neler, Nasıl Düzeltilmeli](20261026-polish-board.tr.html) (9 soru) | Site geneli görsel ayrıntılar: simge tıklama alanları, grafik boşlukları, açılır pencere alt çubukları, tablo ölçütleri |
| 2026-10-27 | ["Yayındaki Yetenekleri" Okuyucunun Görebileceği Şekilde Anlatmak](20261027-presentation-r2-board.tr.html) (6 soru) | README sunum katmanı: yetenek listesi, ekran görüntüsü seçimi, metin doğruluk kontrolü |
| 2026-10-27 | [Arayüz Stil Yönü + Altı Ayrıntı Sorusu](20261027-style-direction-board.tr.html) | Kabuk katmanı: kenar çubuğu seçili durumu, üst gruplar, kart köşe yuvarlatması, dış çerçeve boşlukları, kritik sayıların renklendirilmesi |
| 2026-10-28 | [Yetenekler Sayfası "Hâlâ Biraz Dağınık": Dört Temel Neden + Beş Çoktan Seçmeli Soru](20261028-caps-mess-board.tr.html) | Asistan Yönetimi sayfası bilgi mimarisi |
| 2026-10-28 | [Yetenekler Sayfası Nasıl Düzeltilir: Öneriler ve Öncesi/Sonrası Karşılaştırması](20261028-caps-best-design-board.tr.html) (7 soru, 15 öncesi-sonrası karşılaştırma görseliyle) | Yukarıdakiyle aynı; role göre geçiş ve ilk ekran sağlık kontrolü dahil |
| 2026-12-31 | [PostgreSQL 17 -> 18 Sürüm Notları Farkı ve Özellik Benimseme Kaydı](postgresql-18-feature-adoption.tr.md) | PostgreSQL 18 yükseltmesi, asenkron G/Ç, UUIDv7 gerekçeli erteleme, `/var/lib/postgresql` veri dizini taşıma |
| 2027-01-01 | [Redis 7 -> 8 Sürüm Notları Farkı ve Özellik Benimseme Kaydı](redis-8-feature-adoption.tr.md) | Redis 8 yükseltmesi, `HEXPIRE`/`io-threads`/yerleşik veri yapıları kararları, Redisson 3.52.0 uyumluluk doğrulaması |
| 2027-01-01 | [v2.0.0-i18n Üç Dilli Sürüm Hizalaması ve Etiketli GitHub Yayını Yönergesi](v2-0-0-i18n-release.tr.md) | Üç dilli `CHANGELOG`, `2.0.0-i18n` sürüm senkronizasyonu, GitHub Release paketi ve etiket hazırlık kapısı |
| 2027-01-01 | [Epik E7: Özellik Benimseme Kapılı Platform Yükseltme Yönetişimi ve RuoYi-Vue-Plus 6.x Benimsememe ADR'si](e7-platform-upgrade-roadmap.tr.md) | Çok kiracılı yapıyı korumak için RuoYi-Vue-Plus 6.x dışlama, sıralı çekirdek zincir (Java 25 -> Spring Boot 4.2 -> Spring AI 2.1.1), bağımsız hatlar ve `e7-upgrade-gates.yml` CI kapısı |
| 2027-01-02 | [Üst Akış Dağıtım ve Yapılandırma Değişiklikleri Değerlendirmesi: Demo Kipi, Yönetim Konsolu URL'leri ve Çok Hatlı Geliştirme Portları](upstream-deploy-config-assessment.tr.md) | Çatal Compose/Dockerfile/`.env.example` doğrulaması, boş `VITE_APP_MONITOR_ADMIN` / `VITE_APP_SNAILJOB_ADMIN` varsayılanları, `demo.enabled` ile `05_demo_data.optional.sql` ayrımı ve çok hatlı geliştirme portları |

## Nasıl Okunur

1. Önce her panonun başındaki "Düzeltme Öncesi/Sonrası Simüle UI" bölümüne bakın — neyin değiştiğini metinden daha hızlı açıklar.
2. Ardından "Soru Listesi" içinde ilgilendiğiniz soruya geçin; her soruda **bu seçeneğin neden önerildiği** ve **maliyetinin ne olduğu** yazılıdır.
3. Panodaki sayılar (boyutlar, yazı tipi boyutları, renk değerleri) o sırada canlı uygulamadan alınan gerçek ölçüm değerleridir ve doğrudan mevcut kodla karşılaştırılabilir.

## Yeni Karar Kaydı Ekleme

Yeni karar panoları sonuçlandırıldığında aynı şekilde arşivlenir: bu dizine kopyalanır, hassas verilerden arındırılır (iç ağ adresleri, yerel makine yolları ve iç ortam açıklamaları kaldırılır) ve yukarıdaki tabloya bir satır eklenir.
