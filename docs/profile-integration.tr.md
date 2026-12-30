[中文](profile-integration.md) | [English](profile-integration.en.md) | **Türkçe**

# Profil Entegrasyon Kılavuzu (10 Dakikalık Sürüm)

> Bu belge, "iş sisteminizi profil sistemine nasıl entegre edeceğiniz" konusundaki **tek doğruluk kaynağıdır**. Sistemde yerleşik bulunan "Görev Yönlendirme" demo modülü (`ruoyi-modules/ruoyi-mission`) resmi referans uygulamasıdır ve yaklaşımı bu belgeyle aynıdır; ancak erken dönem kodu olduğundan olay adı setter metodu hâlâ eski `setEventType` adını kullanır ve kimliğin ilk bölümü modül adını içermez—yeni entegrasyonları bu belgeye göre yazın (`setEventName` + modül adı öneki), demoyu yalnızca yapısal referans olarak kullanın.
>
> Geçerlilik: Mevcut sürüm (**tek kaynak kuralı yürürlüktedir**: `source` alanı geriye dönük uyumluluk için korunmuştur; herhangi bir değer gönderseniz de göndermeseniz de motor tarafından tek merkezde toplanır, çağıran kodunuz nasıl yazılırsa yazılsın veritabanına kaydedilir).

## 0. 10 Dakika İçinde Ne Yapacaksınız

İş kodunuza bir "olay bildirimi" sınıfı ekleyip kritik bir işlem gerçekleştiğinde tek satırlık bir metot çağıracaksınız. **Başarı ölçütü**: Bir iş aksiyonunu tetikledikten sonra "Kullanıcı Profili" sayfasını açtığınızda birkaç saniye içinde bu özneyi (kişi/sipariş/iş emri) görebilmeniz ve içine tıkladığınızda ilgili olayı görüntüleyebilmenizdir.

Ön koşul: İş kodunuzun SmartDock ile aynı arka uç projesinde yer alması gerekir (aşağıdaki Bölüm 2); Java kullanmıyorsanız veya kod yazmak istemiyorsanız Bölüm 10'daki CSV içe aktarma adımlarını izleyin.

## 1. Ana Örnek: Yerleşik "Görev Yönlendirme" Demosundan Uyarlayın

Yerleşik demo modülü `ruoyi-mission` (çoklu görev yönlendirme toplama demosu) doğrudan örnek alıp uyarlamanız için hazırlanmıştır; şu üç dosyayı anladığınızda aynı yapıyı birebir uygulayabilirsiniz:

| Neye Bakmalı | Hangi Dosyayı Açmalı | Ne Öğrenmeli |
|---|---|---|
| Enjeksiyon ve çağrı | `ruoyi-mission/.../service/TaskService.java` | Yapıcı üzerinden `ProfileEventPublisher` enjeksiyonu, iş metotlarında olay gönderimi, hata durumunda iş akışını engellemeden yalnızca günlük kaydı tutma |
| Olay alanlarını doldurma | Aynı dosya, `publish()` civarı | Nokta ayrımlı küçük harfli olay adı, sayısal özelliklere sayı yazma, görünen ad için yedek değer |
| Kimlik belirleme | `ruoyi-profile-engine/.../ProfileUids.java` | Üç parçalı / dört parçalı idempotent kimlik yapısı (Bölüm 5) |

## 2. Modül Bağlamanın Beş Adımı (Yeni İş Modülü Oluşturanlar İçin Zorunlu Okuma)

1. `backend/ruoyi-modules/pom.xml` içindeki modül listesine modül adınızı içeren bir satır ekleyin;
2. Modülünüzün POM bağımlılıklarını `ruoyi-mission/pom.xml` ile aynı yapmanız yeterlidir—bu yapı `org.dromara:ruoyi-profile-engine` satırını **zaten içerir** (sürüm üst proje tarafından merkezi olarak yönetilir); kendi POM dosyanızı oluştururken olduğu gibi kopyalayın ve mükerrer bildirim yapmayın;
3. `backend/ruoyi-admin/pom.xml` içine modülünüzün bağımlılığını ekleyin. **Bu satır eklenmezse modül kurulum paketine dahil edilmez ve herhangi bir hata verilmez**;
4. **Paket adı kırmızı çizgisi**: Kod mutlaka `com.smartdock.<modul_adiniz>` paketi altında yer almalıdır. Başlangıç taraması ve veritabanı eşleme taraması bu öneke göre sabit kodlanmıştır; paket adının yanlış verilmesi işlevlerin sessizce devre dışı kalması demektir;
5. Service sınıfınıza `ProfileEventPublisher` enjekte edin (standart Spring arayüzü, yapıcı enjeksiyonu ile) ve Bölüm 3'e göre olay gönderin.

## 3. İlk Olayı Gönderme (Tam Sınıf Yapıştırılıp Derlenebilir; import Bölümü Atlanmıştır—lombok ve profile-engine Bağımlılıkları Aynı Projede Mevcuttur)

```java
@Slf4j
@RequiredArgsConstructor
@Service
public class BizEventReporter {

    private final ProfileEventPublisher eventPublisher;  // Tek giriş noktası

    /** Temel bir iş eylemi gerçekleştiğinde tek satır çağırın: reporter.onOrderPaid(orderNo, userId, amountFen, "wxpay") */
    public void onOrderPaid(String orderNo, Long userId, int amountFen, String channel) {
        ProfileEventBo e = new ProfileEventBo();
        e.setSource("myapp");            // İsteğe bağlı: tek kaynak kipinde motor tüm kaynakları yerleşik kaynakta birleştirir
        e.setEventName("order.paid");    // Nokta ile ayrılmış küçük harf: varlik.eylem
        e.setEventUid(ProfileUids.uid("myapp.order", "paid", orderNo)); // İlk parça modül adını taşır (Bölüm 5)
        e.setSubjectType("member");      // Özne türü (bkz. Bölüm 6); iç personel için "user" (varsayılan)
        e.setSubjectId(String.valueOf(userId));
        e.setOccurredTime(new Date());   // İsteğe bağlı, varsayılan=şimdi
        e.getProps().put("amountFen", amountFen);  // Sayılar mutlaka sayısal tipte olmalıdır, metin değil
        e.getProps().put("payChannel", channel);
        try {
            eventPublisher.publish(e);   // false = yinelenen UID eşgüçlü olarak atlandı, hata değildir;
                                         // @Transactional içinde true = kabul edildi (dış işlem onaylandıktan sonra yazılır/tekilleştirilir);
                                         // kayıt bazlı mutabakat (yazıldı/yineleme/hata) için publishBatchDetailed kullanın
        } catch (Exception ex) {
            log.warn("[MyApp] Profil olayı gönderilemedi {}: {}", e.getEventUid(), ex.getMessage()); // İş akışını engellemez
        }
    }
}
```

## 4. Tek Tabloda Olay Alanları

| Alan | Zorunlu | Üst Sınır | Açıklama |
|---|---|---|---|
| `source` | Hayır | — | Uyumluluk için korunur: motor tek merkezde toplar, gönderilen her değer yerleşik kaynağa yönlendirilir |
| `eventName` | Evet (eventType ile ikisinden biri) | 64 karakter | Nokta ayrımlı küçük harf `varlik.eylem`; **yalnızca bunu doldurun**, `eventType` eski addır, kullanmayın |
| `eventUid` | Evet | 128 karakter | İdempotent kimlik, Bölüm 5 |
| `subjectId` | Evet | 64 karakter | Özne kimliği (string) |
| `subjectType` | Hayır (varsayılan: user) | 32 karakter | Boşluksuz tamamı küçük harf: user/member/order/operator… |
| `subjectName` | Hayır | 128 karakter | Görünen ad; belirtilmezse yedek olarak traits kullanılır |
| `occurredTime` | Hayır | — | Belirtilmezse = şu an |
| `props` | Hayır | — | İş özellikleri; **sayısal değerler için sayı, mantıksal değerler için 1/0 kullanın**; anahtar adlarında İngilizce camelCase kullanın |
| `context` / `traits` / `identifiers` | Hayır | — | Ortam bilgileri / özne statik özellikleri / güçlü tanımlayıcılar (e-posta ve telefon için karmalanmış tanımlayıcı kullanın) |

## 5. Olay Kimliği Nasıl Belirlenir (En Önemli Bölüm)

Kimlik, "aynı olayın yalnızca bir kez kaydedilmesini" sağlayan dayanaktır ve üç kuralı vardır: **(1) İlk bölümde her zaman modül adı yer almalıdır** (iki modülün çakışmasını önler); (2) Bir nesne üzerinde bir eylem yalnızca bir kez gerçekleşiyorsa üç parçalı yapı kullanın; (3) Aynı nesne üzerinde aynı eylem birden fazla kez gerçekleşebiliyorsa mutlaka dördüncü bir bölüm (sıra numarası veya zaman damgası) ekleyin.

> Tek kaynak kuralı hatırlatması: `eventUid` **tüm kiracı (tenant) genelinde benzersizdir** (artık kaynağa göre izole edilmez)—farklı modüller arasındaki çakışmayı önlemek tamamen ilk bölümdeki modül adı önekine bağlıdır, buna mutlaka uyun.

| Senaryo | Yazım | Değerlendirme |
|---|---|---|
| Ödeme başarılı (bir sipariş bir kez ödenir) | `myapp.order:paid:NO001` | Doğru (üç parçalı) |
| Aynı müşterinin aynı ürünü sepete iki kez eklemesi | `myapp.cart:added:SKU9:C7-2` | Doğru (dört parçalı, ikisi de gerçek davranıştır) |
| Yukarıdaki örnekte kolaya kaçıp yalnızca üç parça yazmak | `myapp.cart:added:SKU9` | **Yanlış: ikincisi sessizce yutulur**, profilde her zaman bir eksik görünür ve hata verilmez |
| Kimlik olarak rastgele UUID kullanmak | — | **Yanlış: yeniden deneme/tekrar gönderimde tekilleştirme yapılamaz, aynı olay iki kez kaydedilir** |
| Modül adını eklememek | `order:paid:NO001` | **Yanlış: başka bir modül aynı adı kullandığında çakışır, sonradan gelen yutulur** |

## 6. Olaylar Nasıl Tasarlanır (Her Sisteme Uygulanabilen Genel Dört Adımlı Yöntem)

1. **Özneyi belirleyin**: Kimin veya hangi nesnenin profilini görmek istiyorsunuz? Kurum içi sistemler = çalışan (user); müşteriye dönük sistemler = müşteri (member); aynı anda sipariş/iş emri (order/workorder) için de profil açabilirsiniz, her biri bağımsız hesaplanır;
2. **Temel aksiyonları listeleyin**: Başlangıç için 5–8 aksiyon yeterlidir; "hangi aksiyon kullanıcının sistemi gerçekten kullandığını gösterir" sorusunu netleştirin;
3. **Özellikleri belirleyin**: Her aksiyona 2–5 özellik ekleyin; sayısal olanların tamamına sayı yazın (tutar, adet, dakika sayısı);
4. **Huniyi bağlayın**: Ana akışı oluşturacak 3–4 olay adı seçin (ör. Görüntüleme → Sipariş Verme → Ödeme); entegrasyonu tamamladığınız gün "Veri Analizi → Dönüşüm Hunisi" ekranında grafiği görebilirsiniz.

**Senaryo Hızlı Başvuru Tablosu** (bir kısıtlama değil, başlangıç noktasıdır—her türlü müşteri/iş sistemi dört adımlı yöntemle özelleştirilebilir; "Profil Stüdyosu" yaygın senaryolar için hazır puanlama şablonları sunar, ayrıca tamamen sıfırdan da oluşturabilirsiniz):

| Senaryo | Özne Türü | Temel Olay Referansı |
|---|---|---|
| İç iş birliği / ofis | user (çalışan) | Giriş başarılı · Belge yayınlama · Onay gönderimi · Onay kabulü |
| Perakende e-ticaret | member (müşteri) + order | Ürün detayı görüntüleme · Sepete ekleme · Sipariş verme · Ödeme |
| Yemek siparişi / paket servis | member (kullanıcı) + order | Gezinme · Sipariş verme · Ödeme · Teslimat onayı · Değerlendirme gönderimi |
| Kültür ve turizm noktaları | member (ziyaretçi) + ticket | Gezinme · Bilet satın alma · Giriş yapma · İkincil harcama · Değerlendirme gönderimi |
| Topluluk / içerik | member (kullanıcı) + post | Gezinme · Yayınlama · Yorum yapma · Beğenme · Kaydetme |
| SaaS araçları | user (üye) | Giriş başarılı · Temel özellik kullanımı · İş arkadaşı davet etme · Veri dışa aktarma |
| MES / üretim | operator (operatör) + workorder | İş başlangıç bildirimi · İş bitiş bildirimi · Kalite kontrol gönderimi |

> Tek bir kritik nokta: Bir olayın yalnızca tek bir öznesi vardır. Örneğin kalite kontrol olayında özne = kalite kontrol görevlisidir, iş emri numarası ise özelliklere yazılır; iş emrine göre analiz yapmak istediğinizde özelliğe göre gruplama kullanırsınız.

## 7. Gönderdikten Sonra Nerede Kontrol Edilir (Üç Doğrulama Yolu)

1. **Profil sayfası** (en hızlısı): Özne birkaç saniye içinde bu olayla birlikte görünür; puan gösteriliyorsa yaklaşık 2 saniye içinde yenilenir (olay, otomatik yeniden hesaplamayı tetikler);
2. **Test Gönderimi sayfası**: Önce biçimi doğrulamak isterseniz "Sistem → Çalışma İzleme → Motor Operasyonları → Motor Yönetimi → Test Gönderimi" ekranına bir JSON olay dizisi yapıştırıp tek bir kayıt gönderin, ardından "Sonucu Profil Sayfasında Gör" düğmesine tıklayın;
3. **Veritabanı sorgusu**: `SELECT event_name, subject_id, occurred_time FROM profile_event WHERE event_uid LIKE 'myapp.%' ORDER BY occurred_time DESC;`

## 8. Sık Yapılan Hatalar Tablosu

| Tuzak | Yanlış Kullanım | Sonuç | Doğru Yaklaşım |
|---|---|---|---|
| Arka plan görevlerinde olay gönderme | Zamanlanmış görevlerde / mesaj dinleyicilerinde doğrudan publish çağırma | Kaydın tamamı reddedilir (kiracı işareti eksik), yalnızca tek satır günlük kaydı kalır | Göndermeden önce `TenantHelper.dynamic(kiraciNo, () -> ...)` ile sarmalayın (bkz. `RiskBehaviorSinkAdapter` kullanımına) |
| Kimlik çakışması | İki modülün de `order:paid:1` kullanması | Sonradan gelen sessizce yutulur | Kimliğin ilk bölümüne modül adını ekleyin |
| Sayısal değeri metin olarak yazma | `props.put("amount","99.9 TRY")` | Puan hesaplanırken hata vermeden atlanır | Sayı gönderin; birimli değerleri kendiniz dönüştürün |
| Özne türünde büyük/küçük harf karışımı | "Member" / " member " karışık gönderme | Aynı kişi birden fazla özneye bölünür | Standart olarak küçük harf ve boşluksuz yazın; sabit tanımlamanız önerilir |
| Yeni ve eski alanı birlikte doldurma | eventName ve eventType alanlarına farklı değerler yazma | Üç alt sistemin her biri farklı alanı tanır, veriler bazen görünür bazen kaybolur | Yalnızca eventName alanını doldurun |
| Tekrarlı CSV içe aktarma | Kimlik sütunu olmayan aynı dosyayı iki kez içe aktarma | Her seferinde yeni kimlik üretilir, veriler çift sayılır | CSV'ye eventUid sütunu ekleyin veya yalnızca bir kez içe aktarın |

## 9. Puanlama İstiyorsanız: 50 Puan Gerçeği

Olaylar gönderildikten sonra Profil sayfasında **özne anında görünür** (bu adım gerçekten sıfır yapılandırma gerektirir). Ancak **puanlama kuralları yapılandırılmadığında herkes nötr 50 puan alır**—bu ne otomatik puanlamadır ne de bir hatadır. İyi ile kötüyü ayırt eden puanlar elde etmek için:

1. "Profil Stüdyosu"na giderek yeni bir boyut oluşturun, şablon kartlarından (Aktiflik / Tamamlama Oranı / İçerik Tüketimi / Kayıp Riski) birini seçip tek tıkla ön doldurun ve şablondaki örnek olay adlarını kendi olay adlarınızla değiştirin;
2. Ağırlıkları ayarlayıp yayınlayın → yeniden hesaplamayı tetikleyin → yaklaşık 2 saniye içinde puanlar güncellenir.

> **Açıklama**: Puanlama ölçütleri yapılandırılmadığında Profil sayfasında açıkça "Puanlama kuralı yapılandırılmadı" ibaresi yer alır; 50 puan yalnızca bir yer tutucudur ve düşük puan inceleme kuyruğuna **girmez** (eski sürümlerde kuyruğu doldurma sorunu düzeltilmiştir)—dolayısıyla gönül rahatlığıyla önce olayları bağlayıp kuralları daha sonra yapılandırabilirsiniz.

## 10. Java Yazmadan Veri Aktarma

"Veri Analizi → Veri İçe Aktarma" ekranına CSV yapıştırın: başlık satırı mutlaka `eventName` içermelidir, isteğe bağlı 17 sütun bulunur; tek seferde ≤5000 satır / ≤5MB sınırı vardır; **`eventUid` sütununu eklemeniz önerilir** (eklenmezse her seferinde yeni bir kimlik üretilir ve aynı dosyanın tekrar içe aktarılması verilerin çift sayılmasına neden olur).

## Ek A: Uzunluk ve Adlandırma Kırmızı Çizgileri

eventName ≤64 · eventUid ≤128 · subjectType ≤32 · subjectId ≤64 · anonymousId/sessionId ≤128 · schemaVersion ≤32 (source tek kaynak altında toplandığından doğrulanmaz). Özellik anahtarı adlarında İngilizce camelCase (`^[A-Za-z][A-Za-z0-9_]{0,62}$`) önerilir—olayın veritabanına kaydı sırasında anahtar adı biçimi doğrulanmaz, ancak boyut ve puanlama modeli yapılandırmalarında özellik anahtarlarına bu düzenli ifadeyle (regex) başvurulduğundan kurala uymayan olay özelliklerine orada erişilemez. Uzunluk sınırını aşan alanlar doğrudan hata fırlatılarak reddedilir.

## Ek B: Tek Cümlelik Terimler Sözlüğü

- **Özne**: Profillenen nesne (bir kişi veya bir sipariş), `subjectType + subjectId` ile tekil olarak belirlenir;
- **Olay**: Öznenin gerçekleştirdiği bir eylem; append-only yani yalnızca eklenir, değiştirilmez—hatalı kayıtlar ancak yeni olaylarla hesaplama kuralları üzerinden ezilerek düzeltilebilir;
- **Özellikler (props)**: Olayın iş detaylarıdır; sayısal olanlar puan hesaplamasında kullanılır.

## Ek C: Derinlemesine Özelleştirme

Profil motoru yapılandırma güdümlüdür: boyutlar, ağırlıklar, segmentler ve özel analizlerin tamamı kod yazmadan yapılır; ileri düzey genişletme noktaları (özel boyut operatörü, olay son işleyicisi ve dış sorgu uç noktası olmak üzere üç Spring Bean arayüzü) için [profile-engine.md](profile-engine.tr.md) belgesinin genişletme noktaları bölümüne bakın; puanlama şablonları içe/dışa aktarma ve paylaşımı destekler (şablon kitaplığı için Profil Stüdyosu'na bakın).
