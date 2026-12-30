[中文](profile-engine.md) | [English](profile-engine.en.md) | **Türkçe**

# Kullanıcı Profilleme Motoru · Derinlemesine Dokümantasyon

> Bu belge, README'deki "Motor: Kullanıcı Profilleme" bölümünün uygulama ayrıntılarını ele alır: eksiksiz veri modeli, genel entegrasyon protokolü,
> puanlama modelleri ve RFM, etiket segmentasyonu ve düşük puan incelemesi ile Davranış Analizi Merkezi. Yetenek özeti ve üç adımda entegrasyon için README'ye bakın.

![Kullanıcı Profilleme: Olaylar → Metrikler → Anlık Görüntüler](images/profile-flow.svg)

[Görsel net okunmuyor mu? Büyütüp görüntüleyin →](diagrams.tr.html#profile-flow)

## 1. Eksiksiz Veri Modeli

| Tablo | Görev | Temel Alanlar |
|---|---|---|
| `profile_event` | Ham olaylar (yalnızca eklemeli) | `source`, `event_type`, `event_uid`, `subject_type`, `subject_id`, `occurred_time`, `props(jsonb)` |
| `profile_subject` | Özne kaydı (olay yazılırken upsert edilir) | Özne, ilk/son olay zamanı, olay sayısı |
| `profile_protocol` | İş kaynağı entegrasyon protokolü listesi (`profile.protocol/v1`) | `source`, olay listesi, özne türleri, saklama süresi |
| `profile_schema_registry` | Olay şeması (Schema) kaydı ve hafif doğrulama | `event_name`, `schema_version`, `required`, `properties` |
| `profile_identity_link` / `profile_identity_merge` | Kimlik grafiği: anonim → giriş yapmış özne birleştirme | `identity_type`, `identity_value`, `subject_id`, birleştirme kayıtları |
| `profile_score_dimension` | Boyut yönetişimi (`subject_type` bazında ayrı setler) | `dim_code`, `source`, `subject_type`, `calc_mode`, `calc_config(jsonb)`, `score_max`, `enabled`, `builtin` |
| `profile_score_rule` | Puanlama kuralları/ağırlıkları (`subject_type` bazında ayrı setler) | `rule_version`, `weights(jsonb)`, `subject_type`, `enabled` |
| `profile_recalc_batch` | Toplu yeniden hesaplama partileri | `status`, `total_subjects`, `done_subjects`, `last_subject_id`, `error_msg` |
| `profile_score_snapshot` | Sürümlü anlık görüntüler | `total_score`, `dimension_detail(jsonb)`, `rule_version`, `prev_snapshot_id`, `calc_time` |
| `profile_score_model` / `profile_model_run` / `profile_model_snapshot` | Genel puanlama modelleri (RFM yalnızca bir ön ayardır; `subject_type` bazında ayrı setler) | `model_config(jsonb)`, dilimleme/ağırlıklar, model anlık görüntü zinciri |
| `profile_segment` / `profile_segment_member` / `profile_segment_run` | Etiket segmentasyonu | Kural DSL'i (yapılandırma ifadeleriyle kuralları tanımlayan özel küçük dil), statik listeler, üye anlık görüntüleri, çalıştırma kayıtları |
| `profile_review_queue` | Düşük puan inceleme kuyruğu | Tetikleme kaynağı, puan, durum, onaylayan/yok sayan kişi |
| `profile_engine_config` | İş kaynağı bazında motor anahtarları | Otomatik yeniden hesaplama, inceleme, debounce penceresi |
| `analytics_session` / `analytics_daily` | Davranış analizi: oturumlar ve günlük özetler | Ziyaretçi, kanal, cihaz, bölge, PV/UV/ziyaret sayısı, hemen çıkma |
| `analytics_funnel` | Huni tanımları | Adım JSON'ı, pencere gün sayısı |

Tasarım esasları:

- **İdempotentlik**: `(tenant_id, source, event_uid)` benzersizdir; aynı iş olayının mükerrer iletimleri yalnızca bir kez yazılır.
- **Özne kaydı**: İlk olay özneyi upsert eder; sonraki olaylar ilk/son zamanları ve sayacı günceller, böylece profil sayfalarının olay tablosunu yeniden taramasına gerek kalmaz.
- **Anlık görüntü defteri**: Anlık görüntüler yalnızca eklenir, değiştirilmez ve `prev_snapshot_id` eğilimleri birbirine bağlar; olaylar saklama süresine göre temizlenebilir ancak anlık görüntüler temizlenmez.
- **Çoklu kiracılık**: Tüm tablolar `tenant_id` içerir; kiracı izolasyonu MyBatis-Plus kiracı eklentisi ve açık kiracı bağlamı tarafından birlikte garanti edilir.

## 2. Genel Entegrasyon Protokolü

Profilleme motoru belirli bir iş alanına bağlı değildir. Herhangi bir sistem entegre olurken önce bir protokol kaydeder (`profile_protocol`),
ardından tek tip olay yapısıyla veri yazar; protokol sürümü `profile.protocol/v1` şeklindedir.

| Protokol Unsuru | Açıklama |
|---|---|
| `source` | İş kaynağı tanımlayıcısı (sipariş, tedarik zinciri, mühendislik, e-ticaret, kiralama, kullanıcı vb.); boyutlar, modeller ve segmentler buna göre izole edilir |
| `subjectTypes` | Özne türü listesi, örn. `user` / `order` / `supplier` / `project` / `tenant` |
| `events` | Olay adı, şema sürümü, zorunlu `props` / `context` |
| `retentionDays` | Olay saklama süresi; anlık görüntüler ve model sonuçları bundan etkilenmez |

Olay zarfı (`profile_event` tablosuna yazılır):

```json
{
  "eventName": "order.paid",
  "eventUid": "order:paid:202610190001:v1",
  "subjectType": "order",
  "subjectId": "202610190001",
  "anonymousId": "visitor-a1b2",
  "sessionId": "s-9f8e",
  "occurredTime": "2026-10-19T10:30:00+08:00",
  "schemaVersion": "1-0-0",
  "props": { "amount": 399, "channel": "wechat" },
  "context": { "pageUrl": "/checkout", "deviceType": "mobile" }
}
```

Olay zarfı alanlarına genel bakış (`ProfileEventBo`; yayınlama arayüzü ve CSV içe aktarımı aynı semantiği paylaşır):

| Alan | Zorunluluk | Açıklama |
|---|---|---|
| `source` | ✅ | İş kaynağı tanımlayıcısı, protokol kaydıyla tutarlı olmalıdır; boyut / model / segment / saklama süresi buna göre izole edilir |
| `eventName` | ✅ | Olay adı, noktalı adlandırma (`order.paid` / `page_view`) |
| `eventUid` | Yayınlamada zorunlu | İdempotentlik anahtarı (≤128 karakter): `(tenant, source, eventUid)` mükerrer iletiminde hata vermeden `false` döner; CSV'de boş bırakılırsa otomatik olarak `csv-<uuid>` üretilir |
| `subjectType` / `subjectId` | `subjectId` zorunlu | Özne ID'si zorunludur; `subjectType` boş bırakılabilir ve varsayılan olarak `user` değerine döner; analiz öncelikli olarak giriş yapmış özneyi esas alır |
| `anonymousId` | Önerilir | Oturum açmamış ziyaretçi ID'si (anonim olaylar için önerilir); giriş yapmış özneyle otomatik birleştirilir, kimlikler asla özneler arasında taşınmaz |
| `sessionId` | Önerilir | Açık oturum ID'si; varsayılan olarak 30 dakikalık hareketsizlik sonrasında bölünür |
| `occurredTime` | Önerilir | Olayın gerçekleşme zamanı; varsayılan olarak veritabanına yazılış zamanı alınır |
| `schemaVersion` | İsteğe bağlı | Şema sürüm numarası (örn. `1-0-0`), hafif doğrulama ile birlikte kullanılır |
| `props` / `context` / `traits` | İsteğe bağlı | İş özellikleri / sayfa bağlamı / özne etiketleri, tümü JSON nesnesidir; türetilmiş özellikler (yanıt süresi, kalite puanı) iş sistemi tarafından hesaplanıp `props` içine konulmalıdır |

Java tarafındaki entegrasyon yalnızca tek bir cephe (facade) Bean'ine bağımlıdır (Spring Boot iş projesinin `ruoyi-profile-engine` modülünü eklemesi yeterlidir):

```java
@RequiredArgsConstructor
@Service
public class OrderEventReporter {

    private final ProfileEventPublisher eventPublisher;   // Motor cephesi, eşgüçlü (idempotent) ekleme

    public void onOrderPaid(Order order) {
        ProfileEventBo event = new ProfileEventBo();
        event.setSource("order");                          // Protokolde kayıtlı source ile eşleşir
        event.setEventName("order.paid");
        event.setEventUid("order:paid:" + order.getOrderNo()); // Eşgüçlülük anahtarı: yeniden oynatma/denemede yalnızca bir kez yazar
        event.setSubjectType("order");
        event.setSubjectId(order.getOrderNo());
        event.setOccurredTime(order.getPaidAt());
        event.getProps().put("amount", order.getAmount());
        event.getProps().put("channel", order.getChannel());
        eventPublisher.publish(event);                     // false dönmesi = yinelemeli eventUid, eşgüçlü olarak atlandı
    }
}
```

- **Kimlik birleştirme**: Aynı `anonymousId` önce anonim olaylar üretip oturum açtıktan sonra `userId` (`subjectType=user`) içeren olaylar gönderdiğinde
  kimlik zinciri `profile_identity_link` tablosuna yazılır; analiz oturumları birleştirilmiş giriş yapmış özneye öncelik verir.
- **Hafif şema doğrulaması**: Yalnızca zorunlu anahtarları ve temel veri türlerini kontrol eder; kayıtlı şeması olmayan olayların doğrudan geçişine izin vererek mevcut entegrasyonlarda sıfır kesinti sağlar.
- **Üç genişletme noktası**: `DimensionStrategy` (özel boyut hesaplama mantığı) ve `ProfilePostProcessor` (anlık görüntü veritabanına yazıldıktan sonraki
  son işleme geri çağrısı), kaydedildiği anda kullanıma hazır Spring Bean'leridir; `EventQueryPort` (olay sorgulama portu) motorun dahili
  merkezi sorgu arayüzüdür—depolama değiştirilirken veya önbellek eklenirken `ProfileScoreEngine` içindeki adaptör uygulaması güncellenir. Üçü de salt okunurdur, tablolara yazmaz.

## 3. Puanlama Modelleri ve RFM

`profile_score_model`, "Metrik → Dilimleme → Ağırlık → Seviye" yapısını JSON yapılandırmasına dönüştürür; RFM yerleşik ön ayarlardan yalnızca biridir.
Aynı tablo üzerinden yeni Java sınıfı eklemeye gerek kalmadan sipariş tutarı modeli, tedarikçi ifa modeli veya proje ilerleme modeli yapılandırılabilir.

| Yetenek | Açıklama |
|---|---|
| Model yönetimi | Oluşturma/kopyalama/etkinleştirme-devre dışı bırakma/silme; yerleşik modeller silinemez ancak dilimleme ve ağırlıkları değiştirilebilir |
| Çalıştırma ve anlık görüntüler | Her çalıştırma `profile_model_run` ve özne bazında `profile_model_snapshot` yazar; `prev_snapshot_id` eğilimleri birbirine bağlar |
| Dilimleme | `fixed` (sabit sınırlar) veya `percentile` (kuantiller); yön `higher` / `lower` |
| RFM ön ayarı | R/F/M (Son Harcama Zamanı - Recency / Harcama Sıklığı - Frequency / Harcama Tutarı - Monetary) 3 boyut × 2 kuantil = 8 Çince müşteri katmanı (Önemli Değerli Müşteri, Genel Korunan Müşteri vb.) ve ek olarak yüksek/orta/düşük değerli yedek katmanlar |
| Otomatik yeniden hesaplama | Yeni olaylar yazıldıktan sonra `profile_engine_config.debounce_ms` bazında birleştirilerek tetiklenir; aynı özne yalnızca bir kez hesaplanır |

Profil RFM sayfası; katman dağılımı, boyut kalitesi, ortalama standart puan eğilimi, özne ayrıntıları ve model yapılandırma düzenleme özelliklerini sunar.

## 4. Etiket Segmentasyonu ve Düşük Puan İncelemesi

**Segmentasyon** (`profile_segment`) iki tür üyelik kaynağını destekler:

1. **Kural tabanlı segmentasyon**: `all` / `any` koşul ağacı; yaprak düğümler "özne özellikleri / boyut puanı / olay sayısı" karşılaştırmalarıdır ve
   zaman penceresi içerebilir. Önce eşleşen kişi sayısı önizlenir, ardından üye anlık görüntüsü (`profile_segment_member`) olarak kalıcı hale getirilir.
2. **Statik liste**: CSV veya satır satır özne ID'si içe aktarımı; çevrimdışı listeler, beyaz listeler ve deney grupları için uygundur.

Her çalıştırma `profile_segment_run` kaydı yazar ve üye anlık görüntüleri geriye dönük izlenebilir; segmentasyon sonuçları asistan araçları ve operasyon sayfaları tarafından yeniden kullanılabilir.

**İnceleme** (`profile_review_queue`), düşük puanlı özneler için manuel kontrol mekanizması sağlar: puan eşiğin altına düştüğünde kuyruğa alınır;
onaylandıktan veya yok sayıldıktan sonra puan daha da düşmediği sürece tekrar kuyruğa eklenmez (tekrarlayan bildirimleri önler).
İnceleme, otomatik yeniden hesaplama ve debounce penceresi `profile_engine_config` üzerinden iş kaynağı bazında ayrı ayrı açılıp kapatılabilir.

## 5. Davranış Analizi Merkezi

Analiz Merkezi ve analitik profilleme, ek izleme kodu gerektirmeden aynı olay defterini paylaşır:

```text
profile_event
  └─ Oturum yeniden oluşturma (analytics_session)
       ├─ Açık sessionId önceliklidir
       └─ Aksi halde ziyaretçi + 30 dakika hareketsizlikle bölünür
            └─ Günlük özet (analytics_daily) → Eğilimler / Cihaz türü / Tarayıcı / Kullanım benimsenmesi
                 ├─ Huniler (analytics_funnel): kullanıcı sırasına göre adım eşleştirme, komşu adımlar arasında pencere sınırı
                 ├─ Elde tutma: ilk aktif güne göre gruplama, N. gün geri dönüş oranı
                 ├─ Sayfalar ve arama: page_view / keyword detayına inme
                 ├─ Özel analiz: boyutlar × metrikler (sayfa görüntüleme / aktif kullanıcı / oturum / olay sayısı)
                 └─ Kullanım ayrıntıları: oturumlar + olay zaman çizelgesi
```

Metrik tanımları sabittir ve açıklanabilir (2026-10-28 tek kaynaklı yeniden yapılandırmasından itibaren Analiz Merkezi yalnızca sistemin kendi kullanımını izler):

- **Sayfa Kullanım Sayısı** = `page_view` olay sayısı; **Aktif Kullanıcı Sayısı** = tekilleştirilmiş kullanıcılar; **Oturumlar** = tekilleştirilmiş oturumlar.
  Kullanım Özeti sayfası bu yeni adlara geçmiştir; "Sayfalar ve Arama" sekmesindeki sütun başlıkları ve bazı API alanları halen eski
  PV / UV adlarını kullanmaktadır (tanım aynıdır, yalnızca adlandırma henüz değişmemiştir) ve sonraki sürümlerde birleştirilecektir.
- **Tek Sayfadan Çıkış** = oturum içinde anlamlı olay sayısının en fazla 1 olması (`page_leave` kapanış alındısıdır, anlamlı bir eylem sayılmaz).
  Eski "Hemen Çıkma Oranı" adı bu şekilde değiştirilmiştir.
- **Yeni İş Arkadaşları** = bu sistemde ilk kez görünen kullanıcılar; geri dönenler = daha önce oturumu bulunan kullanıcılar.
- Huni adımları kullanıcının "sırayı ilk kez tamamlama" durumuna göre sayılır; oturumlar arasında zaman penceresini aşan geçişler dahil edilmez.

Sisteme veri girişinin yalnızca iki yolu vardır (harici web sitesi toplama uç noktaları ve SDK'lar 2026-10-23 tarihinde kaldırılmıştır):

- **Dahili iş sistemleri için olay protokolü**: Sunucu tarafı, `ProfileEventPublisher` cephesini (facade) çağırarak
  `ProfileEventBo` (olay adı/özne/oturum/bağlam/özellikler) yayınlar; olaylar `eventUid` üzerinden idempotenttir ve
  büyük hacimler için toplu yayınlama önerilir.
- **Çevrimdışı veriler için CSV içe aktarımı**: Yönetim konsolunda "Veri Analizi → Veri İçe Aktarma" menüsünden CSV yapıştırılır (en fazla 5.000 satır, 5 MB);
  olaylar aynı şema doğrulaması ve idempotent yazma sürecinden geçer.

  CSV kuralları:

  | Kural | Açıklama |
  |---|---|
  | Zorunlu sütun | `eventName` (veya `event_name`) — tek zorunlu sütundur, diğerlerinin tümü atlanabilir |
  | İdempotentlik sütunu | `eventUid` — boş bırakılırsa otomatik olarak `csv-<uuid>` üretilir; aynı dosyanın tekrar içe aktarımında mükerrer sayımı önlemek için **kararlı bir eventUid sağlanmalıdır** |
  | Özne sütunları | `subjectType` (varsayılan `user`), `subjectId`, `anonymousId`, `subjectName` |
  | Oturum/zaman sütunları | `sessionId`, `occurredTime` (veya `time`, yaygın biçimler desteklenir) |
  | Özellik sütunları | `props` / `properties` / `context` JSON dizgeleridir; `pageUrl`, `keyword`, `referrer`, `channel` (veya `sourceChannel`), `campaign`, `deviceType`, `os` bağımsız sütunlar olarak verilebilir ve içe aktarım sırasında otomatik olarak `context` içine birleştirilir |
  | Kodlama | Excel/Windows çıktılarındaki ilk sütun BOM karakteri otomatik temizlenir; satır sonları ve tırnak işaretleri standart CSV kaçış kurallarına uyar |
  | Demo verisi | Resmi sentetik demo betiğinin yazdığı veriler eventUid alanında `demo-` önekini taşır; farklı günlerde yeniden oynatmadan önce eski verileri öneke göre temizleyin, aksi takdirde veriler üst üste biner |

Analiz sayfası "Profilleme ve Analiz → Veri Analizi" altında yer alır ve Veri İçe Aktarma, Kullanım Özeti, Sayfalar ve Arama,
Yol Analizi, Dönüşüm Hunisi, Sürekli Kullanım, Aktiflik Analizi, Kullanım Ayrıntıları, Özel Analiz ve Gerçek Zamanlı Pano olmak üzere on sekmeden oluşur
(2026-10-28 tek kaynak dönüşümünden sonra "sistem kullanımı" tanımına göre hesaplanır; sayfa görüntüleme türündeki metrikler yalnızca sayfa izleme entegrasyonu bulunan veriler için değer üretir).

## 6. Özelleştirme Rehberi: Profillemeyi İşinize Uyarlama (Üç Katmanlı Yol)

Profilleme hesaplama mantığını değiştirmek için hafiften derine doğru üç katman bulunur. İhtiyaçların büyük çoğunluğu 1. Katman ile karşılanabilir.

| Neyi Değiştirmek İstiyorsunuz | Hangi Katman | Nereden Yapılır |
|---|---|---|
| Boyutun neyi hesapladığı ve nasıl puanladığı | 1. Katman | Profil Stüdyosu → Boyut Yapılandırması |
| Her boyutun puan ağırlığı | 1. Katman | Profil Stüdyosu → Ağırlık Kuralları (Taslak → Doğrulama → Etki Değerlendirmesi → Yayınlama) |
| Hedef kitle seçme koşulları | 1. Katman | Profilleme → Segmentler (Kural Tabanlı Segmentasyon / Statik Liste) |
| Huni adımları, özel analiz | 1. Katman | Veri Analizi → Huni Yönetimi / Özel Analiz |
| Boyut + ağırlık + segment + huniden oluşan tam set | 2. Katman | Profil Stüdyosu → Senaryo Şablonları (Uygula / İçe Aktar / Dışa Aktar) |
| Olay toplama operatörleriyle ifade edilemeyen hesaplama mantığı | 3. Katman | Java yazın: `DimensionStrategy` genişletme noktası |

### 1. Katman: Kod Yazmadan Yapılandırma Değişikliği

Tek satır kod yazmadan doğrudan arayüz üzerinden yapılandırın:

- **Boyut = metrik tanımı**. Stüdyo → Boyut Yapılandırması altında yeni bir EVENT_AGG boyutu oluşturun: operatörü seçin
  (Sayım / Tekil Sayım / Toplam / Ortalama / Oran / Son Değer) → olay adını ve özellik anahtarını bağlayın → puanlama yöntemini belirleyin
  (doğrusal aralık veya kademeli dilimler). Oluşturma penceresindeki tek boyutlu şablonlara tıklayarak tüm alanları tek seferde önceden doldurabilirsiniz.
- **Ağırlık = sürümlü formül**. Ağırlık değişiklikleri taslak akışıyla ilerler: Kaydet → Doğrula (tüm etkin boyutları kapsamalı ve toplamı 1 olmalıdır) →
  Etki Değerlendirmesi (kaç öznenin puanının değişeceği) → Yayınla. Yayınlama işlemi geçmiş verileri kendiliğinden yeniden hesaplamaz; yeni ağırlıklar ancak yeniden hesaplama tetiklendikten sonra anlık görüntülere yansır.
- **Segment koşul alanı beyaz listesi**: `totalScore` / `eventCount` / `lastEventDays` /
  `dimension.<boyutKodu>` / `property.<ozellikAnahtari>` / `tag.<kod>.<anahtar>`; eşittir/büyüktür/içerir gibi karşılaştırma operatörleri desteklenir,
  keyfi SQL desteklenmez—kurallar yalnızca uygulama katmanında aday kümesi üzerinde değerlendirilir ve doğal olarak SQL enjeksiyonuna karşı korumalıdır.
  **Not**: `dimension.<boyutKodu>`, iş alanındaki ham değeri değil, ilgili boyutun **0~100 arası normalize edilmiş puanını** alır—
  "ortalama sepet tutarı ≥ 300 CNY" koşuluna göre kitle seçmek istiyorsanız, 300 CNY değerini ilgili boyutun puanlama aralığına göre puan eşiğine dönüştürerek girmelisiniz.

### 2. Katman: Şablon JSON'ı (İçe/Dışa Aktarma ve Paylaşım)

Stüdyo → Senaryo Şablonları altında 7 yerleşik önerilen senaryo sunulur (Dahili İş Birliği Benimsenmesi önerilen varsayılandır; ayrıca Perakende Mağazacılık,
Yemek Sipariş Platformu, Kültür Turizmi ve Gezi Noktaları, Topluluk İçeriği, SaaS Araçları ve MES Operatörleri bulunur). Her biri "Boyut + Ağırlık + Segment +
Huni" dörtlüsünü eksiksiz içerir:

- **Üzerine yazmadan uygulama**: Aynı koda sahip boyutlar / segmentler / huniler atlanır; ağırlıklar yalnızca taslak olarak oluşturulur ve puanlamayı ancak "Ağırlık Kuralları" ekranından kontrol edilip yayınlandıktan sonra etkiler.
- **Olay adları örnektir**: Sektör şablonlarındaki olay adları (örn. `order.paid`) genel örneklerdir; şablonu uyguladıktan sonra bunları
  [Entegrasyon Rehberi](profile-integration.tr.md) uyarınca kendi işinizin gerçek olay adlarıyla değiştirmelisiniz.
- **Dışa Aktar → Düzenle → İçe Aktar**: Herhangi bir şablon JSON dosyası olarak dışa aktarılabilir, düzenlendikten (veya bir iş arkadaşınıza düzenletildikten) sonra
  "Şablonlarım" altından içe aktarılabilir; içe aktarıldığı anda kiracı genelinde paylaşıma açılır.

Şablon JSON yapısı (dışa aktarılan dosya bu biçimdedir; aşağıda **eksiksiz ve içe aktarılabilir** minimal bir şablon yer almaktadır—ağırlıklar
tüm boyutları kapsamalı ve toplamı ≈1 olmalı, huni en az 2 adım içermeli ve segment eşikleri puan bazında verilmelidir):

```json
{
  "code": "my_retail",
  "name": "Perakende Şablonum",
  "scenario": "Perakende Mağazası",
  "description": "Sık alışveriş yapan, daha yüksek sepet tutarına sahip ve daha az iade eden müşteriler yüksek puan alır. Olay adlarını mağazanızın gerçek olaylarıyla değiştirin.",
  "dimensions": [
    {
      "dimCode": "purchase_frequency",
      "dimName": "Satın Alma Sıklığı",
      "calcMode": "EVENT_AGG",
      "calcConfig": {
        "score": { "type": "linear", "lo": 0, "hi": 20, "direction": "higher" },
        "metric": { "operator": "COUNT", "target": { "eventType": "order.paid" } },
        "window": { "type": "rolling", "days": 90 },
        "missing": "zero"
      },
      "scoreMax": 100,
      "sortOrder": 1
    },
    {
      "dimCode": "my_avg_order",
      "dimName": "Ortalama Sepet Tutarı",
      "calcMode": "EVENT_AGG",
      "calcConfig": {
        "score": { "type": "linear", "lo": 50, "hi": 500, "direction": "higher" },
        "metric": { "operator": "AVG", "prop": "amount", "target": { "eventType": "order.paid" } },
        "window": { "type": "all" },
        "missing": "neutral"
      },
      "scoreMax": 100,
      "sortOrder": 2
    }
  ],
  "weights": { "purchase_frequency": 0.5, "my_avg_order": 0.5 },
  "segments": [
    {
      "segmentCode": "high_value",
      "segmentName": "Yüksek Değerli Müşteriler",
      "description": "Sepet tutarı boyut puanı >= 56, yaklaşık >= 300 para birimine karşılık gelir (dimension.* 0~100 puanını değerlendirir)",
      "ruleConfig": {
        "match": "ALL",
        "conditions": [{ "field": "dimension.my_avg_order", "op": "GTE", "value": 56 }]
      }
    }
  ],
  "funnels": [
    {
      "funnelCode": "mall_conversion",
      "funnelName": "Gezinme ve Sipariş",
      "steps": [
        { "eventName": "page_view", "name": "Ürünü Görüntüle" },
        { "eventName": "cart.add", "name": "Sepete Ekle" },
        { "eventName": "order.paid", "name": "Siparişi Öde" }
      ],
      "windowDays": 7
    }
  ]
}
```

İçe aktarma doğrulaması şu hatalı şablonları engeller: harfle başlamayan kodlar / ağırlık toplamının 1 olmaması, eksik boyut ağırlığı veya var olmayan
boyuta referans verilmesi / boyutta yalnızca `EVENT_AGG` türüne izin verilmesi (STRATEGY ana ortamdaki Bean'lere referans verir, taşınamaz) /
boyut adının 100 karakteri aşması veya scoreMax değerinin 1~1000 aralığı dışında olması / segment alanının beyaz listede bulunmaması / huni adım sayısının 2~10 aralığı dışında veya
pencere gün sayısının 1~90 aralığı dışında olması / şablon tanımının 256 KB boyutunu aşması.

Yetki açıklaması: Uygula/İçe Aktar/Sil düğmeleri `profile:scenario:edit` yetkisini kullanır—bu işlem boyut, ağırlık,
segment ve huni olmak üzere dört yapılandırma türünü tek seferde önceden doldurduğundan, bu yetkiyi vermek dört yapılandırma türünün tamamı için düzenleme erişimi vermek anlamına gelir; lütfen yalnızca
profilleme yapılandırmasından sorumlu yöneticilere tanımlayın.

### 3. Katman: Kod Genişletme Noktaları

Olay toplamanın ifade edemediği hesaplama mantığı için Java kodu yazın. İlk ikisi kaydedildiği anda kullanıma hazır Spring Bean'leridir; üçüncüsü motorun dahili
merkezi sorgu arayüzüdür (değiştirmek için motor koduna müdahale gerekir). Üçü de salt okunurdur ve tablolara yazmaz:

1. **`DimensionStrategy`**: Özel boyut operatörü — `source()` / `dimCode()` ve değerlendirme metodunu uygulayın;
   Stüdyo'daki STRATEGY boyutu bunu otomatik olarak keşfeder.
2. **`ProfilePostProcessor`**: Anlık görüntü veritabanına yazıldıktan **sonra** çalışan geri çağrı — yeni anlık görüntünün etiket alanlarında ek zenginleştirme yapar
   (örneğin harici bir sistemden seviye bilgisini geri doldurma); puanlar ve toplam puan bu aşamada kesinleşmiştir ve arayüz sözleşmesi gereği değiştirilmez.
3. **`EventQueryPort`**: Motorun dahili olay sorgulama portu — strateji sınıflarının olay defterine yönelik sorgularını
   tek bir arayüzde toplar; depolama değiştirilirken veya önbellek eklenirken `ProfileScoreEngine` içindeki adaptör uygulaması güncellenir.

```java
@Component
public class LoyaltyDimension implements DimensionStrategy {

    @Override
    public String source() { return ProfileSources.UNIFIED; }

    @Override
    public String dimCode() { return "loyalty"; }

    @Override
    public DimensionResult calc(DimensionContext ctx) {
        // Salt okunur: ctx bu özne için olay sorgularını sağlar; tablo yazımı yasaktır
        // İstisnalar motor tarafından yakalanır ve diğer boyutları kesmeden boyutun missing politikasına göre işlenir
        DimensionResult result = new DimensionResult();
        result.setScore(java.math.BigDecimal.valueOf(80));
        result.getTags().put("basis", "Son 90 günde kesintisiz aktif");
        return result;
    }
}
```

Yazdıktan sonra Stüdyo'da buna işaret eden bir STRATEGY boyutu oluşturmanız yeterlidir; geri kalan her şey (ağırlıklar, yayınlama, yeniden hesaplama) standart boyutlarla tamamen aynıdır.
