[中文](design-decisions.md) | [English](design-decisions.en.md) | **Türkçe**

# Tasarım Ödünleşimleri

> Bu belge tek bir soruyu yanıtlar: **Neden başka bir yaklaşım yerine şu anki yöntem tercih edildi?**
>
> Sistemin nasıl kullanılacağını öğretmez (bu, [Kullanım Kılavuzu](usage.tr.md) kapsamındadır) ve kodun nerede olduğunu anlatmaz (bu da [Mimari Tasarım](architecture.tr.md) kapsamındadır).
> Buradaki her madde oturmuş bir kuraldır; herhangi birini değiştirmek veri hatlarını veya dış sözleşmeleri etkiler.
>
> **Esas olan koddur.** Bu belge tasarım niyetini açıklar; uygulamayla çelişen bir nokta olursa kod ve testler esas alınmalıdır. Böyle durumlarda issue açmaktan çekinmeyin.

---

## 1. İş Olayları Tek Bir Giriş Noktasından Geçer

**Mevcut Durum**: Profilleme motoruna veri besleyen herhangi bir iş modülü yalnızca [`ProfileEventPublisher`](../backend/ruoyi-modules/ruoyi-profile-engine/src/main/java/com/smartdock/profile/ProfileEventPublisher.java) çağrısı yapar; doğrudan `profile_event` tablosuna yazmaz.

**Neden**: Olaylar, tüm profilleme ve analitik sisteminin tek doğruluk kaynağıdır. Her modülün tabloya doğrudan kayıt eklemesine izin verilirse idempotency kontrolü, kimlik birleştirme, oturum yeniden oluşturma ve toplulaştırma tetikleme olmak üzere dört kritik işlem kod tabanının farklı yerlerine dağılır; bir sorun çıktığında "veriyi kimin bozduğunu" tespit etmek imkansız hale gelir. Tek bir cephe (facade) altında toplandığında bu dört işlem yalnızca tek bir yerde gerçekleşir.

**Bedeli**: Cephe yoğun kullanılan kritik bir yol (hot path) haline gelir ve üzerinde yapılacak her değişiklikte tüm çağıranların dikkate alınması gerekir; iş modülleri de "istediğim gibi tabloya yazarım" özgürlüğünü kaybeder.

**Değiştirmeden Önce Okuyun**: Performans gerekçesiyle bile olsa hiçbir iş modülüne "doğrudan tabloya yazma" ayrıcalığı açmayın. Toplu gönderim gerekiyorsa `publishBatchDetailed` kullanın.

---

## 2. Tekrarlı Gönderimler Hata Vermez, `false` Döndürür

**Mevcut Durum**: `(tenant, source, eventUid)` üçlüsü zaten mevcut olduğunda aynı olayın tekrar gönderilmesi **istisna (exception) fırlatmaz**, `false` döndürür.

**Neden**: Olaylar iş sistemlerinden gelir; yeniden denemeler, telafi gönderimleri ve üst akış (upstream) mesajlarının tekrar iletilmesi olağan durumlardır. Tekrarlı gönderim hata verseydi iş tarafı karmaşık bir "önce sorgula sonra yaz" mantığı kurmak zorunda kalırdı ki bu kontrolün kendisi de atomik olmazdı. Idempotency mantığını motorun içine aldığımızda iş tarafının yalnızca `eventUid` değerinin kararlılığını sağlaması yeterli olur.

**Bedeli**: `false` "başarısız oldu" değil, "daha önce kabul edildi" anlamına gelir. Çağıran taraf bunu hata olarak ele alırsa yanlış karar verir.

**Değiştirmeden Önce Okuyun**: `false` bir istisna değildir; buna dayanarak iş transaction'larını geri almayın (rollback yapmayın). Kesin mutabakat gerektiğinde hangi kayıtların mükerrer olduğunu tek tek bildiren `publishBatchDetailed` yöntemini kullanın.

---

## 3. Paylaşılan Tarayıcıda Hesap Değiştirmek Diğer Kullanıcının Kimliğini Taşımaz

**Mevcut Durum**: Anonim kimlik (ID) ile giriş yapmış kullanıcı öznesi [`ProfileIdentityService`](../backend/ruoyi-modules/ruoyi-profile-engine/src/main/java/com/smartdock/profile/identity/ProfileIdentityService.java) üzerinden birleştirilir. Aynı tarayıcıda önce A giriş yapıp ardından B giriş yaptığında sistem yalnızca **yeni bir anonim bağlantı ekler**; A'nın geçmişini B'ye taşımaz.

**Neden**: Bu, veri doğruluğunun alt sınırıdır. Evde ortak kullanılan bilgisayarlar, şirketteki ortak terminaller ve test makineleri gerçek hayatta mevcuttur. Geçmiş veriler "şu an giriş yapmış kişiye" göre geriye dönük doldurulursa B durup dururken A'nın davranışlarını miras alır, A'nın profili ise sıfırlanır—her iki kullanıcı için de geri döndürülemez biçimde hatalı veri oluşur.

**Bedeli**: Aynı kişinin anonim dönemdeki davranışları her zaman otomatik olarak kendi hesabına bağlanamayabilir (açık bir eşleştirme yapılıp yapılmadığına bağlıdır); ancak eksik eşleştirme, yanlış eşleştirmeden iyidir.

**Değiştirmeden Önce Okuyun**: Analitik kuralları **öncelikle giriş yapmış kullanıcıyı esas alır**. Anonim bağlantılar yalnızca tamamlayıcıdır; tersine dönüp doğrulanmış kimliği ezemez.

---

## 4. Oturumlar Nasıl Bölünür

**Mevcut Durum**: Açıkça `sessionId` iletildiğinde bu değer esas alınır; iletilmediğinde **30 dakikalık** hareketsizlik süresine göre bölümleme yapılır (`AnalyticsSessionizer.SESSION_GAP_MS`). Örtük oturumun anahtarı **ilk olaya sabitlenir** ve sonraki olaylar oturumun aidiyetini değiştirmez. Hemen çıkma (bounce) = tek sayfalık oturumdur; ancak **arama yapılan oturumlar hemen çıkma sayılmaz** ve `page_leave` de "ziyarete devam etme" olarak kabul edilmez.

**Neden**: İlk olaya sabitleme yapılmazsa zaman penceresi kaydıkça oturumlar sürekli kimlik değiştirir, aynı davranış dizisi tekrar tekrar farklı oturumlara taşınır ve istatistik sonuçları zamanla değişir—bu, ayıklanması en zor hata türlerinden biridir. Hemen çıkma tanımından aramanın hariç tutulması ise "arama yapıp çıkma" ile "sadece göz atıp çıkma" davranışlarının ürün açısından tamamen farklı anlamlar taşımasındandır.

**Bedeli**: 30 dakika deneyimsel bir değerdir ve her iş senaryosuna uymaz; farklı bir ayrıntı düzeyi gerektiğinde açıkça `sessionId` iletilmelidir.

**Değiştirmeden Önce Okuyun**: Pencere uzunluğunu değiştirmek geçmiş istatistiklerle yeni istatistikleri karşılaştırılamaz hale getirir. Değiştirecekseniz yalnızca sabiti güncellemeyin, tüm geçmiş aralığı yeniden hesaplayın.

---

## 5. Puanlama Modeli Bütünüyle JSON Olarak Saklanır, Her Hesaplama Anlık Görüntüye Yazılır

**Mevcut Durum**: Metrik sistemi → gruplama (binning) → ağırlıklar → seviyeler şeklinde tüm yapılandırma tek parça JSON olarak saklanır; her hesaplama bir anlık görüntü (snapshot) üretir ve bu görüntüler `prev_snapshot_id` ile birbirine zincirlenir. RFM özel bir istisna değil, yalnızca yerleşik bir ön ayardır.

**Neden**: Puanlar zamanla değişir ancak "bu puan o tarihte nasıl hesaplanmıştı" sorusunun geriye dönük izlenebilir olması şarttır. Yalnızca güncel puan saklanırsa bir ay sonra kimse "bu kullanıcı neden 20 puan düştü" sorusunu açıklayamaz. Anlık görüntü saklamak ve bunları zincirlemek, herhangi iki zaman noktası arasında mutabakat yapılabilmesini sağlar.

**Bedeli**: Depolama alanı hesaplama sayısıyla doğrusal olarak büyür; model yapılandırmasını değiştirmek eski ve yeni anlık görüntüleri doğrudan karşılaştırılamaz hale getirir (model sürümünü kaydetmemizin nedeni tam olarak budur).

**Değiştirmeden Önce Okuyun**: Anlık görüntülerin yerine "güncel puanı yerinde güncelleme" yöntemini koymayın. Eğilim (trend) analizi `prev_snapshot_id` zincirine dayanır; zincir koparsa geriye dönüş olmaz.

---

## 6. Segmentlerin İki Biçimi Vardır, Birbirine Karıştırmayın

**Mevcut Durum**: **Kural tabanlı segmentler** (koşul ağacı + anlık önizleme) ile **statik listeler** (CSV / satır satır giriş) bir arada bulunur. Her ikisi de üye değişikliklerinde anlık görüntü bırakır.

**Neden**: Bu iki ihtiyacın doğası birbirinden farklıdır. Kural tabanlı segment "koşulları sağlayanlar kimler" sorusunu yanıtlar ve koşul değiştiğinde liste de değişir; statik liste ise koşullardan bağımsız olarak "isim isim şu grubu istiyorum" demektir. Statik listeyi zorla "koşul eşittir tüm liste" yapısına sokmak hem kullanımı hem de açıklamayı zorlaştırır.

**Bedeli**: Arayüzde iki ayrı giriş noktası bulunur; yeni başlayanlar kolayca yanlış olanı seçebilir.

**Değiştirmeden Önce Okuyun**: Kural tabanlı segment koşullarında profil boyutları kullanılabilir; ancak Analitik Merkezi'ndeki ham metrikleri doğrudan koşul ağacına **sokmayın**—iki tarafın ölçekleri farklıdır (profil boyutları 0–100 arası normalize edilmiş puanlarken, analitik metrikleri ham sayımlardır).

---

## 7. Düşük Puan İncelemesi: Aynı Kişi İçin Tekrar Tekrar Bildirim Üretilmez

**Mevcut Durum**: Puanı eşik değerin altına düşenler inceleme kuyruğuna girer. Operasyon ekibi kaydı onayladıktan veya yoksaydıktan sonra, **puanı daha da düşmediği sürece** aynı kişi için yeniden görev oluşturulmaz.

**Neden**: İnceleme kuyruğu insanların iş yapması içindir, bir alarm duvarı değildir. Aynı durum üst üste üç kez karşılarına çıkarsa operasyon ekibi topluca "Yoksay" düğmesine basmaya başlar ve kuyruk işlevini yitirir.

**Bedeli**: Operasyon ekibi yanlışlıkla "Yoksay" seçerse söz konusu kişi puanı daha da düşene kadar tekrar kuyrukta görünmez—güvence olarak "düşüşün devam etmesi" koşuluna güvenilir.

**Değiştirmeden Önce Okuyun**: Herhangi bir "yeniden kuyruğa alma" kuralı tasarlarken tetikleme koşulunu iyi düşünün; sistemin "her hesaplamada tekrar kuyruğa ekle" davranışına gerilemesine izin vermeyin.

---

## 8. Sisteme Veri Girişinin Yalnızca İki Yolu Vardır

**Mevcut Durum**: İş sistemleri gerçek zamanlı olay beslemek için `ProfileEventPublisher` çağrısı yapar; çevrimdışı veriler ise CSV ile geriye dönük yüklenir. **Üçüncü bir yol yoktur.**

**Neden**: 2026-10 öncesinde bir de "dış web sitelerinden otomatik veri toplama" hattı (toplama betiği + ön uç SDK + site anahtarı) bulunuyordu. Yarattığı sorunlar teknik değildi: veri tanımı kontrol edilemiyordu (neyin ne kadar eksiksiz toplanacağı tamamen dış sayfaya bağlıydı), uyumluluk sınırları belirsizdi ve aynı veri kümesi için iki farklı aidiyet mantığı oluşuyordu. Bu hattın tamamı kaldırıldı; ilgili tablolar, uç noktalar ve menüler tamamen temizlendi.

**Bedeli**: Dış web sitesi verilerini bağlamak isteyenlerin, veriyi dışarıda olaya dönüştürüp öyle göndermesi gerekir. Bu bilinçli olarak konulmuş bir sürtünmedir.

**Değiştirmeden Önce Okuyun**: "Otomatik veri toplama uç noktasını" geri getirmeyin. CSV ile yükleme çevrimdışı senaryoları zaten karşılıyor; gerçek zamanlı senaryolar için olay cephesini kullanın.

---

## 9. Otomatik Toplulaştırma: Debouncing + Pencereyi Sola Kaydırma

**Mevcut Durum**: Olaylar yazıldıktan sonra `debounce_ms` değerine göre (varsayılan **2000ms**) birleştirilerek tetiklenir; ardından oturumlar yeniden oluşturulur (kilitleme + bağımsız transaction), pencere sınırına denk gelen oturumların bölünmemesi için okuma penceresi **30 dakika sola kaydırılır** ve son olarak günlük özetler üretilir.

**Neden**: Olaylar yüksek frekanslı küçük yazma işlemleridir; her yazmada tam hesaplama yapmak veritabanını çökertir. Debouncing bir grup yazma işlemini tek bir hesaplamada birleştirir. Pencerenin sola kaydırılması ise oturumların özet sınırlarını aşabilmesindendir—yalnızca "bugün 00:00'dan sonraki" olaylara bakmak, 23:40'ta başlayan bir oturumu ortadan keser.

**Bedeli**: Olayın veritabanına yazılması ile istatistiklerde görünmesi arasında saniyeler düzeyinde gecikme vardır; pencerenin sola kaydırılması da her yeniden oluşturmada sınır yakınındaki küçük bir dilimin tekrar hesaplanması anlamına gelir ki bu kasıtlı bir mükerrer hesaplamadır.

**Değiştirmeden Önce Okuyun**: Aynı zaman dilimi birden fazla kez hesaplanacağı için yeniden oluşturma işlemi mutlaka idempotent (upsert) olmalıdır.

---

## 10. Ajanlar: İki Ayrı Yapay Zeka Çatısı, Her Biri Kendi Katmanını Yönetir

**Mevcut Durum**: AgentScope **ana hattı** (ReActAgent araç döngüsü, yetki bağlamı, AGUI olay protokolü) yönetirken, Spring AI yalnızca **arka plan görevlerinden** (kullanıcıya doğrudan dönük olmayan model çağrıları) sorumludur.

**Neden**: Ana hat; araç döngüsü, kesinti sonrası devam etme, yetki kapıları ve olay akışı gibi yeteneklerin tamamına ihtiyaç duyar ve bunları AgentScope sağlar. Arka plan görevleri ise yalnızca "modeli bir kez çağırıp sonucu al" mantığıyla çalıştığından hafif yapılı Spring AI çok daha doğrudandır. Tersini yapmak (ana hatta Spring AI kullanmak) araç orkestrasyonunu eksik bırakır; arka planda da AgentScope kullanmak ise gereksiz yere ağır bir araç kullanmak (overkill) olur.

**Bedeli**: İki farklı soyutlama bir arada yaşar; ekibe yeni katılanların "bu kod hangi hatta ait" ayrımını öğrenmesi gerekir.

**Değiştirmeden Önce Okuyun**: Ana hatta Spring AI çağrı biçimlerini karıştırmayın; aksi takdirde yetki bağlamı ve olay bildirimi devre dışı kalır.

Ayrıntılar için bkz. [Ajan Motoru Derinlemesine İnceleme Belgesi](agent-engine.tr.md).

---

## 11. Araç Yüzeyi: Tek Bir Bean, Tam Bir Araç Setidir

**Mevcut Durum**: İş modülü [`BizToolProvider`](../backend/ruoyi-modules/ruoyi-assistant-spi/src/main/java/com/smartdock/assistant/spi/BizToolProvider.java) arayüzünü uygular (arayüz, çerçeve bağımlılığı olmayan saf JDK sözleşme paketindedir) ve Spring Bean olarak kaydeder; böylece araçlar şeması görünür ve çağrılabilir şekilde doğrudan asistana dahil olur.

**Neden**: İş yeteneklerini yapay zekaya açmanın maliyetini en aza indirmek. Her araç eklemede yapılandırma dosyalarını değiştirmek, rota kaydetmek ve elle JSON şeması yazmak gerekseydi ekiplerin büyük çoğunluğu vazgeçerdi. Sözleşme paketinin sıfır bağımlılıkla tasarlanması, onu içe aktaran iş modüllerinin AgentScope sürüm girdabına çekilmesini önler.

**Bedeli**: Araç sayısı arttıkça modelin doğru aracı seçmesi zorlaşır; bunun gruplama, açıklama kalitesi ve yetki kapılarıyla kontrol altında tutulması gerekir.

**Değiştirmeden Önce Okuyun**: Araç yetkileri arayüz yetkileriyle **aynı kaynaktan** beslenmelidir; araçların içine bağımsız bir yetkilendirme katmanı yazmayın. Kullanıcının arayüzde tıklayamadığı bir şeyi asistan da çağıramamalıdır.

---

## 12. Yazma İşlemleri Varsayılan Olarak İnsan Onayı Gerektirir, Çalışma Moduyla Esnetilebilir

**Mevcut Durum**: Varsayılan "Önce Sor" modunda yan etki üreten tüm araç çağrıları (oluşturma, değiştirme, silme) HITL onay kartından geçer ve yalnızca bir insan "İzin Ver" düğmesine tıkladığında çalıştırılır. Giriş çubuğundaki çalışma modu; "Otonom" moda (dosya yazma / düzenleme doğrudan çalışır, otomatik yedeklenir ve geri alınabilir; diğer yazma işlemlerinde aynı kategori bir kez sorulduktan sonra tekrar sorulmaz), "Plan" moduna (önce plan sunulur, onaylanmadan yazma işlemi yapılmaz) veya "Tam Erişim" moduna (her zaman onay kartı açan `write_file` / `edit_file` / `list_files` / `doc_toolbox` / `execute` dışındaki tüm yazma sınıfı araçlara otomatik izin verilir; açmadan önce risk onay kutusunun işaretlenmesi gerekir) geçirilebilir. Eski modlar olan `fileauto` (yalnızca dosya yazma / düzenlemeyi serbest bırakır), `once` (aynı araç adı bir kez onaylandıktan sonra izin verir) ve `auto` (Tam Erişim moduyla aynı sınırda) uyumluluğunu korumaktadır.

**Neden**: Model çıktılarının doğruluğu garanti edilemez ve yazma işlemleri kolayca geri alınamaz. Onayı çalıştırma öncesine koymak, "geri döndürülemez" işlemleri "iptal edilebilir" hale getirmenin tek düşük maliyetli yoludur; ancak uzun akışlarda her dosya yazmada kart açılması çalışma ritmini bozduğundan, "daha az onay" davranışı riski kullanıcının üstlendiği açık birer mod olarak sunulmuştur.

**Bedeli**: Fazladan bir tıklama gerektirir ve uzun iş akışlarında ritmi kesintiye uğratır; esnetilmiş modlara geçildiğinde dosya yazma veya yazma sınıfı araçlardaki hatalı işlemler tek tek engellenmez, ancak otomatik yedekleme ve denetim kayıtları son güvence olarak devrede kalır.

**Değiştirmeden Önce Okuyun**: "Bu işlem zaten güvenli" diyerek onayı atlamayın—güvenlik sınırları modelin davranışına duyulan güvenle değil, yetki sistemiyle ifade edilmelidir. Esnetme yalnızca `AssistantAutonomyHolder` içindeki mevcut modlar üzerinden yapılmalıdır; araçların içinde onay atlayan özel arka kapılar açmayın.

---

## 13. Çoklu Kiracı (Multi-Tenancy): Geçiş Yaptıktan Sonra Eski Durumu Geri Yükleyin

**Mevcut Durum**: Tüm iş tabloları `tenant_id` içerir; kiracılar arası işlemler `TenantHelper` üzerinden yürütülür. Süper yönetici kiracı değiştirdiğinde `TenantHelper.dynamic` semantiği **geçici** geçiş anlamına gelir—süper yöneticinin önceden sahip olduğu geçiş durumunu temizlediği için önce mevcut durum saklanmalı, işlem bitince geri yüklenmelidir.

**Neden**: Çoklu kiracı yapısının varsayılan davranışı "başkasının verisini görememek" olmalıdır. Kiracılar arası erişim gerektiren her nokta bir istisnadır ve istisnalar açık, kısa ömürlü ve denetlenebilir olmalıdır.

**Bedeli**: Elle yazılan SQL sorgularına kiracı eklentisi tarafından otomatik koşul eklenir; "sütun bulunamadı" hatasıyla karşılaşıldığında `@InterceptorIgnore` kullanmak ve kiracı koşulunu sorguya elle eklemek gerekir—bu adım kolayca unutulabilir.

**Değiştirmeden Önce Okuyun**: Kiracı eklentisini devre dışı bıraktığınızda SQL sorgusu kendi kiracı koşulunu mutlaka içermelidir; aksi halde yetkisiz veri okuma açığı doğar.

---

## 14. Yetki Dizgeleri Üç Segmentli Olmalıdır

**Mevcut Durum**: Yetki tanımlayıcıları standart olarak `alan:nesne:eylem` biçiminde yazılır (örneğin `analytics:center:edit`).

**Neden**: Süper yönetici `*:*:*` jokerine (wildcard) sahiptir. İki segmentli biçim (`domain:action`) bu jokerle eşleşmez ve sonuçta normal kullanıcılar erişebilirken süper yönetici yetkisiz kalır—testlerde genellikle standart hesaplar denendiği için bu tür hataları yakalamak çok zordur.

**Bedeli**: Dizgeler uzar; menü SQL'leri yazılırken fazladan bir kez daha kontrol etmek gerekir.

**Değiştirmeden Önce Okuyun**: Yeni yetki eklerken arka uçtaki `@SaCheckPermission`, ön uçtaki `v-hasPermi` ve `sys_menu.perms` olmak üzere üç nokta birbiriyle birebir aynı olmalıdır.

---

## 15. Yapay Zeka Çatısı Bağımlılık Koordinatları: Kendi Yayınlama Aşamamız Bitti, Şimdi Resmi beta2'ye Sabitlendi

**Mevcut Durum**: AgentScope bağımlılıkları resmi `io.agentscope:agentscope-bom:2.1.0-beta2` koordinatlarını kullanır (Maven Central üzerinden çekilebilir). 2026-11-11 ile 2026-12-12 tarihleri arasında kendi yayınladığımız `io.github.ck-ys.agentscope:2.1.0-ckys3` koordinatları kullanılmıştı; 2026-12-12 kararının ardından resmi sürüme geri dönüldü ve `ckys` serisi kullanımdan kaldırıldı (beta2, kendi yayınladığımız sürümdeki güvenlik yamalarını zaten içermektedir; bunlardan `item_key` 2048 maddesi beta2 paketi içinde doğrudan doğrulanmış, diğer ikisi ise dolaylı kanıtlarla teyit edilmiştir).

**Neden**: Üst akış (upstream) 2.1.0 sürümü uzun süre yalnızca geliştirme anlık görüntüleri (SNAPSHOT) ve yayınlanmamış BETA sürümlerinden ibaretken, resmi ama yayınlanmamış koordinatları POM'a sabitlemek depoyu klonlayan herkesin derlemesinin kesin olarak başarısız olması demekti. Üst akış `main` dalını kendimiz derleyip imzalayarak merkezi depoya yayınlamak "derlenebilirlik" sorununu çözen tek yoldu. Resmi beta2 Maven Central üzerinde çözümlenebilir hale gelince bu gerekçe ortadan kalktı; kendi yayınımızı sürdürmek yalnızca "güvenlik yamalarını tek başına sırtlanma" borcu yaratacaktı.

**Bedeli**: Kendi yayınlama hattımız atıl durumda bekliyor; beta aşamasında resmi sürümleri takip etmek yine de geriye dönük uyumsuz değişiklikler getirebileceğinden her yükseltmede tam kapsamlı doğrulama yapılması gerekiyor.

**Değiştirmeden Önce Okuyun**: Yükseltme sırasında yalnızca kök POM içindeki BOM'un tek bir sürüm numarasını değiştirin (altı bağımlılığın `groupId` değeri `io.agentscope` olarak birleştirilmiştir) ve bağımlılık değişiminden sonra mutlaka `clean` çalıştırarak yeniden derleyin (Maven artımlı derlemesi bağımlılık sürümü değişikliklerine bakmaz). Beta aşamasındaki yükseltmeler ayrı bir parti halinde yürütülür: tüm `local` birim testleri + ön uç build + canlı ortam duman testi (smoke test).

---

## 16. Üst Akış Takibi: Güvenlik Yamaları Anında, Rutin Değişiklikler Partiler Halinde

**Mevcut Durum**: Resmi yayınlar takip edilir—güvenlik düzeltmeleri (bağımlılık zafiyetleri, enjeksiyon sorunları vb.) **anında** yükseltilir; rutin hata düzeltmeleri ve iyileştirmeler ise commit commit takip edilmez, **partiler halinde** alınır ve artık kendi yayınımız olan `ckysN` yeniden çıkarılmaz (bu seri 2026-12-12'de sona erdi). Resmi beta sürümleri artık çekilip sabitlenebildiği için resmi GA sürümünü beklemek yükseltme için bir ön koşul değildir.

**Neden**: Üst akışı her commit'te takip etmek, karşılığı alınamayacak bir maliyetle kendimizi üst akışın ayna CI hattına dönüştürmek demektir; öte yandan bir güvenlik yamasını bir ay geciktirmek gerçek bir risktir. Resmi paketler çözümlenebilir hale geldikten sonra kendi yayınımızı sürdürmenin gerekçesi kalmamıştır ve devam ettirmek yalnızca teknik borçtur.

**Bedeli**: Üst akışta parti penceresi içinde düzeltilen hatalar bu depoda en fazla bir parti döngüsü boyunca taşınmaya devam eder; beta aşamasında kırıcı değişiklikler olabileceğinden her yükseltmede tüm kalite kapıları ve canlı duman testleri çalıştırılmalıdır.

**Değiştirmeden Önce Okuyun**: Yükseltme öncesinde tüm `local` birim testleri + ön uç `vite build` + 8090 üzerinde canlı duman testi çalıştırın; beta aşamasındaki yükseltmeleri ayrı bir parti commit'i olarak gönderin, uyarlama listesini ve kalite kapısı metriklerini commit mesajına yazın.

---

## 17. Paket Hijyenini Dosya Taşıyarak Değil, Testlerle Kurala Bağlayın

Yeni kodlar yalnızca `com.smartdock.<alan>.<katman>` içine yazılır; `com.smartdock.assistant.legacy` ise legacy olarak dondurulmuştur (2. partide eski kök paketin tamamının yeniden adlandırılmasıyla oluşmuştur, kayıtlar için `git log` geçmişine bakın; yalnızca mevcut dosyalar düzenlenebilir, yeni dosya eklenemez). Kurallar kod incelemesine (review) değil, `ruoyi-admin` içindeki hata verecek testlere dayanır: satır içi tam nitelikli sınıf adları, Controller dönüş parametresi olarak `R<Map<String,Object>>` kullanımı, Controller'ların doğrudan Mapper'a bağlanması veya dış modül Service'lerini kullanması ve ek olarak legacy kök paketindeki dosya sayısı. Mevcut teknik borç `arch-baseline.json` içinde dondurulmuştur; **yalnızca azalabilir, artamaz ve düzeltildiği halde listede kalan kayıtlar da testi kırmızıya düşürür**.

**Neden**: Bir Controller'ın 594 satıra, en uzun metodun 170 satıra ulaşması ve kodun 97 yerinde paket adının tam nitelikli olarak satır içine yazılması, depoda yanlış yazıldığında kırılacak hiçbir otomatik kontrol olmamasındandı—tek seferlik bir temizlik mutlaka eski haline dönerdi. 191 dosyayı yeni kök pakete taşımak bir-iki haftalık bir diff, paralel çalışma pencerelerinde kesin çakışma ve sıfır çalışma zamanı kazancı demekti; "yeni ekleme yok + mevcut durumu dondurma" yaklaşımı ise kanamayı ilk günden durdurur. Araç olarak Spring Modulith yerine ArchUnit seçildi: bu depodaki `controller / service / domain` ana sınıfın aynı seviyedeki alt paketleridir; Modulith'in `verify()` yapısı bunları birbirine erişimi yasaklanmış modüller olarak görüp daha ilk günden her yeri kırmızıya boyardı. Modulith, modüller gerçekten iş alanlarına (domain) göre ayrıldıktan sonraya bırakılmıştır.

**Bedeli**: Temel çizginin (baseline) ilk sürümünde 586 satır içi tam nitelikli ad + Map döndüren 35 Controller + 183 legacy dosya bulunuyor; temizlik uzun vadeli olup partiler halinde azaltılacak, kısa vadede sıfırlanmayacaktır. İlgisiz bir düzenlemenin tüm listeyi kaydırmaması için temel çizgi satır numarasına göre değil, "dosya / tür / adet" bazında tutulur.

**Değiştirmeden Önce Okuyun**: Değişiklikten sonra `mvn -P local -DskipTests=false -pl ruoyi-admin -am test -Dtest=PackageHygieneTest,LayeringTest` çalıştırın (kök POM varsayılan olarak `skipTests=true` değerindedir; açıkça kapatılmazsa sahte yeşil sonuç verir); bir ihlali düzelttiğinizde `arch-baseline.json` içindeki ilgili satırı silin ve listeye kesinlikle yeni satır eklemeyin. `AssistantStatusController` içindeki 170 satırlık metodun parçalanması henüz yapılmamıştır ve mevcut hali temel çizgide dondurulmuştur.

---

## 18. COLA'nın İsimlerini Değil, Yalnızca Bağımlılık Yönünü Ödünç Alın

Katmanlama yönü COLA'dan ödünç alınmıştır (bağımlılıklar yalnızca içe doğru olabilir ve katmanlar arası geçiş arayüzler üzerinden yapılır); ancak paket adlarında COLA'nın `app / client / adapter / domain` adlandırması yerine Çinli geliştirici ekiplerinin alışkın olduğu `controller / service / domain / mapper / infrastructure` adlandırması korunmuştur.

**Neden**: Ödünç alınan şey "bağımlılık yönü + gateway arayüzüyle sınırları toplama" fikridir ve fikirler isim seçmez; yeniden adlandırma yapmak yaklaşık 600 dosyada sıfır çalışma zamanı kazancıyla saf diff üretmek ve paralel çalışmalarda kesin çakışma yaşamak demektir. COLA'nın kendisi LGPL-2.1 lisanslıdır; yalnızca mimari yapıya salt okunur referans olarak bakılır, kod kopyalamak kesinlikle yasaktır.

**Bedeli**: COLA örneklerini okurken "onların `adapter` dediği ≈ bizim `infrastructure` dediğimiz" şeklinde zihinsel bir çeviri yapmak gerekir; bu eşleştirme herkesin kendi tahminine bırakılmamış, yukarıdaki tabloda (`backend/AGENTS.md` dört katmanlı yerleşim tablosu) sabitlenmiştir.

---

## 19. Asistanın Dosya Yazması: Yalnızca Mevcut Oturum Klasörüne Yazar

**Mevcut Durum**: Oturum dosya araçları iki gruba ayrılır ve her ikisi de yalnızca **mevcut oturum klasörüne** (`<kök>/s/<kiracı>/<kullanıcı>/<oturum>/`) dokunur. Düz metin grubu olan `write_file` / `edit_file` / `list_files`; `md` / `csv` / `json` / `txt` yazar, üzerine yazmadan veya değiştirmeden önce otomatik yedek alır ve her dosya için istenildiğinde geri dönülebilen son 5 sürümü saklar. Belge grubunda ise (2026-12-06 tarihli Dosya Yazma Ana Panosu v1.2 itibarıyla): `doc_toolbox` arka ucun kendi süreci içinde yapıyı inceler / metin okur / sütun düzenler / metin değiştirir / farklı kaydeder; `convert_document` ise PPT / PPTX dosyalarını PDF'e dönüştürmek üzere arka plan işçisine (worker) devreder ve web arayüzünden de oturum klasörüne orijinal dosya yüklenebilir. Onay kartı açılıp açılmayacağını giriş çubuğundaki "Çalışma Modu" belirler: varsayılan "Önce Sor" modunda yazma / düzenleme / dizin listeleme, belge araç kutusu ve betik çalıştırma her seferinde kart açar; "Otonom" mod `write_file` / `edit_file` araçlarını doğrudan serbest bırakır (otomatik yedekli ve geri alınabilir), diğer yazma işlemlerinde aynı kategori bir kez sorulduktan sonra tekrar sormaz; "Plan" modu önce plan sunar, onaydan önce yazma çalıştırmaz; "Tam Erişim" modu her zaman onay kartı açan `write_file` / `edit_file` / `list_files` / `doc_toolbox` / `execute` dışındaki tüm yazma sınıfı araçlara otomatik izin verir (açmadan önce risk onay kutusu işaretlenmelidir). Eski modlar olan `fileauto` / `once` / `auto` uyumluluğunu korur (yalnızca dosya yazma / düzenlemeyi açma / aynı araç adı onaylandıktan sonra izin verme / Tam Erişim moduyla aynı sınır).

**Neden**: Modelin ara sonuçları diske yazıp dosya teslim edebilmesini sağlarken sunucudaki başka hiçbir şeye dokunmasına izin vermemek. Bunun için önce "nereye yazılabileceği" tek bir dizinle sınırlandırılır, ardından dizinin içinde ve dışında katmanlı güvenlik kapıları kurulur: sahiplik (size ait olmayan oturumlar için istisnasız 404) → yol doğrulama (mutlak yollar ve `..` yasaktır) → otomatik yedekleme → kırpma (okuma uç noktası üst sınırı, varsayılan 1 MB, yapılandırılabilir, bkz. Madde 20) → tür kontrolü (uzantı beyaz listesi ve sabitlenmiş yanıt türleri) → önbellek (paylaşılan önbelleğe girmez) → ön uç temizleme (sanitization). Çatının yerleşik dosya sistemi aracıyla karşılaştırma yapıldı: yerleşik araç her yola yazabiliyor, "mevcut oturum" kavramı taşımıyor ve okuma metodu depoda zaten var olan `read_file` ile isim çakışması yaşıyordu; bu yüzden yol kurallarını `read_file` ile ortak kullanacak şekilde kendi aracımızı yazdık.

**Bedeli**: Her oturuma ayrı bir dizin açılması kota yönetimini (tek dosya 10 MB, oturum 50 MB, yedekler dahil kullanıcı başına 500 MB) ve 30 gün erişilmeyen dosyaların otomatik temizlenmesini gerektirir. Belgeler **yerinde değiştirilmez**: belge araç kutusu düzenleme bitince her zaman `"orijinal-ad-değişiklik-açıklaması"` adıyla farklı kaydeder; yüklenen orijinal dosyalar asistan için salt okunurdur. Tek dosya için geçerli 10 MB sınırı dönüştürme çıktıları için de geçerlidir—dönüştürme sonucunda 10 MB'ı aşan PDF'ler oturum klasörüne kaydedilemez, görev yeniden denenmeden doğrudan başarısız sayılır (aynı orijinal dosya tekrar dönüştürüldüğünde yine aynı boyutta çıkacaktır). Sağ panel önizlemesi için bkz. Madde 20.

**Değiştirmeden Önce Okuyun**:
- Yol kuralları tek bir yerde tanımlıdır (`WorkspacePaths`); yazma araçları, okuma araçları ve dosya uç noktalarının tamamı buradan geçmelidir. Başka bir yerde ikinci bir kontrol mantığı yazmayın—iki ayrı kural er ya da geç birbirinden sapar.
- "Senin oturumun değil" ile "oturum mevcut değil" durumları dışarıya ayrım yapılmaksızın 404 döndürür; böylece hangi oturumların var olduğunun yoklanması önlenir.
- Yanıt türü dosya uzantısına göre sabitlenir ve `X-Content-Type-Options: nosniff` başlığı taşır; dosya içerikleri asla paylaşılan önbelleğe girmez.
- Ön uçta dosya içeriği işlenmeden önce mutlaka temizlenmelidir (Markdown'da ham HTML kapatılmalı + DOMPurify uygulanmalıdır); dosya içeriği güvenilmez girdi olarak ele alınır.

---

## 20. Sağ Panel Önizlemesi: Dört Belge Türü Tam Okunur, PPT Arka Uçta PDF'e Dönüştürülür

**Mevcut Durum**: Sağ panelde dosyaya tıklandığında hemen görüntülenir—PDF sayfa sayfa çevrilir, Word mizanpajıyla gösterilir, Excel tablo olarak çizilir (sayfa başına 100 satır), PPT ise önce arka uç tarafından PDF'e dönüştürülüp gösterilir ve üst kısımda "PDF'e dönüştürülerek gösteriliyor, orijinal dosyaya dokunulmadı" bilgisi yer alır. Sağ panel sürüklenerek genişletilebilir (varsayılan 400; üst sınır "ana içerik alanına en az 360px kalması" kısıtına tabidir) ve genişlik yerel cihazda saklanır; mobil görünümde çekmeceye (drawer) dönüşür ve karartılmış alana dokunulduğunda kapanır. Metin / Markdown / CSV / JSON eskisi gibi önizlenir; okuma üst sınırı `assistant.workspace.preview-limit-bytes` tarafından kontrol edilir (varsayılan 1 MB, ortam değişkeniyle ayarlanabilir).

**Neden**:
- **PPT ön uçta işlenmez (render edilmez)**. Mevcut ön uç PPT işleme kütüphanelerinin tamamında lisans tuzakları (ticari / AGPL) vardır; üstelik tarayıcıda PPT çizmek yazı tipleri, asıl slaytlar (master) ve animasyonların eksiksiz desteklenmesini gerektirir. Arka uçta LibreOffice ile tek seferde PDF'e dönüştürüldüğünde ön uç yalnızca PDF formatını tanır; hem kod hem de lisanslama sade kalır.
- **Önizleme bir "tam metin okuyucu" değildir**. Oturum klasöründeki tek dosya sınırı 10 MB olsa da metin önizlemenin amacı "hızlıca göz atmaktır". Üst sınırın koda sabitlenmek yerine yapılandırılabilir olması, farklı kurulumlardaki makine ve ağ koşullarının büyük değişiklik göstermesindendir—daha büyük sınır gerektiğinde kod değiştirmeden yalnızca yapılandırma güncellenir.
- **Büyük dosyalar mizanpajdan önce sadeleştirilir**. Markdown'ın tamamını DOM'a dönüştürmek ve JSON'ın tamamından bileşen ağacı kurmak doğrusal maliyetlidir; 512 KB karakteri aşan içerikler önce düz metin olarak gösterilir ve "okunabiliyor ama tıklayınca donuyor" sorunu önlenir.

**Bedeli**: İhtiyaç anında yüklenen üç ön uç kütüphanesi (`pdfjs-dist` Apache-2.0, `@vue-office/docx` MIT, `@vue-office/excel` MIT) eklenmesini gerektirir; PPT önizlemesi dönüştürme işçisine bağımlıdır ve işçi ayakta değilken yalnızca orijinal dosya indirilebilir. Aynı PPT'nin dönüştürme sonucu `(kiracı + oturum + kaynak dosya + hedef format)` anahtarına göre yalnızca bir kez üretilir; kayıt tamamlandı görünmesine rağmen çıktı dosyası kaybolmuşsa (konteyner yenilenmesi veya temizlik nedeniyle), tekrar tıklandığında arayüze 404 yolu döndürmek yerine görev yeniden dönüştürülmek üzere kuyruğa geri konulur.

**Değiştirmeden Önce Okuyun**:
- PDF worker'ını Vite'ın `?worker` özelliğiyle bağımsız bir parça (chunk) olarak paketleyin; `workerSrc` üzerinden `.mjs` gösterme yöntemine geri dönmeyin—pek çok statik sunucu `.mjs` içeriğini `application/octet-stream` olarak sunduğundan tarayıcılar yüklemeyi reddeder.
- Sürükleyerek genişletme üst sınırını görünüm alanına (viewport) göre değil, `.main` öğesinin gerçek genişliğine göre hesaplayın; dosya paneli açıkken yalnızca dosya paneli kadar yer açın, bunun üzerine istatistik panelinin kapladığı alanı eklemeyin.
- Belge "içerik" uç noktası yalnızca üst veri (sürüm, bayt boyutu, güncel sürüm olup olmadığı) döndürmeli, asıl gövde indirme uç noktasından tam bayt akışı olarak alınmalıdır; ikili (binary) veriyi asla UTF-8 metin gibi dışarı basmayın.

---

## 21. Belge Dönüştürme: Tek Doğruluk Kaynağı Veritabanıdır, Kuyruk Yalnızca Kapı Zilidir
**Mevcut durum**: Dönüştürme görev kayıtları, durumları, kiralamaları (lease) ve sonuç yolları `assistant_conversion_task` tablosuna yazılır; Redis Stream (veya veritabanı yoklaması) yalnızca "yeni görev var" diye kapıyı çalmaktan sorumludur. İşçiler görevi `FOR UPDATE SKIP LOCKED` ile üstlenir, kiralama süresi 120 saniyedir ve 10 saniyelik kalp atışıyla (heartbeat) yenilenir; tamamlandığında sonuç "durum hâlâ RUNNING ve kiralama sahibi hâlâ benim" koşuluyla yazılır, geciken işçi içeri yazamaz. Kuyruk bozulursa 5 saniyelik tamamlayıcı tarama yedek olarak devreye girer.

**Neden**: Mesaj kuyrukları "bildirim" konusunda iyidir; "kim yapıyor, ne aşamada, başarısız oldu mu" takibinde değil. Doğruluk kaynağını veritabanında tutmak; süreç çöktüğünde, kuyruk kaybolduğunda veya birden fazla örnek aynı görevi kapmaya çalıştığında "görevin kaybolması" ya da "iki işçinin ayrı ayrı dönüştürüp birbirinin üzerine yazması" sorunlarını önler. İdempotentlik anahtarı (kiracı + oturum + kaynak dosya + hedef biçim) şeklindedir; mükerrer talepler aynı görev kaydını döndürür.

**Bedeli**: Her görev üstlenme bir veritabanı yazma işlemidir; 5 saniyelik tamamlayıcı tarama küçük ölçekte boş döner. İlk aşamada RocketMQ uyarlaması yapılmamıştır (yalnızca `provider=redis|db` bırakılmıştır), ikinci bir istemci eklenmemiştir.

**Değişiklik yapmadan önce mutlaka okuyun**: Tamamlanma geri yazımı mutlaka `lease_owner` koşulunu taşımalıdır; kullanıcı temizleme / yeniden oluşturma akışları dönüştürme tablosunun işlem (transaction) sınırlarına dokunmamalıdır; konteynerin yeniden oluşturulması konteyner içindeki yerel oturum klasörünü sileceğinden "kayıt DONE ama sonuç dosyası yok" normal bir durumdur ve kendi kendini onarıp yeniden dönüştürebilmelidir (bkz. Madde 20).

---

## 22. Betik Çalıştırma: Varsayılan Olarak Kapalı, Yerel Docker Rotası Yöneticinin Elle İki Satır Eklemesini Gerektirir

**Mevcut durum**: Asistanın "çalışma ortamı" (asistanın tek kullanımlık küçük bir konteynerde betik çalıştırmasını sağlar; aşağıda mini konteyner olarak anılacaktır) varsayılan olarak kapalıdır ve yalnızca süper yönetici tarafından açılabilir—yalnızca `smartdock:assistant:runtime` yetki dizgesine sahip olmak yetmez: uç nokta kendi içinde "gerçekten süper yönetici mi" kontrolünü bir kez daha yapar; bu yetki dizgesi bir gün başka bir role verilse bile açılamaz. İki rota vardır: kum havuzu (sandbox) servisi yapılandırılmışsa (adres ve anahtar boş değilse) OpenSandbox rotası izlenir; arka uç yalnızca HTTP gönderir, sağlık kontrollerini ve betik çalıştırmayı ayrı OpenSandbox servisine devreder, arka uca `docker.sock` bağlanması gerekmez; yapılandırılmamışsa yerel Docker rotası izlenir ve arka uç doğrudan `docker` komutunu çalıştırır. Açılırken önce üç adımlı bir denetim yapılır (OpenSandbox rotası "servise bağlanılabiliyor mu / sabit imajla mini konteyner başlatılabiliyor mu / mini konteyner çalışıyor ve dosya gidiş-dönüşü tamamlanıyor mu" adımlarını; yerel rota ise "`docker` komutu bulunuyor mu / Docker servisine bağlanılabiliyor mu / sıkılaştırılmış bir mini konteyner gerçekten ayağa kaldırılabiliyor mu" adımlarını sınar)—yalnızca üç adımın tamamı geçerse gerçekten açılır; sonrasında her gün gece yarısından sonra yeniden denetlenir ve her kullanımdan önce bir kez daha yoklanır (yanıt yoksa o sefer çalıştırılmaz, dosyalara dokunulmaz). Tek tıkla dağıtım orkestrasyon dosyası (`deploy/docker-compose.yml`), ana makinenin Docker kontrol kanalını (`/var/run/docker.sock`) arka uç konteynerine **varsayılan olarak bağlamaz**; yerel rota bağlı değilken yönetim konsolu nedeni açıkça yazar ve eklenmesi gereken iki satırı gösterir, sayfada yalnızca "Kopyala", "Dokümanı Aç" ve "Yeniden Denetle" bulunur—yönetici adına kurulum veya komut çalıştırma yapan hiçbir düğme yoktur.

**Neden**: Kontrol kanalı ana makinedeki en yüksek yetkiye eşdeğerdir—Docker'a komut verebilen bir süreç, ana makinenin kök dizinini içeri bağlayan bir konteyner başlatabilir. Varsayılan olarak hiç bulunmaması, "çalışma ortamı açılmamış" dağıtımların eskisiyle birebir aynı kalmasını sağlar; gerçekten açmak isteyen yönetici iki satırı bizzat ekler ve bunun bedeli de o iki satırın hemen yanında yazılıdır; OpenSandbox rotası ise kontrol kanalını ayrı bir sunucuda toplar ve arka uç ona yine dokunmaz. Denetimin "anahtarı çevirince açılmış saymak" yerine üç adımlı olmasının nedeni, "komut var ama dizinler uyuşmuyor" türünden arızalarla gerçek Linux makinelerinde karşılaşılmış olmasıdır; açıldığı halde çalışmaması hiç açılmamasından daha kötüdür (bkz. Madde 23).

**Bedeli**: Yerel Docker rotasında kontrol kanalının bağlanması gerekir; bağlandıktan sonra arka ucun ele geçirilmesi tüm makinenin ele geçirilmesi demektir—arka ucun kendi oturum açma, anahtar ve yetki kapıları artık bu makinenin güvenlik sınırı olur; OpenSandbox rotasında arka uca kontrol kanalı bağlanmaz, ancak ayrı OpenSandbox servisi `docker.sock` (ana makine root eşdeğeri) yetkisini elinde tutar ve bağımsız bir servis olarak korunmalıdır. Her iki rotada da özellik açılmamışken veya canlılık yoklaması başarısız olduğunda "betik çalıştırma" kullanılamaz (tablolar / belgeler normal şekilde düzenlenmeye devam eder).

**Değişiklik yapmadan önce mutlaka okuyun**:
- Kolaylık olsun diye kontrol kanalını varsayılan orkestrasyon dosyasına yazmayın; varsayılanı değiştirmek için önce resmi karar onayı çıkarılmalıdır.
- Mini konteyner sıkılaştırma parametreleri `RuntimeExecTool` ve `OpenSandboxClient` içindedir ve iki rotanın yetenekleri farklıdır: yerel Docker rotası `--network none --read-only`, root dışı kullanıcı (65534), 512 MB bellek, 1 çekirdek, 128 süreç sınırı, yetkinliklerin (capabilities) düşürülmesi, yetki yükseltme yasağı, varsayılan 120 saniye ve en fazla 4 saat sınırlarını uygular; OpenSandbox rotasında ağ kesme ve salt okunur kök dizin yoktur, süreç üst sınırı 4096'dır (ölçülmüş değer), yalnızca 1 CPU / 512 MiB ile sınırlar, root dışı çalışma ve yetkinlik düşürme ise digest ile sabitlenmiş imajın kendisinden gelir. Sayfadaki "Sıkılaştırma Listesi" her maddeyi gerçeğe uygun işaretlemeli, tüm rotalar ağsız ve salt okunurmuş gibi yazılmamalıdır; herhangi bir kuralı gevşetmeden önce kırmızıya düşen bir test yazılmalıdır.
- Komutlar üç katmanlı kapıdan geçer: beyaz liste (listede yoksa kullanıcıya sorulmadan doğrudan reddedilir) → tehlikeli komut listesi (onay kartı çıkmadan önce reddedilir ve denetim kaydı düşülür) → her seferinde onay. Konteyner sıkılaştırması son güvencedir, bu kapıların ikamesi değildir.
- Mini konteyner dosya teslim ederken sembolik bağlantılar (symlink) takip edilmez—tür kontrolü, boyut kontrolü ve içerik okuma işlemlerinin hiçbiri bağlantıyı izlemez. Nedeni: betiğin kendi oluşturduğu bağlantı arka uç makinesindeki bir yolu işaret eder; bağlantıyı takip etmek, arka ucun okuyabildiği dosyaları "sonuç" diye oturum klasörüne taşımak demektir (2026-12-06 gerçek makine tekrarlaması: eski sürüm, arka uç sürecinin ortam değişkenleri dosyasını "sonuç dosyası" olarak geri teslim etmişti).
- Tek seferde en fazla 200 sonuç dosyası teslim edilir; teslim edilmeyenlerin listesi en fazla 50 öğe sıralar ve sonunda kaç tane daha kaldığını belirtir. Betik binlerce dosya ürettiğinde ne tamamı oturum klasörüne taşınabilir ne de tüm liste modele tıka basa gönderilebilir.
- Yerel Docker rotasındaki mini konteynerler her zaman sabit `smartdock.sandbox=1` etiketini taşır; geri kazanım yalnızca bu etiketi tanır, isim veya zaman aralığına göre başkalarının konteynerlerini taramaz; arka uç zorla sonlandırıldığında `--rm` son temizliği yapmaya yetişemeyebileceğinden, üç adımlı sağlık kontrolünün kapanış aşaması 5 saatten uzun süredir açık kalan etiketli mini konteynerleri kaldırır (4 saatlik komut üst sınırı + 1 saatlik pay; 2026-12-09 öncesinde 15 dakikaydı), ne zaman başlatıldığı sorgulanamayanları silmez. OpenSandbox rotası, oluşturma anındaki TTL süresine ve `sweepOrphans` mekanizmasının `smartdock-runtime=1` etiketine göre yaptığı yedek temizliğe dayanır.
- Mini konteynerin bitmesini bekleyen iş parçacığı (thread) `Thread.interrupt()` tarafından kesintiye uğratıldığında (örneğin arka uç süreci kapanırken), konteyner zorla kaldırılmalı ve o seferin sonuç dosyaları teslim edilmemelidir—"yarıda kalmış betiğin" dosyaları sonuç sayılamaz. Kullanıcının "Durdur" düğmesine tıklaması bu duruma **dahil değildir**: durdurma yalnızca bu turun devam etmemesini sağlar, halihazırda çalışan betik bitene veya zaman aşımına uğrayana kadar çalışır ve sonuç dosyaları normal şekilde teslim edilir (2026-12-07 düzeltmesi: burada eskiden "bu sohbet turu durdurulduğunda" yazıyordu; fiilen kullanılan ajan çatısı jar paketi incelendiğinde durdurma işleminin iş parçacığını kesmediği doğrulandı).

---

## 23. Betik Çalıştırma Oturum Dizini: Ana Makine ve Arka Uç Konteynerinde Aynı Yol Olmalıdır

**Mevcut durum**: Çalışma ortamını açmak için orkestrasyon dosyasında oturum klasörü dizini arka uç konteynerine **aynı mutlak yolla** bağlanmalıdır—sağ taraf konteyner içindeki dizindir (`assistant.compaction.workspace-dir` ayarını izler, varsayılanı `/app/data/assistant-workspace`), sol taraf ise harfi harfine aynı olmalıdır. Denetimin 3. adımı gerçek bir gidiş-dönüş testi yapar: arka uç oturum dizinine bir işaret bırakır, mini konteyner bunu okuyup olduğu gibi geri yazarsa test geçer; yollar uyuşmazsa kırmızı yanar ve hangi satırın eklenmesi gerektiği açıkça yazılır.

**Neden**: Mini konteyner ana makinenin Docker'ı tarafından başlatılır ve yalnızca ana makine üzerindeki yolları tanır. Arka uç konteynerindeki `/app/data/…` ana makinede başka bir konumdaysa `docker run -v` hata vermez—mini konteyner içinde yalnızca boş bir dizin görünür ve betik oturum dosyalarını okuyamaz; üstelik ana makinede bulunmayan bir yol Docker arka plan süreci tarafından **ana makine üzerinde oluşturulur** (2026-12-06'da gerçek Linux makinesinde tekrarlandı: eski sürüm bir kez çalıştığında ana makinede bir dizi `/app/data/…` dizini oluştu). Önceki denetim de bu hatayı yakalayamıyordu: yalnızca kontrol kanalı bağlanıp dizin bağlanmadığında bile üç adımın tamamı yeşil yanıyordu. Bu nedenle doküman okunmasına güvenmek yerine "birebir aynı yol zorunluluğu" ve "gerçek dosya gidiş-dönüşüyle kontrol" kuralı kesinleştirildi.

**Bedeli**: Dağıtımı yapan kişi fazladan bir bağlama satırı yazar; konteyner içindeki dizin adı gelişigüzel değiştirilemez, değiştirilirse ana makine tarafının da buna paralel güncellenmesi gerekir. Dizinler uyuşmadığında "betik çalıştırma" kullanılamaz; hata mesajında sorunun bağlamadan kaynaklandığı, bu seferin çalıştırılmadığı ve dosyaların değiştirilmediği açıkça yazılır.

**Değişiklik yapmadan önce mutlaka okuyun**: Aynı yol zorunluluğunu sembolik bağlantılar veya göreli yollarla "etrafından dolaşarak" aşmaya çalışmayın; 3. adımdaki gidiş-dönüş kontrolünü "dizin varsa geçsin" şeklinde değiştirmeyin; mini konteynerler kullanıldıktan hemen sonra silinir, arka uç zorla sonlandırıldığında geride kalanlar ise üç adımlı sağlık kontrolünün sonunda etikete göre temizlenir (bkz. Madde 22)—bunu isim önekine göre silmeye çevirmeyin.

---

## 24. Oturum Açma Akışından Geçmeyen İç Uç Noktalar: Önce Belirteci Doğrula, Sonra İstek Gövdesini Al

**Mevcut durum**: Belge dönüştürme işçilerinin iç uç noktaları (görev alma, kalp atışı, sonuç teslimi, hata bildirimi, kaynak dosyayı çekme) `X-Converter-Token` taşımak zorundadır; belirteç (token) yalnızca `SMARTDOCK_CONVERTER_TOKEN` ortam değişkeninden enjekte edilir ve yapılandırılmamışsa hiçbir isteğe geçit verilmez. Doğrulama, zincirin çok başında yer alan bir Servlet filtresine (`ConverterTokenFilter`) konulmuştur: belirteç yanlışsa istek gövdesi okunmadan doğrudan 401 döndürülür. Ondan önce gelip istek gövdesini okuyabilen tek bir filtre vardır—altyapının uç nokta şifre çözme filtresi (zincirin en başındadır ve yeri değiştirilemez); bu filtre "istek başlığında şifreleme anahtarı olup olmadığına" göre okuma yapar, şifrelemede kullanılan açık anahtar ise herkese açıktır; bu yüzden o yola ayrıca bir üst sınır eklenmiştir: istek gövdesinden en fazla 1 MB okunur ve aşılırsa 413 döndürülür (`DecryptRequestBodyWrapper.MAX_BODY_BYTES`). Belirteç taşımayan biri arka uca en fazla 1 MB aldırabilir. Denetleyici (controller) metotlarının içindeki kontrol ise ikinci savunma hattı olarak olduğu gibi korunmaktadır.

**Neden**: Bu uç nokta grubu oturum açma sisteminin dışındadır (işçiler kullanıcı değildir) ve genel ağdan ağ geçidi (gateway) üzerinden erişilebilir. Denetleyici metodu gövdesinin ilk satırı da belirteci kontrol etse bile sıra ona geldiğinde çatı (framework) parametreleri çoktan hazırlamış olur—"PDF teslimi" bir yükleme isteğidir, Web konteynerinin önce tüm istek gövdesini alıp geçici dizine yazması gerekir; belirteç taşımayan biri bile arka uca boş yere büyük bir paket aldırıp ancak sonunda 401 yiyebiliyordu (2026-12-06 gerçek makine ölçümü, filtre takılmadan önce: arka uç 80 MB'lık istek gövdesinin tamamını aldı ve yanıt dönmeden önce geçici dizin 131 MB büyüdü). Filtre takıldıktan sonra aynı istek 4–7 milisaniye içinde 401 dönüyor ve geçici dizin tek bir bayt bile büyümüyor. Yolda karakterlerin `%XX` şeklinde kodlandığı yazımlar da bu filtrenin denetimindedir (kodu çözülmüş yola göre karar verilir).

**Bedeli**: İşçiye fazladan bir ortam değişkeni tanımlanır; karşılaştırma ayrıntısı tek bir yerde (`ConverterTokens`) bulunmalı, filtre ve denetleyici tarafından ortak kullanılmalı, iki kez yazılmamalıdır. Tarayıcı doğrudan arka uç portuna bağlandığında okunaklı bir uyarı alamaz (bağlantı doğrudan kapatılır); bu depodaki dağıtımların tamamı ağ geçidi üzerinden geçtiği için etkilenmez.

**Değişiklik yapmadan önce mutlaka okuyun**:
- Belirteç yapılandırılmamışsa = asla geçemez; "boş belirteçle de girilsin" şeklinde bir gevşetme eklemeyin ve karşılaştırmada sabit zamanlı (constant-time) `MessageDigest.isEqual` kullanın.
- Oturum açma akışından geçmeyen yeni bir uç nokta eklerken önce kendinize "istek gövdesi alıyor mu?" diye sorun: alıyorsa ya bu filtrenin kapsadığı bir yolun altına bağlayın ya da onu örnek alarak "önce doğrula, sonra al" ilkesiyle çalışan bir bekçi daha yazın.
- Uç nokta şifre çözmedeki 1 MB üst sınırı kaldırılamaz ve gelişigüzel büyütülemez. Bu sınır şifreli uç noktalar için konulmuş bir eşik değildir (o uç noktaların istek gövdeleri birkaç KB'lık küçük JSON'lardır); "herhangi biri herhangi bir adrese şifre çözmeden geçebilen bir başlık gönderdiğinde arka ucun tüm istek gövdesini önce belleğe okuması" yolunu kapatmak içindir (2026-12-06 üçüncü tur çoklu incelemede yakalandı). Belirteç bekçisi onun arkasında sıralandığı için bu üst sınıra dayanır.
- Aynı ilke oturum dosyası yükleme uç noktası için de geçerlidir (`WorkspaceUploadSizeFilter`: önce `Content-Length` karşılaştırılır, aşılmışsa doğrudan 413 döndürülür). Ancak Web konteynerinin kendi yükleme üst sınırı bu kapının eşiğinden daha düşükse, istek hiçbir filtreye girmeden konteyner tarafından kesilir ve kullanıcı yalnızca "ağ hatası" görür—bu nedenle başlangıçta bu iki üst sınır kontrol edilir ve terslik varsa günlükte (log) açıkça belirtilir.

---

## 25. Görünüm Renk Paleti Yalnızca Ajan Çalışma Alanını Kapsar; Kurumsal Yönetim Paneli ve Giriş Sayfası Olduğu Gibi Kalır

**Mevcut durum**: Ajan Çalışma Alanı sabit olarak ZCode nötr renk paletini kullanır ve sayfa kök düğümündeki bir işaretle (`<html data-palette="zcode">`) devreye girer; bu işaret yalnızca Ajan Çalışma Alanı rotalarında (`/agent` ve alt sayfaları) takılır, yönetim paneline, giriş sayfasına veya başka herhangi bir sayfaya geçildiğinde çıkarılır (`paletteAttrFor`, `frontend/src/utils/theme.ts` içinde). Kurumsal Yönetim Paneli ve giriş sayfası bu işareti okumadığından geçiş öncesindeki renk değişkenlerini kullanır; ayrıca bir "yönetim paneli renk şeması" yazılmamıştır. Çalışma Alanı ayarlar sayfasının "Görünüm" bölümünde yalnızca üç seçenekli tema ayarı (Sistemi İzle / Açık / Koyu, varsayılan Açık) korunmuştur; eski warm / cool palet değerleri ve tema paketleri artık Çalışma Alanı paletini değiştirmez (eski değerler ZCode'a normalize edilir, arka uç alanları uyumluluk için korunur). Açık / Koyu mod tüm sitede ortak kullanılan anahtar olmaya devam eder ve renk paletinin kapsamına girmez.

**Neden**: Kurumsal Yönetim Paneli tek kapsamlı yönetim konsolu ve profesyonel iş sayfaları alanıdır, Çalışma Alanı ise varsayılan ana sayfa ve ayarlar sayfasıdır; Çalışma Alanı ZCode renk paletine geçerken Kurumsal Yönetim Paneli eski görünümünü korur. İlk sürümde işaret tüm sitenin kök düğümüne takılmış ve varsayılan olarak sıcak kâğıt tonu kullanılmıştı; bunun sonucunda yönetim paneli ve giriş sayfası da onunla birlikte renk değiştirmişti (2026-12-14'te gerçek makinede işaret edildi). Şimdi palet tasarım belirteçleri (token) `theme-palettes.scss` altındadır; eski yönetim paneli / giriş sayfası / eski oturum sayfaları ise özgün `theme-framed.scss` belirteçlerini kullanmaya devam eder; her zaman açık temalı sayfalar ve eski çekmecelerin kuralları özgün özgüllüğü (specificity) korumak için `:where(html:not([data-palette='zcode']))` kullanır, böylece hem Çalışma Alanı hariç tutulur hem de bileşen kapsamlı (scoped) ana renkler ezilmez. Paylaşılan Composer'ın yeni Q4 bağlam yapısı yalnızca `agentWorkspace` barındırıcısında işlenir; eski `/ai/assistant` ve eski yönetim paneli çekmeceleri özgün yapısını korur.

**Bedeli**:
- Renk paleti yalnızca "işaret önekli" biçimde yazılabilir; kök düğüme bağlanıp genel geçerli olacak şekilde yazılan stiller sınırı aşar. Yeni eklenen bir sayfa Çalışma Alanı'na ait değilse işaret önekli değişkenlere başvurmamalıdır.
- Çalışma Alanı ile Kurumsal Yönetim Paneli arasında sayfa değiştirirken işaretin değiştirilmesi eski sayfanın çıkışını tamamlamasını beklemeli ve yeni sayfa girmeden hemen önce yapılmalıdır; aksi takdirde çıkmakta olan sayfa bir kez renk parlaması yapar; giriş eylemi gelmezse 2,5 saniye sonra yedek mekanizma devreye girer.
- Çalışma Alanı içinde kendi yerel renk değişkenleri kümesini barındıran sayfaların (ayarlar sayfası `/agent/settings`, dağıtım kipi sayfası `/agent/deployment`, Yetenek Merkezi, Otomasyon, Uzantı Pazarı, İnceleme Bekleyenler Kutusu) renk paletine sayfa sayfa bağlanması gerekir; yalnızca işaret takıldı diye kendiliğinden uyum sağlamazlar; Kurumsal Yönetim Paneli'ndeki İş Modülleri gibi yönetim sayfaları özgün görünümünü korur.
- Q9 varsayılan parola uyarı çubuğu bileşeni Çalışma Alanı ile eski yönetim paneli `AppMain` tarafından ortak kullanılmaya devam eder: kapatma etkileşimi ve ayar anahtarı davranış değişikliğidir, iki tarafın da renk düzenini değiştirmez; eski yönetim panelinde × düğmesine tıklandığında da yerinde onay görülür.

**Değişiklik yapmadan önce mutlaka okuyun**:
- "Renk paleti yalnızca Çalışma Alanı'na aittir" kuralı testlerle sabitlenmiştir (`frontend/src/utils/themePaletteScope.test.ts`): tüm depoda bu işareti yazmaya yalnızca tek bir yerde izin verilir ve eski sayfa kuralları `data-palette='zcode'` seçicisini dışlamak zorundadır.
- Başka sayfaların da renk paletini izlemesi isteniyorsa önce ürün kararını değiştirin, ardından `paletteAttrFor` üzerinde düzenleme yapın; stil tablolarına öneksiz kurallar ekleyerek "arada o da etkili olsun" yoluna gitmeyin.
- Koyu moddaki görünürlük düzeltmeleri (marka logosunun ters beyaza çevrilmesi, açılır pencere ince kenarlıkları) renk paleti değildir ve yönetim panelinin koyu modunda da geçerlidir; renk paleti geri alınırken bunları da beraberinde kaldırmayın.

---

## 26. İş Modülleri Kurulum Paketi Bölünmeden Çalışma Zamanında Açılıp Kapatılır

**Sonuç**: Profilleme / Faturalandırma / Risk Kontrolü / Görevler / Dosya Güvenliği olmak üzere beş iş modülünün tamamı aynı kurulum paketi içinde derlenir; kullanılabilir olup olmadıklarına `sys_module` (kiracı başına beş satır) anahtarlarıyla karar verilir. Yeni kurulumda beş satırın tamamı varsayılan olarak kapalıdır ve yalnızca çekirdek bırakılır; anahtar yalnızca durumu değiştirir, tablo silmez, yetki silmez, jar yükleyip kaldırmaz.

**Mevcut durum**: Durum her istekte doğrudan veritabanından okunur, yerel önbellek kullanılmaz (`ModuleGateImpl`); HTTP uç noktaları `ModuleEndpointRegistry` başlangıcında modül aidiyetlerini tek tek kaydeder—iş paketleri paket adına göre eşleşir, katman öncelikli (layer-first) eski paketler ise açıkça `@ModuleEndpoint` ile işaretlenmelidir, aidiyet belirlenemezse servis hiç ayağa kalkmaz; `ModuleGateInterceptor`, Sa-Token'dan önce çalışır ve modül kapalıyken uç nokta `body.code=403`, `errorCode=MODULE_DISABLED` döndürür. İstek iş parçacığı olmayan arka plan girişleri `@ModuleEntry` + açık `ModuleGate` çağrısı kullanır (`ModuleEntryGuardTest` kaynak kodunu denetler). Menüler `SysMenuServiceImpl` rota üretirken kapalı modülleri filtreler; asistan tarafı modül sürüm numarasına göre araç yüzeyini yeniden hesaplar. Anahtar yazma girişi yalnızca `ModuleSwitchService` üzerinden yapılır: işlem düzeyinde danışma kilidi (advisory lock) + bağımlılık kapanışı + aynı işlemde denetim kaydı + sürüm numarası artırımı; ayrıca iki hazır kombinasyon şablonu ve "tümü kapatılmadan önceki son duruma geri dön" kurtarma noktası vardır. Eski veritabanı yükseltmelerinde göç (migration) işlemi mevcut yetkilere göre durumu geriye dönük doldurur.

**Neden**: İsteğe bağlı jar'lara veya bağımsız kurulum paketlerine bölmek; dağıtım, yükseltme, lisans ve dokümantasyon yükünü modül sayısı oranında katlar; oysa "belirli bir iş modülünü kullanmamak" çoğu senaryoda yalnızca giriş noktalarını görmek istememek ve uç noktaların çağrılmasını engellemek demektir. Çalışma zamanı kapısı doğrudan uç noktaya istek gönderenleri de—süper yöneticiler dahil—durdurur; kapatılan modül yalnızca menü gizlemesine dayanmaz.

**Bedeli**:
- İş modülü uç noktalarına yapılan her erişimde fazladan bir `sys_module` sorgusu çalışır; durum okuması başarısız olduğunda mutlaka fail-closed davranılmalıdır (HTTP girişi 503 döndürür, araç yüzeyi kapalı kabul edilir), sessizce geçişe izin verilemez.
- Yeni eklenen iş uç noktalarının aidiyeti belirlenebilir olmalıdır; başlangıç öz denetimi eksik ek açıklamaları (annotation) tamamlamaya zorlar, "nasılsa kimse çağırmıyor" diyerek geçiştirilemez.
- Beş modülün bağımlılık ilişkileri `ModuleRegistry` içine sabitlenmiştir: Görevler Profilleme'ye, Dosya Güvenliği ise Risk Kontrolü'ne bağımlıdır; üst akışı kapatmak alt akışı da beraberinde kapatır; yeni bağımlılık eklemek kayıt defterinin ve testlerin birlikte güncellenmesini gerektirir.
- Varsayılan olarak tümünün kapalı olması ilk kurulumda yalnızca çekirdeğin görünmesi anlamına gelir; iş fonksiyonları için owner veya platform yöneticisinin modülleri bizzat açması gerekir ve bu bilinçli bir tercihtir.

**Değişiklik yapmadan önce mutlaka okuyun**: `ModuleGate` katmanını atlayıp doğrudan `sys_module` sorgulamayın; anahtarları önbelleğe alıp geçersiz kılmayı unutmayın; "modülü kapatmak" veri silmek anlamına gelmez, kapatma yoluna hiçbir temizlik işlemi bağlanamaz.

---

## 27. Üç Dağıtım Kipi + Çalışma Alanı ile Kurumsal Yönetim Paneli Görev Ayrımı

**Sonuç**: Dağıtım kipi yalnızca üç kademedir—Solo (tek kişi) / Shared (küçük ekip) / Org (organizasyon)—ve `sys_deployment` içindeki tek satırda tutulur; kod değiştirmeden, tablo değiştirmeden ve veri taşımadan yalnızca hangi yönetim girişlerinin gösterileceğini belirler. Ürün yapısı Çalışma Alanı ile Kurumsal Yönetim Paneli arasındaki görev ayrımına dayanır: Ajan Çalışma Alanı varsayılan ana sayfa (`/agent`), günlük sohbet ekranı ve ayarlar sayfasıdır (`/agent/settings`, beş kişisel + altı ajan ayarı); Kurumsal Yönetim Paneli ise tek kapsamlı yönetim konsolu ve profesyonel iş sayfaları alanıdır (kullanıcılar, roller, kiracılar, AI modelleri ve anahtarları, faturalandırma, iş modülleri, sistem parametreleri). İki tarafın da sağ üst köşesinden tek tıkla geçiş yapılır; yönetim girişleri ortaklaşa Kurumsal Yönetim Paneli'nde kalır, Kurumsal Yönetim Paneli'nde "Sistem" altındaki "Sistem Ayarları" menüsü ikinci bir form takımı kopyalamak yerine bağımsız dağıtım kipi sayfasına (`/agent/deployment`, `SettingsGateway` oraya yönlendirir) açılır.

**Mevcut durum**: Kip değer kümesi `DeploymentModes` içindedir (`solo` / `shared` / `org`); yeni kurulumda Solo ön seçili gelir ve ilk başlatma sihirbazında onaylanır; yalnızca owner veya platform süper yöneticisi değiştirebilir (`DeploymentService.changeMode`), üst kademeye geçiş her zaman yapılabilir, alt kademeye dönüş ise yalnızca kademe kademe ve hedef kipe göre üye sayısı, kiracı sayısı ile owner dışındaki roller (`downgradeOf` içinde listelenen denetim maddeleri) eksiksiz geçerse onaylanır. Eski veritabanı göçü "çoklu kiracı veya birden fazla etkin hesap → org, aksi halde solo" kuralıyla çıkarım yapar; owner olarak ilk etkin süper yönetici seçilir (yoksa en küçük `user_id` alınır). Oturum açma sonrası yönlendirme `landingPath` kullanır: Çalışma Alanı'na girebilenler `/agent` sayfasına düşer, aksi halde Kurumsal Yönetim Paneli'ne döner. Çalışma Alanı sol sütununda yalnızca ajan girişleri korunur (Uzmanlar / Otomasyon / Yetenek Merkezi / Uzantı Pazarı; "Uzmanlar" 2026-12-22 Uzman Modu 1. aşamada eklendi, bkz. Madde 33); İş Modülleri, İnceleme Bekleyen Dosyalar, Modeller ve Anahtarlar, Üyeler, Kiracılar, Paketler, Yetki Matrisi vb. yönetim girişleri Kurumsal Yönetim Paneli'ne geri alınmıştır (2026-12-15 düzeltmesi); İş Modülleri menüsü Kurumsal Yönetim Paneli'nde "Platform Operasyonları → Platform Ayarları → İş Modülleri" altındadır. Çalışma Alanı ayarlar sayfasında yalnızca beş kişisel öğe (Genel / Görünüm / Bellek / Hesap ve Güvenlik / Kullanım ve Maliyet) ile altı ajan öğesi (Alt Ajanlar / Davranış ve Araçlar / Beceriler / Araçlar / MCP / Kum Havuzu Ortamı) tutulur, yönetim yapılandırmaları ortaklaşa Kurumsal Yönetim Paneli'nde bırakılır. Kurumsal Yönetim Paneli ana sayfasında yetkiye göre açılıp kapanan 4 adımlı "Başlarken" rehberi (İş Modülleri / AI Modelleri ve Anahtarları / Üye Davet Et veya Yönet / Dağıtım Kipi) yer alır; yetki yoksa "Yöneticiye başvurun / owner ile iletişime geçin" gösterilir. Görünüm renk paleti kuralları için bkz. Madde 25.

**Neden**: Üç ölçek arasındaki gerçek fark "özelliğin var olup olmamasında" değil, "kimin ne kadar yönetim girişi görmesi gerektiğinde" yatar. Üç ölçek için üç ayrı dal veya üç ayrı kurulum paketi sürdürmenin maliyeti, farkları tek bir kip tablosu ve bir dizi gezinme kuralında toplamaktan çok daha yüksektir; kapsamlı yönetimi Kurumsal Yönetim Paneli'nde tutmak da mevcut kullanıcıların ve yerleşik menülerin yeniden öğrenilmesini gereksiz kılar.

**Bedeli**:
- Kip bir güvenlik sınırı değildir: yetki noktaları, roller ve modül kapıları bağımsız olarak işlemeye devam eder; kipi yetkilendirme yerine kullanmak yetki aşımına yol açar.
- Solo / Shared kiplerinde platform yapılandırmasını yalnızca tek bir owner değiştirebilir; owner hesabının kullanılamaz hale gelmesi yapılandırma işlemlerini kilitler ve operasyon müdahalesi gerektirir.
- Alt kademeye dönüşün ön koşulları vardır (hedef kipe göre üye sayısı / kiracı sayısı / owner dışındaki roller kontrol edilir), karşılanmadığında önce temizlik yapılıp sonra seviye düşürülebilir; bu kural mevcut verilerin "seviye düşürüldükten sonra görünmez olmasını" engellemek içindir.
- Çalışma Alanı ile Kurumsal Yönetim Paneli arasındaki görev ayrımı arayüz geçişinin sürdüğü anlamına gelir; yeni eklenen sayfaların Çalışma Alanı'na mı yoksa Kurumsal Yönetim Paneli'ne mi ait olduğu açıkça belirlenmeli, yönetim girişleri ortaklaşa Kurumsal Yönetim Paneli'ne alınmalıdır.

---

## 28. İlk Kurulumda Hiçbir Hazır Demo Hesabı Bulunmaz

**Sonuç**: Üretim temel çizgisi (baseline) `admin/admin123` benzeri varsayılan hesaplar oluşturmaz. Sıfır bir veritabanındaki ilk hesap, operasyon ekibi tarafından ortam değişkenindeki parola kullanılarak `/bootstrap` sayfasında oluşturulmalıdır; bu hesap owner olur ve ilk girişte parola değiştirmeye zorlanır.

**Mevcut durum**: Temel SQL içindeki `01..04 + 06/07` demo hesabı içermez, `05_demo_data.optional.sql` ise isteğe bağlı demo verisidir; Docker dağıtımının initdb dizini yalnızca 00–04, 06/07 ve 08 betiklerini bağlar, `05` ise `/opt/smartdock/demo/` konumuna ayrı olarak bağlanır ve demo gerektiğinde elle `psql -f` çalıştırılır. İlk kurulum uç noktaları `/auth/bootstrap/status` ve `POST /auth/bootstrap` anonim erişime izin verir ancak IP bazında hız sınırına tabidir; parola `smartdock.bootstrap.token` yapılandırma öğesinden (`SMARTDOCK_BOOTSTRAP_TOKEN` ortam değişkeniyle uyumlu) okunur, 16 karakterden kısa değerler yapılandırılmamış sayılır ve boş parola hiçbir zaman geçmez (`BootstrapTokens`). Oluşturma öncesinde dağıtım satırı kilitlenir ve süper yöneticiler yeniden sayılır, halihazırda süper yönetici varsa istek reddedilir; oluşturulan hesaba süper yönetici rolü bağlanır, `pwd_change_required='1'` yazılır ve dağıtım satırının owner alanı bu hesaba yönlendirilir. Giriş sayfası "henüz sorumlu (owner) yok" durumunu tespit ettiğinde, parola yapılandırılmışsa `/bootstrap` sayfasına yönlendirir, yapılandırılmamışsa tek satırlık dağıtım açıklaması gösterir; `/bootstrap` sayfası parola yapılandırılmadığında formu devre dışı (gri) bırakır.

**Neden**: Açık kaynaklı depodaki varsayılan hesap herkese açık parola demektir; operasyon ekibinin ortam değişkeniyle "bu makine benim yönetimimde" diye kanıt sunması, dokümana "lütfen parolayı değiştirmeyi unutmayın" yazmaktan daha güvenilirdir. İlk kurulum parolası diske yazılmaz ve günlüğe basılmaz; günlükte yalnızca configured=true/false yazılır.

**Bedeli**:
- Operasyon ekibi ilk başlatmadan önce `smartdock.bootstrap.token` (veya `SMARTDOCK_BOOTSTRAP_TOKEN`) ayarını yapmalıdır; yapılmazsa arka uç yine başlatılabilir ancak ilk hesap oluşturulamaz (`deploy.sh` uyarı verir).
- İlk kurulum uç noktaları anonim olarak erişilebilir olduğundan yalnızca hız sınırlaması ve sabit zamanlı karşılaştırma ile korunur; parola gücü operasyon ekibinin sorumluluğundadır.
- Demo, ekran görüntüsü ve tohumlama (seed) betiklerinin tümü önce `05` dosyasını elle yüklemelidir; dokümantasyonda her zaman "üretimde varsayılan hesap yoktur" ifadesi net biçimde yer almalıdır.
- Halihazırda hesabı bulunan eski veritabanlarının yükseltilmesinde yeniden `/bootstrap` üzerinden geçmeye gerek yoktur ve geçilmemelidir.

---

## 29. Uzantı Pazarı Yalnızca Manifest Dağıtır, Kimlik Bilgisi Taşımaz

**Sonuç**: Uzantı Pazarı yalnızca üç tür uzantı kabul eder—beceri paketleri (`SKILL_PACK`), bağlayıcılar (`CONNECTOR`) ve temalar (`THEME`); manifest içinde hesap parolası, belirteç veya istek başlığı bulunmasına izin verilmez. Bağlayıcılar yalnızca platform süper yöneticisi tarafından kurulur; kurulum tamamlandığında varsayılan olarak devre dışı bir MCP servisi oluşur ve kimlik bilgileri kurulumdan sonra MCP yapılandırmasında ayrıca doldurulur.

**Mevcut durum**: Resmi manifest classpath üzerindedir (`backend/ruoyi-admin/src/main/resources/market/official-catalog.json`), özel kaynaklarda ise süper yönetici manifest JSON'unu yapıştırır; sunucu URL çekmez (sıfır SSRF yüzeyi). `ExtensionManifestValidator` merkezi doğrulama yapar: `kind` için yalnızca üç değere izin verilmesi, `ext_key` düzenli ifade biçimi, beceri açıklaması / gövde uzunluk üst sınırı, bağlayıcı adreslerinin yalnızca http/https kabul etmesi, `kullanıcı:parola@sunucu` ve sorgu parametresi taşımaması, manifest içinde istek başlığı yazılmaması; doğrulama başarısız olduğunda anlaşılır hata mesajları verilir. Bağlayıcı kurulumu süper yönetici + MCP yapılandırma yetkisi gerektirir; MCP istek başlığı belirteçleri yine `McpServerConfigService` üzerinden geçer ve `SMARTDOCK_MCP_HEADERS_KEY` tarafından şifrelenerek veritabanına yazılır. Kaldırma işlemi verileri korur (beceri kullanım istatistikleri ve MCP çağrı denetim kayıtlarına dokunulmaz).

**Neden**: Manifest dosyaları kopyalanır, yapıştırılır, depoya kaydedilir veya başkalarına gönderilir; kimlik bilgisi taşıması ikincil sızıntı demektir. "Ne kurulacağı" ile "hangi kimlikle bağlanılacağı" birbirinden ayrıldığında pazar manifestleri herkese açık olabilir, kimlik bilgileri ise yalnızca yerel şifreli yapılandırmada kalır. Uzak URL çekilmemesi ise SSRF yüzeyini doğrudan ortadan kaldırır.

**Bedeli**:
- Bağlayıcı kurulduktan sonra istek başlıklarının elle doldurulması gerekir, "tek tıkla kullanıma hazır" değildir.
- Özel kaynaklar yalnızca yapıştırılabilir, uzak manifest adreslerine abone olunamaz; manifest güncellemelerinde yeniden yapıştırmak gerekir.
- Doğrulayıcı üç işleyici türüyle eşzamanlı evrilmelidir; yeni bir uzantı türü eklemek değer kümesini, doğrulamayı ve kurulum yetkilerini aynı anda değiştirmeyi gerektirir.

---

## 30. Solo / Shared Kiplerindeki Hassas Yazma Uç Noktaları Yalnızca Owner'ı Tanır

**Sonuç**: Solo ve Shared kiplerinde platform düzeyindeki hassas yazma uç noktalarının yalnızca owner tarafından çağrılmasına izin verilir; Org kipi rol yetkilerini izler (platform süper yöneticisi veya `platform_admin`). Karar yalnızca `sys_deployment.mode` ve `owner_user_id` değerlerine bakılarak verilir; rol adından veya yetki dizgesinden geriye dönük çıkarım yapılmaz.
**Mevcut durum**: `DeploymentModes.isOwnerOnly`, Solo / Shared için açıkça true, Org için false değerini tanımlar; `DeploymentService.canManageModules` iş modülü anahtarlarını korur. Diğer hassas yazma uç noktaları, `@OwnerOnly` ek açıklaması (sınıf veya metot düzeyinde) + `OwnerOnlyInterceptor` ile tek merkezden kapıya bağlanır: kesici (interceptor), zorunlu parola değiştirme kapısından sonra ve Sa-Token öncesinde çalışır; Solo / Shared modunda yalnızca `owner_user_id` ölçütünü kabul eder (süper yönetici kimliği muaf değildir), Org modunda engelleme yapmaz, dağıtım modu satırı eksikse veya değer tanınmıyorsa koşulsuz reddeder (fail-closed). Şu anda kapıya bağlı 21 yazma metodu vardır: modeller ve anahtarlar 9, MCP 3, araç kapısı 1, asistan kiracı yapılandırması 1, asistan model ayarları 1 ve üye yönetimi 7 (etkinleştirme/devre dışı bırakma dahil); GET uç noktalarına hiçbir zaman ek açıklama konulmaz. Reddetme yanıt gövdesi modül kapısıyla aynı biçimdedir: HTTP 200 + `code=403` + `data.errorCode=OWNER_ONLY`. `OwnerOnlyCoverageTest` uç nokta ailelerine göre tarama yapar: listedeki her GET dışı metot ya bu ek açıklamayı taşımalı ya da izinli listeye girmelidir (her kayıt için gerekçe yazılır, ölü kayıtlar testi kırmızıya düşürür); liste dışındaki kaynak kodda bu ek açıklamanın görülmesi de testi kırmızıya düşürür. Ayrıca ilk kurulumda oluşturulan owner hesabına, elle rol tanımlamaya gerek kalmaksızın platform yöneticisi yetkileri ve menüleri otomatik atanır (1 numaralı hesap ile dağıtım owner hesabı aynı ölçüte tabidir). Dağıtım modu geçişinin kendisi ise hala owner veya platform süper yöneticisine (`DeploymentService.changeMode`) izin verir ve bu yazma kapısının kapsamı dışındadır.

**Neden**: Tek kişilik veya küçük ekip dağıtımlarında genellikle ayrı bir "Platform Yöneticisi" rolü bulunmaz; birkaç anahtar için paralel bir RBAC yapısı kurmanın yapılandırma maliyeti getirisinden fazladır. Owner, ilk kurulumda hesabı açan kişidir ve sorumluluk sınırı nettir. Org dağıtımlarında ise birden fazla yönetici bulunur; tüm organizasyonu tek bir hesaba bağlamak yerine rol yetkilerine dönülmelidir.

**Ödünleşimler**:
- Solo / Shared altında iş modülleri gibi platform düzeyindeki anahtarlar yalnızca owner hesabını tanır; owner hesabı kullanılamaz olduğunda yapılandırma işlemleri tıkanır ve operasyon müdahalesi gerekir (dağıtım modu geçişinde platform süper yöneticisi yedek güvence olarak kalır).
- "Hassas yazma uç noktaları"nın tek tek açıkça kapıya bağlanması gerekir, bu yüzden yeni uç noktalar unutulabilir; testler yalnızca modül anahtarını değil, uç nokta ailelerini kapsayacak şekilde tamamlanmalıdır.
- Ölçüt bir yetki dizgesi değil, "dağıtım modu + owner" ikilisidir; sorun giderirken yalnızca rollere bakılmamalı, önce `sys_deployment` kontrol edilmelidir.

---

## 31. Sandbox Olmadığında Güvenlik Alt Sınırı (Üç Kademe)

**Sonuç**: Çalışma ortamı (asistanın tek kullanımlık küçük konteynerlerde betik çalıştırmasını sağlayan "sandbox") açık olsun ya da olmasın, asistan üç kademe halinde açıkça yazılmış aynı güvenlik alt sınırına uyar; bu kurallar hem dokümante edilmiş hem de koruyucu testlerle sabitlenmiştir (2026-12-17 itibarıyla).

**Mevcut durum**:
- **1. Kademe "Hiçbir Zaman Yapılmayacaklar"** (7 madde):
  1. Asistanın anlık yazdığı kodu arka ucun kendi sürecinde çalıştırmamak (ne doğrudan betik çalıştırmak ne de betiği sabit eylemlerin içine sıkıştırarak dolaylı yoldan yürütmek).
  2. Oturum klasörü dışındaki hiçbir dizine dokunmamak.
  3. Kullanıcının bilgisayarındaki gerçek dosyalara dokunmamak (yalnızca yüklenen kopyaları kabul etmek).
  4. Asistanın bağımlılık kurmasına izin vermemek.
  5. Kullanıcının yüklediği kopyaları değiştirmemek.
  6. Yazma / değiştirme / silme işlemlerinin tümünde onay kartı göstermek.
  7. Çalışma ortamı kapalıysa kapalı olduğunu açıkça söylemek, etrafından dolaşmak için başka yollar denememek.
- **2. Kademe "Yapılabilir, Ancak Her Biri Üst Sınır ve Onay Gerektirir"**: Silme / yeniden adlandırma / taşıma / klasör oluşturma (yalnızca oturum klasörüne dokunur, silinenler geri dönüşüm kutusuna gider ve 30 gün içinde kurtarılabilir; arka uç HTTP uç noktaları hazırdır, dosya çubuğu düğmeleri ön uç Büyük Parti 2 ile bağlanacaktır ve model araç tablosuna girmez); sıkıştırılmış arşiv açma ("zip bombası" saldırılarını önlemek için açılmış boyut ve dosya sayısında üst sınır bulunmalıdır; betik içinde kendi kendine arşiv açma da sandbox kotaları ve disk bekçisi tarafından sınırlandırılır); toplu işlemler (tek seferde azami adet sınırı vardır; örneğin bir betik tek seferde en fazla 200 dosya geri teslim edebilir).
- **3. Kademe "Yalnızca Sandbox'a Bırakılanlar"**: Rastgele betikler, bağımlılık kurulumu, toplu dizgi/biçimlendirme, bölme ve birleştirme, görüntü tabanlı PDF'lerde OCR (metin tanıma), formül yeniden hesaplama / makrolar / dış bağlantılar ve sürekli çalışan servisler. Bunların hiçbiri arka ucun kendi sürecinde yapılmaz; sürekli çalışan servisler (ör. `python -m http.server`, `tail -f`) daha komut eleme aşamasında reddedilir; çalışma ortamı kapalıyken belge araç kutusu yalnızca 6 sabit eylem sunar (yapıyı görüntüle / metni oku / bir sütunu değiştir / metni değiştir / farklı kaydet / Markdown'dan Word'e dönüştür) ve tam kapsamlı bir belge yeteneği gibi davranmaz.
- **Sandbox dışına çıkan çıktıların güvenilmez sayılması**: Sandbox dışına çıkan dosya / betik / kanca (hook) / yapılandırma öğelerinin tamamı güvenilmez veri olarak işlenir. Dosyalar yalnızca oturum klasörünün mevcut dosya türü izinli listesine göre kabul edilir (`.sh` / `.bat` / `.exe` / `.html` vb. kabul edilmez ve tek tek atlananlar listesine kaydedilir); sandbox'tan dönen betik veya kancalar otomatik çalıştırılmaz (geri teslim işlemi yalnızca ham baytların oturum klasörüne yazılmasından ibarettir; çalıştırmak için ayrıca `execute` üzerinden geçilmesi ve her seferinde onay kartı gösterilmesi gerekir); yüklenen orijinallerin üzerine yazılmaz (orijinaller salt okunurdur; sandbox kopyası aynı adlı bir orijinali değiştirdiyse atlanır ve kayda geçirilir, orijinal baytlar değişmez); sembolik bağlantılar geri teslim edilmez, tek dosya üst sınırını aşanlar belleğe okunmaz ve tek seferde en fazla 200 dosya teslim edilir.

**Neden**: Bu alt sınır kuralları önceden kod yorumlarına, istemlere ve üç koruyucu teste dağılmış durumdaydı; insanların ve inceleyicilerin bakabileceği eksiksiz tek bir liste yoktu. Bunları üç kademeli bir doküman haline getirip her maddeyi ihlal edildiğinde gerçekten kırmızıya dönen testlerle eşleştirmek, bu deponun "bir dahaki sefere dikkatli olmaya güvenmek yerine mekanizma düzeyinde önlem" geleneğine uygundur. 1. Kademedeki yedi maddeden "betiği sabit eylemlerin içine sıkıştırmamak" kuralı test olarak yazılamaz ve yalnızca kod incelemesine dayanır; diğerlerinin tamamı koruyucu testlerle izlenmektedir.

**Ödünleşimler**:
- Yeni araç eklerken veya bir üst sınırı gevşetirken koruyucu testlerin de eşzamanlı güncellenmesi gerekir; aksi takdirde CI kapısı kırmızıya döner.
- "Asistanın bağımlılık kurmasına izin vermemek" kuralı, onay kartı daha görünmeden komut izinli listesi tarafından engellenir (`pip` / `pip3` / `npm` / `apt` / `apt-get` / `yum` / `dnf` / `brew` komutlarının hiçbiri izinli listede değildir); izinli yorumlayıcılar üzerinden taşınan biçimler (ör. `python -m pip install`, `node -e`) elemeyi geçebilir ancak fiilen yine tek kullanımlık sandbox içinde çalışır ve 3. Kademeye girer. Sandbox içinde de kurulumun yasaklanması istenirse ayrı bir kural çerçevesi belirlenip bu kalıpların eklenmesi gerekir.
- 2. Kademenin "üst sınır + onay" gereksinimi her aracın mevcut üst sınırları ve onay kartları tarafından karşılanır; yeni eklenen geri dönüşüm kutusu uç noktalarının test kapsamı bu koruyucu testte değil, oturum dosyalarıyla ilgili testlerdedir.

**Değiştirmeden önce okuyun**:
- 1. Kademedeki herhangi bir maddeyi gevşetmeden önce kırmızı yanan bir test yazılmalıdır; test olarak yazılamayanlar kod incelemesinden geçmelidir, listeden madde silmeyin.
- Koruyucu test eşleşmeleri (tamamı `local` grubuyla birlikte koşar):
  - ① Asistanın anlık yazdığı kodu çalıştırmama: `BareAgentSandboxProbeTest.assistantBytecodeCarriesNoSandboxContextOutsideTheRuntimePackage` (`com/smartdock/assistant` bayt kodunda sandbox gövdesi ve `ShellExecuteTool` yalnızca `engine/runtime/` içinde bulunabilir), `ToolRegistryGuardTest.executeRegistersWhenRuntimeReadyWithoutBuildingRules`; yeni eklenen `SandboxSafetyFloorGuardTest.floor1ToolAndWorkspaceBytecodeNeverLaunchesProcessesOrScriptEngines` (araç / çalışma alanı / çekirdek bayt kodu doğrudan süreç veya betik motoru başlatmaz).
  - ② Yalnızca oturum klasörüne dokunma: `WorkspacePaths.normalize` ve `SessionFilesystem.resolve` yol kuralları, `WorkspacePathsTest.hostileIdsCannotClimbOutOfTheirOwnFolder`, `WorkspaceReadToolsTest.rejectsEscapesAndInvalidTargets` / `rejectsAFileLinkThatLeadsOutside` / `refusesWhenTheSessionFolderItselfWasSwappedForALink`, `WorkspaceWriteToolsTest.rejectsAbsolutePathsWithoutWritingAnything` / `rejectsParentTraversalIncludingBackupDir` / `rejectsSymlinkEscape` / `rejectsReservedSystemDirAndWhitelistExtensions`; yeni eklenen `SandboxSafetyFloorGuardTest.floor2SessionFolderBoundaryRejectsTraversalAndHostAbsolutePaths`.
  - ③ Yalnızca yüklenen kopyaları kabul etme: `AssistantWorkspaceFileController.upload` yalnızca `MultipartFile` kabul eder (sunucu yerel yolundan okumaz), `WorkspaceFileEndpointTest` yükleme sınır senaryoları; yeni eklenen `SandboxSafetyFloorGuardTest.floor3UploadOnlyTakesMultipartBytesAndNoHostFileParameters` (denetleyicideki hiçbir metot `Path` / `File` / `InputStream` türünde parametre kabul etmez).
  - ④ Bağımlılık kurmama: `CommandScreening` izinli listesi ve tehlikeli komut listesi, `CommandScreeningTest.dangerousCommandsAreHardRefused` / `commandsOutsideWhitelistAreRefused` / `escapeProneCommandsStayOutsideAndTheDangerListIsUntouched`; yeni eklenen `SandboxSafetyFloorGuardTest.floor4DependencyInstallCommandsAreRefusedBeforeTheCard`.
  - ⑤ Orijinalleri değiştirmeme: `WorkspaceStore.markOriginal` / `requireNotOriginal`, `WorkspaceDocumentStoreTest.uploadedOriginalsAreReadOnlyForWrites` / `theOwnerCanPutAnOldUploadBackAndItStaysReadOnlyForTheAssistant` / `theReadOnlyMarkSurvivesARestart`; yeni eklenen `SandboxSafetyFloorGuardTest.floor5UploadedOriginalsStayReadOnlyForTheAssistant`.
  - ⑥ Yazma / değiştirme / silme için onay kartı gösterme: `ToolRegistryGuardTest.memberSeesDefaultToolsExceptHighRiskAndAdminSeesAll` / `askRosterIsExactlyTheWriteTools` / `writeToolsLandInAskRulesOnly` / `writeToolsStayAskUnderFullAuto`; yeni eklenen `SandboxSafetyFloorGuardTest.floor6WriteEditAreConfirmGatedAndNoDeleteRenameModelToolsExist` (silme / yeniden adlandırma / taşıma / klasör oluşturma yalnızca web HTTP uç noktalarından geçer, model araç tablosunda yer almaz).
  - ⑦ Kapalıysa kapalı olduğunu bildirme: `AssistantRuntimeGate.ready()` ve `ToolRegistry` kapsamındaki `execute` / `job_output` kapıları, `ToolRegistryGuardTest.runtimeGatedToolsStayUnregisteredByDefault`, `BareAgentSandboxProbeTest.noCommandExecutionToolIsRegisteredWhenTheRuntimeIsOff`; yeni eklenen `SandboxSafetyFloorGuardTest.floor7RuntimeOffHidesExecuteAndNoAlternativeExecutorIsRegistered`.
  - Çıktıların güvenilmez sayılması: `RuntimeExecTool.copyBack` (sembolik bağlantıların atlanması, uzantı izinli listesi, tek dosya üst sınırı, orijinallerin atlanıp `originalsKept` kaydı düşülmesi, tek seferde en fazla 200 dosya); `RuntimeExecToolTest.aSymlinkMadeInsideTheSandboxIsNotFollowedWhenResultsComeBack` / `onlyTheFirstTwoHundredResultFilesComeBackAndTheRestAreCounted` / `aZipWrittenByTheScriptComesBackIntoTheSessionFolder` / `oneUnreadableResultFileDoesNotAbortTheWholeCopyBack`; yeni eklenen `SandboxSafetyFloorGuardTest.c5SandboxArtifactsAreUntrustedDataOnlyByExtensionAndNeverAutoExecuted`.

---

## 32. Marka ve Logo: Bir "Rıhtım D", Üç Renk, Dört Yerde Eşzamanlılık

**Mevcut durum**: SmartDock'un grafik amblemi "Rıhtım D"dir — sağ omzunda dairesel bir oyuk açılmış D biçimli bir liman havuzu ve oyuğun tam ortasında duran turuncu bir nokta (ajan noktası); "rıhtıma yanaşma" anlamını taşır. Üç marka rengi şunlardır: Mürekkep Siyahı `#111418`, Sinyal Turuncusu `#F25A1E` ve Krem Beyazı `#F7F3E8`. Aynı kontur kümesi (64'lük ızgara) dört yerde kullanılır ve birinde yapılan değişiklik diğer üçüyle eşzamanlı güncellenmelidir: uygulama içi amblem `frontend/src/components/BrandMark.vue` (çalışma alanı üst çubuğu; açık zeminde Mürekkep Siyahı, koyu zeminde Krem Beyazı olup iki koyu temadaki `--brand-ink` tarafından değiştirilir), tarayıcı sekme simgesi `frontend/public/favicon.ico` (Mürekkep Siyahı yuvarlatılmış kare zemin üzerinde 16 / 32 / 48 / 64 olmak üzere dört kademe), dokümantasyon sayfası simgesi `docs/images/brand-mark.svg` (aynı yuvarlatılmış kare zeminin vektörel sürümü) ve yazı logosu `docs/images/wordmark.svg` (Space Grotesk 700'ün ana hatlara dönüştürülmüş tek yol hali).

**Neden**: Önceki sürümde ("D içinde açılmış S biçimli bir yarık ve köşede duran mercan rengi bir blok") 16px boyutuna küçültüldüğünde S yarığı 2 pikselin altına düşüyor ve ayrı bir basitleştirilmiş sürüm çizilmesini zorunlu kılıyordu; sekme simgesi ise siyaha yakın kare bir zemine sahipti ve koyu renkli sekme çubuklarında neredeyse görünmüyordu. 2026-12-20 onay sayfası kararıyla (Q1-1 / Q2-1 / Q3-1 / Q4-1) "büyük şekil + tek bir vurgu noktası" yaklaşımına geçildi: boyuta göre çizim değiştirmeden tüm boyutlarda tek bir çizim kullanılıyor; turuncunun Mürekkep Siyahı ile kontrastı 5.5:1, Krem Beyazı ile 3.0:1 olup koyu zeminde ana şeklin kontrastı 12.8:1'in altına düşmez.

**Ödünleşimler**:
- Açık renkli tuvallerde turuncu noktanın kontrastı yalnızca 2.8–3.2:1 düzeyindedir, yani ana gövde değil vurgu öğesidir: uzaktan seçilmesi gereken yerlerde (sekme simgesi, topluluk avatarı) her zaman Mürekkep Siyahı yuvarlatılmış kare zemin kullanılır.
- Üç marka rengi yalnızca marka varlıklarında kullanılır, arayüz renk paletine girmez: çalışma alanı ile kurumsal yönetim panelinin ana renkleri ve grafik renkleri bunlarla birlikte değişmez.
- Yazı logosu ana hatlara dönüştürülmüş bir yoldur; harf veya harf aralığı değiştirmek görselin yeniden dışa aktarılmasını gerektirir. Yazı tipinin kendisi (Space Grotesk, tasarımcı Florian Karsten, SIL Open Font License 1.1) depoyla birlikte dağıtılmaz.

**Değiştirmeden önce okuyun**:
- Dört yerdeki eşzamanlılık ve iki koyu temadaki değerler `frontend/src/assets/styles/brandInk.test.ts` testiyle sabitlenmiştir: konturlar, yedek renkler, `--brand-ink` ve sekme simgesinin içerik parmak izi denetlenir; bir yeri değiştirip diğerini atlamak testi kırmızıya düşürür.
- Yuvarlatılmış kare zeminin köşe yarıçapı kenar uzunluğunun %23'üdür (64'lük ızgarada 14.72); amblemin zemin içindeki oranı sekme simgesi ve dokümantasyon simgesinde %75, topluluk avatarında %68'dir.
- README içindeki beş resmi diyagramın (`docs/diagrams-src/formal/*.html` kaynağından `docs/images/*.png` çıktısına aktarılan) sol üst köşesindeki logo alanı, ayrı bir kontur kopyası saklamak yerine doğrudan `docs/images/brand-mark.svg` dosyasına başvurur: logo değiştiğinde PNG çıktılarını yeniden üretmek yeterlidir (`node build-formal.mjs`); bu başvuru da testle sabitlenmiştir.

---

## 33. Uzmanlar: Yalnızca Onaylandığında Dondurulur, Yalnızca Dondurulmuş Kopya Tanınır

**Sonuç**: "Uzman", yayımlama akışına sahip bir oturum yapılandırmasıdır — persona, isteğe bağlı model ve akıl yürütme kademesi ile araç kapsamını içerir. Yönetici taslağı oluşturur; inceleme yetkisine sahip kişi onayladıktan sonra aynı kiracıdaki üyeler sohbet ekranında bu uzmanı seçerek yeni görev başlatabilir. Uzmanlar ile "görev devredilen alt ajanlar" aynı tabloda (`assistant_subagent_def`) tutulur ve `publish_status` alanının boş olup olmamasıyla ayırt edilir; uzman alt görev devretmez, ayrı bir servis başlatmaz, yalnızca ana oturumun kurulumunu değiştirir.

**Mevcut durum**:
- Yalnızca beş durum ve tek bir rota vardır: Taslak → İnceleme Bekliyor → (onay) Paylaşıldı / (ret, gerekçe zorunlu) Reddedildi; İnceleme Bekliyor geri çekilebilir; Paylaşıldı ↔ Devre Dışı; yalnızca Taslak ve Reddedildi silinebilir. İncelemenin "onaylandığı" an yapılandırma bir anlık görüntü (snapshot) olarak dondurulur (kanonik JSON + sha256, `published_snapshot` / `snapshot_sha256` alanlarına kaydedilir ve `version` değeri +1 artırılır).
- Çağırma işlemi yalnızca dondurulmuş kopyayı tanır: oturum, yeni görevin ilk mesajında `expert_id` değerini kaydeder; sonraki her turda bu anlık görüntüye göre kurulur ve sha256 doğrulaması yapar. Uzman daha sonra değiştirilse veya devre dışı bırakılsa bile açık görevler bundan etkilenmez; daha sonra silinse de (yalnızca Taslak ve Reddedildi silinebilir; yayımlanmış bir uzmanın silinebilmesi için önce düzenlenip reddedilmesi ya da düzenlendikten sonra incelemeden geri çekilip Taslak durumuna dönmesi gerekir) durum aynıdır, eski görevler o anlık görüntüyle çalışmaya devam eder.
- Paylaşıldı / Devre Dışı durumundaki bir uzman düzenlenip kaydedildiğinde İnceleme Bekliyor durumuna döner: onaylanana kadar üyeler tarafından kullanılamaz (katalogda ve seçicide görünmez), halihazırda açık olan görevler ise etkilenmez; onaylandıktan sonra hem yeni görevler hem de açık görevler bir sonraki mesajdan itibaren yeni sürüme geçer — persona, araçlar, model ve kademe bir bütün olarak birlikte değişir (anlık görüntü bölümü kurulum parmak izine dahildir; bkz. "Değiştirmeden önce okuyun"). Veritabanında yalnızca en güncel anlık görüntü tutulur; "eski görevleri sonsuza dek eski sürümde sabitleme" uygulanmaz. Devre dışı bırakma ve yeniden etkinleştirme tekrar inceleme gerektirmez.
- Düzenleme yetkisi yeni bir rol oluşturulmadan `smartdock:assistant:subagent:edit` üzerinden devam eder; yalnızca tek bir yetki dizgesi `smartdock:assistant:expert:review` eklenmiştir. Düzenleme yetkisi olan kişi yalnızca kendi oluşturduklarını değil, kendi kiracısındaki herhangi bir uzmanı değiştirebilir; incelemede sahiplik denetimi yapılmaz, yazar aynı zamanda inceleme yetkisine sahipse kendi kaydını onaylayabilir (bkz. Ödünleşimler). Üyeler salt okunur erişime ve çağırma yetkisine sahiptir; 1. fazda üyelerin kendi uzmanlarını oluşturması açık değildir.
- Üç hazır uzman (Sözleşme İnceleme / Haftalık Rapor Asistanı / Yönetmelik Soru-Cevap), kiracının değiştirdiği satırların üzerine yazmadan `(tenant_id, slug)` ile eşgüçlü (idempotent) olarak tohumlanır; çalışma zamanında yeni oluşturulan kiracılar uzman listesini ilk okuduklarında tamamlanır.
- Uzman oturumları oturum klasöründeki `AGENTS.md` dosyasını her zamanki gibi okur ve bunun için bir anahtar sunulmaz (ZCode yaklaşımına paralel olarak `injectConventions` yalnızca görev devredilen alt oturumları yönetir). Araç kapsamı üç kademelidir: Tümü / Yalnızca Salt Okunur (araç üst verisindeki risk düzeyine dayanmayan statik izinli liste) / Özel İzinli Liste; nihai araç kümesi "anlık görüntü izinli listesi ∩ rol ve kiracı kapılarıyla kırpılmış kayıtlı araçlar" kesişimidir, yalnızca daraltır ve asla genişletmez. Özel izinli liste kendi kendine yetenek okuma özelliğini içermez (sistem istemindeki yetenek kataloğu da yetenek okuma aracı da yoktur) — söz konusu yetenek okuma aracı seçilebilir listede yer almaz, çerçeve tarafından her istem birleştirildiğinde kaydedilir; onu dahil etmek izinli listeyi delmek anlamına gelir.
- Aynı durumun dört yerde farklı adlandırılması bilinçlidir: katalog kartlarının altında "Etkin · Aynı kiracıda kullanılabilir" (üyelere kullanıp kullanamayacaklarını anlatmak için), ayrıntı penceresindeki anahtarda "Etkin / Devre Dışı", "Uzmanlarım" listesi rozetinde ve ayrıntı alt bilgisinde "Paylaşıldı", hata mesajlarında ve durum makinesinde ise (yayımlama eylemini ifade etmek üzere) "Yayımlandı" yazar.
- Snowflake ID değerleri JS güvenli tam sayı sınırını aştığından uzman ID değerleri her zaman dizge (string) olarak gönderilir ve karşılaştırılır (ön uç türü `number | string`, standart olarak `String(id)` ile aranır).

**Neden**: Uzmanlar kiracı düzeyinde ortak yapılandırmalardır; tek bir kişinin yaptığı hatalı değişiklik onu kullanan herkesi etkileyeceğinden değişiklik sonrası onay denetimi zorunludur. Öte yandan "açık bir görevin yarı yolda karakter değiştirmemesi", yeniden kullanılabilir bir asistandan beklenen en temel davranıştır; bu nedenle çalışma zamanında yalnızca dondurulmuş anlık görüntü tanınır. Yeni rol üretilmemesinin nedeni, varsayılan kiracı yöneticisi ile platform yöneticisinin zaten hem düzenleme hem inceleme yetkisine sahip olmasıdır; yeni bir rol eklemek küçük ekipler için yalnızca fazladan bir yapılandırma adımı çıkarır.

**Ödünleşimler**:
- Yazar kendi kaydını onaylayabilir: tek yöneticili kurumlarda inceleyecek ikinci bir kişi bulunmadığından bu kapı onlar için açık bırakılmıştır; görevler ayrılığı için özel roller kullanılmalı ve "inceleme yetkisi" herkese dağıtılmamalıdır.
- "Yalnızca inceleme yetkisi olup düzenleme yetkisi olmayan" özel roller şu anda inceleme bekleyen uzmanları göremez (liste düzenleme yetkisine göre filtrelenir); bu tür "salt incelemeci" rolü şimdilik desteklenmemektedir.
- Uzman silindiğinde yeni görevlerde seçilemez; ancak daha önce yayımlanmış ve mevcut görevlere bağlanmış satırlar fiziksel olarak temizlenemez: o görevlerin her turu söz konusu dondurulmuş anlık görüntüyü okumak zorundadır (yumuşak silinen satırların tutulma amacı budur). Yalnızca satır gerçekten bulunamadığında (yoksa veya bu kiracıya ait değilse) normal oturuma düşürmek yerine "Uzman yapılandırması mevcut değil, oturuma devam edilemiyor" hatası verilir.
- Paylaşıldı durumundaki bir uzmanı düzenlemek onu geçici olarak üyelerin görüş alanından çıkarır (İnceleme Bekliyor durumuna döner), dolayısıyla isim değişikliği gibi küçük düzeltmeler bile inceleme bekler; "üyeler mevcut olanı kullanmaya devam etsin, düzenleme bitince geçilsin" isteniyorsa ayrı bir uzman açılmalıdır. Revizyon onaylandığı anda onu kullanan tüm açık görevler bir sonraki mesajda yeni sürüme geçer; eski görevlerin hep eski sürümde kalması için oturumun "hangi sürüme bağlı olduğunu" kaydetmesi ve geçmiş anlık görüntülerin saklanması gerekir (ayrı bir konu).
- Anlık görüntü yalnızca model yapılandırma kimliğini (ID) kaydeder, anahtarları kopyalamaz: uzmanın belirttiği model sonradan devre dışı bırakılır, silinir veya anahtarı geçersizleşirse bu uzmanı kullanan görevler gizlice başka bir modele geçmez, doğrudan hata verir (normal görevlerde "seçilen model geçersizse varsayılana dön" davranışı varken uzman görevlerinde bu geri dönüş yoktur).
- Eski bir görev açıldığında giriş kutusundaki uzman etiketi bu uzmanın güncel adını ve rengini gösterir. Uzman artık mevcut hesabın görebildiği listede değilse (üyeler yalnızca Paylaşıldı durumundakileri görür; Devre Dışı / revizyon İnceleme Bekliyor / Reddedildi / Taslak olanları göremez; silinen uzmanları ise kimse göremez), etiket yalnızca genel "Uzman" ibaresini gösterir ve görevin kendisi normal devam eder. Bu durumda da orijinal adın görünmesi için oturum uç noktasının uzman görünen adını (yumuşak silinen satırlar dahil sorgulayarak) getirmesi gerekir; bu ayrı bir konudur.
- Uzman tanımları ve inceleme günlükleri kiracı düzeyinde yapılandırma ve denetim verisidir; "kişisel verilerin temizlenmesi" ve tekil kullanıcı silme süreçlerine girmez, kiracı kapatıldığında birlikte silinir. Silinen yazarlar inceleme bekleyenler listesinde "Bilinmiyor" olarak gösterilir.

**Değiştirmeden önce okuyun**:
- Durum makinesinin tüm kuralları `support/ExpertStateMachine.java` içindedir ve geçersiz geçişlerin tamamı 409 döner; yazma yolları `service/AssistantExpertWriteService.java` içindedir, düzenleme / inceleme / etkinleştirme-devre dışı bırakma işlemlerinin tümü `lock_version` koşullu güncellemesi taşır ve uyuşmazlıkta 409 "Uzman başka biri tarafından değiştirildi, lütfen yenileyip tekrar deneyin" döner (düzenleme formunda, formdaki "Kaydet ve İncelemeye Gönder" işleminin gönderme adımı da dahil olmak üzere "Az önce başkası değiştirdi, lütfen yenileyip tekrar deneyin" şeklinde gösterilir; inceleme, etkinleştirme/devre dışı bırakma ve "Uzmanlarım" listesindeki gönderme ile geri çekme işlemleri arka uç mesajını olduğu gibi gösterir).
- Dondurulmuş alan kümesi, kanonik JSON ve sha256 mantığı `support/ExpertSnapshotCodec.java` içindedir: anlık görüntüye alan eklerken hem canonicalize hem de `ExpertSnapshotCodecTest` birlikte güncellenmelidir, aksi takdirde eski anlık görüntülerin doğrulaması başarısız olur.
- "Yalnızca Salt Okunur" seçeneğinin hangi araçları verdiği `AssistantAgentFactory` içindeki statik listedir (`PLATFORM_READ_ONLY_TOOLS` / `expertReadOnlyToolNames`): yeni salt okunur araç eklendiğinde hem liste hem `AssistantAgentFactoryExpertToolsTest` güncellenmelidir; risk düzeyine göre dinamik çıkarıma çevirmeyin.
- Uzman satırları görev devretme kataloğuna sızmamalıdır: `JdbcSubagentDefCatalog` ve alt ajan listesi `publish_status` alanının boş olup olmamasına göre filtreler (eski yazma yollarının SQL sorguları `AND publish_status IS NULL` taşır); koruyucu testler `AssistantSubagentDefExpertGuardTest` / `SubagentSqlContractTest` içindedir.
- Bağlama doğrulaması (aynı kiracı + Paylaşıldı + anlık görüntü mevcut) `AssistantExpertService.bindExpert` içinde, çalışma zamanı doğrulaması `verifySnapshot` içindedir. İki noktada da doğrulama geçmezse sessizce normal oturuma düşürmek yerine istisna fırlatılır — kullanıcı açıkça uzman seçmişken sessizce normal asistana dönülmesi yakalanması en zor hata türüdür. `verifySnapshot` silinmemiş satırlarda bulamadığında yalnızca geçmiş oturumların sürebilmesi için yumuşak silinen satırları da katarak bir kez daha arar (yeni bağlamalar `bindExpert` üzerinden yürür ve yumuşak silinen satırlar geçemez); koruyucu test `ExpertSnapshotCodecTest.服务校验快照_专家已删除但冻结快照完好_历史会话继续按快照运行` içindedir.
- Avatar rengi `color` bir istek gövdesi alanıdır (veritabanına gerçek kaydı 2026-12-22 son incelemesinden sonra başlamıştır, öncesinde formda tıklamak yalnızca önizlemeyi değiştiriyordu): yalnızca `#rrggbb` kabul eder ve küçük harfe çevirir; yeni kayıtta verilmezse varsayılan maviyi kullanır, düzenlemede verilmezse mevcut rengi korur; diğer biçimler 400 döner. Üç hazır uzman sırasıyla kendi rengini alır (Sözleşme İnceleme turuncu `#d97706` / Haftalık Rapor Asistanı yeşil `#1f8a5b` / Yönetmelik Soru-Cevap mor `#7c3aed`). Ön uç avatarı çizmeden önce doğrular (geçersizse tema renk belirtecine değil, uzman varsayılan mavisi `#2f5fd0` değerine döner), ardından beyaz yazı kontrastı ≥ 4.5:1 olacak biçimde otomatik koyulaştırır (`expertAvatarSafeColor`, renk tonu sabit, en fazla %60); gradyanın ikinci ucu saf siyaha %28 karıştırılır (tema yazı rengi `--app-text` karıştırılmaz; böylece açık ve koyu temalarda görünüm aynı kalır ve beyaz yazı kontrastı her ikisinde de ≥ 4.5:1 olur) — veritabanında ve anlık görüntüde her zaman ham renk değeri saklanır, form renk kutucukları da aynı kuralla çizilir.
- Paylaşıldı / Devre Dışı uzmanlarda "Kaydet ve İncelemeye Gönder" tıklandığında ön uç yalnızca kaydetmeyi çağırır — kaydetmenin kendisi zaten İnceleme Bekliyor durumuna döndürür, üzerine bir gönderme isteği daha eklemek 409 üretir. Yalnızca Taslak / Reddedildi / yeni oluşturulan kayıtlar "kaydet + gönder" iki adımını çalıştırır.
- Kurulum parmak izinin her iki ucu aynı kaynaktan üretilmelidir: fabrika inşa tarafı (`AssistantAgentFactory.create`) ile karşılaştırma tarafı (`AssistantRuntimeContextResolver.currentAssemblyFingerprint`) aynı formülü kullanır — kiracı yapılandırması + bu turda fiilen geçerli model penceresi + internet erişimi biti + modül sürümü + uzman anlık görüntü bölümü (`ExpertAssemblyPolicy.assemblyKey`: yalnızca kuruluma katılan alanlar alınır, persona tam metni katılmadan sha256 özetine sıkıştırılır). Uzman model sabitlediyse hesaplama uzman modeline göre yapılır; kullanıcının varsayılan zincirine göre hesaplamaya geri dönmeyin (aksi halde her mesajda uyuşmazlık olup yeniden inşa edilir); anlık görüntüde kuruluma katılan alanları değiştirirken `assemblyKey` de eşzamanlı güncellenmelidir.
- Her turda uzman anlık görüntüsünü okuma adımı (`applyExpertThinkTier`), "günlük tur kotasını düşme + kullanıcı mesajını / RUNNING run kaydını yazma" adımından sonra yer alır: hata durumunda fırlatmadan önce mevcut run koşullu sonlandırılmalı ve tur hakkı iade edilmelidir, bunu telafi dışına çıkarmayın; iş istisnaları olduğu gibi fırlatılır, veritabanı arızaları ise ön uca ham veritabanı hatası sızdırmadan 503 "Uzman yapılandırması geçici olarak kullanılamıyor, lütfen daha sonra tekrar deneyin" mesajına çevrilir. Oturum satırı okunurken veritabanı arızası yaşanırsa uzman bağlanmamış gibi devam edilir (varsayılan oturum davranışı değişmez); gerçekten uzmana bağlı oturumlar ise agent oluşturma adımında fail-closed olarak sonlandırılır.
- Kendi kendine yetenek okuma anahtarı `ExpertAssemblyPolicy.skillSelfService` olup `AssistantSkillGateMiddleware` kurucusunun beşinci parametresi üzerinden etkili olur (kapalı = yetenek okuma aracı kaydedilmez, yetenek kataloğu eklenmez). Varsayılan olarak açıktır, normal oturumlar etkilenmez.
- Toplu etkinleştirme/devre dışı bırakma işlemi `ids` girdisini (sırayı koruyarak) tekilleştirir; aynı ID hem `ok` hem `failed` içinde bulunmaz.
- Uzmanın belirttiği model ID üzerinden çözümlenir, geçersizse doğrudan hata fırlatır (`AssistantModelFactory.resolveConfigById`): bunu varsayılan zincire geri dönecek şekilde değiştirmeyin.
- DDL ve yetki tohumları: `backend/script/sql/baseline/01_schema.sql` (tablo ve sütunlar), `02_reference.sql` (yetki noktası `smartdock:assistant:expert:review`), `03_identity.sql` (kaynak işaretli yerleşik alt ajan tohumları), `04_role_menu.sql` (rol yetkilendirmeleri) ve artımlı göç `migration/20261221_expert_autoread.sql`; tablo değişikliklerinde `deploy/sql/initdb/` ile `deploy/sql/verify-schema.sql` eşzamanlı güncellenmelidir (`DeploySqlSyncTest` ile sabitlenmiştir).
- Formda "Çalışma Kuralları Enjekte Edilsin mi" anahtarı yoktur: bu alan uzman oturumlarında işlevsiz olduğundan arayüzde gösterilmez.

---

## Daha Derinlemesine

| Ne Görmek İstiyorsunuz | Nereye Bakmalı |
|---|---|
| Kod yapısı ve modül sınırları | [Mimari Tasarım](architecture.tr.md) |
| Profil Motoru veri modeli ve entegrasyon protokolü | [Profil Motoru Derinlemesine Dokümanı](profile-engine.tr.md) |
| Ajanın kurulum zinciri ve olay protokolü | [Ajan Motoru Derinlemesine Dokümanı](agent-engine.tr.md) |
| Belirli bir kararın alındığı zamanki seçenekler ve ödünleşimler | [Karar Kayıtları Dizini](decisions/README.tr.md) |
| Sırada ne var ve açıkça yapılmayacaklar | [Yol Haritası](roadmap.tr.md) |
