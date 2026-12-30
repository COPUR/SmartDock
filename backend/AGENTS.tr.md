[中文](AGENTS.md) | [English](AGENTS.en.md) | **Türkçe**

# AGENTS.md

Bu dosya, bu depodaki kodla çalışırken yapay zeka kodlama ajanlarına rehberlik sağlar. Tasarımı, dahili ana depodaki aynı adlı dosyayı temel alır (salt okunur; ana depo referansları yalnızca `.workshop/` dahili belgelerinde tutulur ve asla git'e yazılmaz) ve smart-dock açık kaynak sürümünün mevcut durumuna göre uyarlanmıştır.

## Proje Genel Bakışı

SmartDock backend — RuoYi-Vue-Plus 5.6.1 tabanlı, **Kullanıcı Profilleme + Yapay Zeka Asistanı çift motorlu** olarak konumlandırılmış çok kiracılı (multi-tenant) bir platformdur (eski veri toplama modülü yerleşik demo seviyesine çekilmiştir).

- Spring Boot 3.5 / Java 21 / PostgreSQL 17 / MyBatis-Plus / Sa-Token (JWT) / Redisson / Undertow
- Çerçeve temel paketi: `org.dromara`; kurum içi iş mantığı paketi: `com.smartdock`
- Yerel geliştirme portu: **8090** (8080/80 diğer oturumlara ayrılmıştır, işgal edilmemelidir)

## Derleme ve Çalıştırma

- **Paketleme (testleri atlayarak)**: `.workshop/tmp/package-backend.ps1` kullanın (dahili olarak yerel Maven deposu + JDK 21 içerir; sistem PATH'indeki mvn 3.6.1 çok eskidir, doğrudan kullanmayın)
- **Çalıştırma**: `.workshop/tmp/start-backend-8090.ps1` (demo veritabanı + anlık görüntü Redis geçersiz kılması + `-Duser.timezone=GMT+8`; bağlantı parametreleri için bkz. `.workshop/`, asla git'e yazmayın)
- **Giriş noktası**: `ruoyi-admin` → `org.dromara.DromaraApplication`; çıktı: `ruoyi-admin/target/ruoyi-admin.jar`
- **Aktif profil**: `dev` (Maven profilleri: local/dev/prod, `@profiles.active@` aracılığıyla enjekte edilir)
- ⚠️ **JAR dosyası çalışan backend tarafından kilitlenir — paketlemeden önce mutlaka süreci durdurun**
- ⚠️ Tam paketlemede modül atlamak için `-pl` kullanmayın (geçmişte hata örnekleri var); tek modül derlemesinde kullanılabilir

## Testler

- JUnit 5, `@Tag("local"/"dev"/"prod")` ile filtrelenir; **varsayılan olarak skipTests=true olduğundan testleri çalıştırmak için `-DskipTests=false -Dsurefire.groups=local` eklenmelidir**
- Testler `ruoyi-admin/src/test/java/org/dromara/` (sistem/asistan/bekçi testleri) ve `ruoyi-modules/ruoyi-profile-engine/src/test/java/com/smartdock/` (profilleme/analitik saf fonksiyonlar) arasında dağılmıştır
- Mevcut temel çizgi: tüm local grubu tamamen yeşil (kesin sayılar için en son kapanış kaydını esas alın, eski sayılara atıf yapmayın) — yeni özellikler mutlaka `@Tag("local")` saf fonksiyon birim testleriyle birlikte gelmelidir (yazım şekli için bkz. `AnalyticsSessionizerTest`)
- ⚠️ Saf birim testlerinde Spring'e bağlı `JsonUtils` kullanılamaz (statik başlatma patlar); kendi Jackson `ObjectMapper` nesnenizi kullanın
- ⚠️ Çapraz doğrulama için varsayılan Maven deposunu kullanın; boşluk içeren `-Dmaven.repo.local`, Surefire'ın `-javaagent` başlatmasının başarısız olmasına yol açar
- ⚠️ `MapstructUtils.CONVERTER` tek seferlik static final bir bağlamadır; salt Mockito stub'lama etkili olmadığında halihazırda bağlanmış mock'u yansıma (reflection) ile okuyup onun üzerinden stub'layın

## Modül Mimarisi

```
ruoyi-admin/          # Spring Boot giriş noktası (DromaraApplication), tüm modülleri bir araya getirir
ruoyi-common/         # 24 altyapı alt modülü (core/mybatis/redis/satoken/security/tenant/web/
                      #   encrypt/sensitive/translation/excel/oss/sms/mail/social/idempotent/
                      #   ratelimiter/job/log/sse/websocket/json/doc/bom)
ruoyi-modules/        # İş modülleri:
  ruoyi-system          # Sistem yönetimi (kullanıcı/rol/menü/kiracı/sözlük…)
  ruoyi-profile-engine  # ★ Profil Motoru + Davranış Analitiği Merkezi (com.smartdock.profile + com.smartdock.analytics)
  ruoyi-assistant       # Yapay Zeka Asistanı (ana zinciri AgentScope yönetir; Spring AI yalnızca arka plan işleri)
  ruoyi-assistant-spi   # Asistan genişletme arayüzleri
  (toplama-demo-modülü) # Çok görevli toplama demosu (görev/yapılacak/denetim asgari döngüsü); modül dizini dahili kod adı içerir, dosya adıyla arayın
  ruoyi-ai-billing      # Yapay zeka ölçüm ve faturalandırma
  ruoyi-file-security   # Dosya güvenlik incelemesi
  ruoyi-risk            # Risk davranışları
  ruoyi-job             # SnailJob zamanlanmış görevler
script/sql/           # baseline/ (tam temel şema) + migration/ (artımlı, dosya adı tarih sırasıyla)
```

## Temel Mimari Kalıplar

- **Kimlik doğrulama (Auth)**: Sa-Token + JWT; mevcut kullanıcıyı statik olarak almak için `LoginHelper`; giriş kimliği biçimi: `userType:userId` (örn. `"00:1"`)
- **Katmanlama**: `controller/` + `domain/{bo,vo,dto}/` + `mapper/` + `service/{impl}/`; Entity sınıfları `BaseEntity` sınıfından, Mapper arayüzleri `BaseMapperPlus<T>` arayüzünden türetilir
- **Nesne eşleme**: MapStruct-Plus (derleme zamanında `target/generated-sources/annotations/` altında üretilir)
- **Sayfalama**: `BaseMapperPlus.selectPageList(PageQuery)` → `TableDataInfo<T>`
- **Çoklu kiracılık (Multi-tenancy)**: MyBatis-Plus kiracı eklentisi `tenant_id` alanına göre filtreler; kiracılar arası işlemler `TenantHelper` üzerinden yürütülür (⚠️ `dynamic` süper yöneticinin kiracı geçiş durumunu siler; önce kaydedip sonra geri yükleyin)
- **DI**: `@RequiredArgsConstructor` + `private final` (`@Autowired` yasaktır)
- **Yanıtlar**: Her zaman `R<T>` (200 = başarılı); `ServiceException` genel hata yakalayıcı üzerinden **HTTP 200 + R.fail(code)** döndürür — istemci tarafı yalnızca res.ok değerine değil, mutlaka body.code değerine bakmalıdır
- **Hız sınırlama**: `@RateLimiter` (dağıtık, ruoyi-common-ratelimiter); **İdempotentlik**: `@RepeatSubmit` (aynı uç noktaya 5 sn içinde tekrarlanan POST istekleri reddedilir; doğrulama yaparken ≥ 7 sn sleep kullanın)
- **Konteyner**: Undertow; **Zaman dilimi**: sabit GMT+8

## Profil Motoru (`ruoyi-profile-engine`) — Bu Deponun Çekirdek Modülü

`com.smartdock.profile` (profilleme) + `com.smartdock.analytics` (analitik), "herhangi bir iş entegrasyon protokolü → model / segmentasyon / inceleme → trafik analitiği" uçtan uca hattını oluşturur.

### Alt Alanlar

- **event/** — Olay yayınlama gerçeklemesi: şema doğrulaması (**kayıtsız olaylara her zaman izin verilir**, yalnızca zorunlu alanlar ve tipler doğrulanır) → kimlik çözümleme → `insertIgnore` idempotent yazma → özne kaydı upsert; kayıt başına bağımsız transaction (REQUIRES_NEW; tek bir bozuk kayıt tüm partiyi çökertmez)
- **identity/** — Kimlik grafı: `resolveAndLink` anonim ↔ oturum açmış kullanıcı birleştirme; paylaşılan tarayıcıda hesap değiştirilmesi **karşı tarafın kimliğini asla taşımaz**
- **engine/** — Puanlama motoru, boyut SPI'ı, yeniden hesaplama tetikleyicileri (iş kaynağına göre birleştirilmiş debounce), model anlık görüntü zinciri (`prev_snapshot_id`)
- **model/ + operator/** — Model JSON yapılandırması, gruplama (binning) / puanlama operatörleri
- **protocol/ + schema/** — Entegrasyon protokolü manifest'i, Şema kayıt defteri
- **segment/ + review/** — Segmentasyon (kural + statik liste, üye anlık görüntüleri), düşük puan incelemesi (tekrarlı bildirimleri önlemek için tekilleştirilmiş)
- **analytics/** — Oturum yeniden oluşturma (açık sessionId öncelikli / 30 dakikalık bölme / ilk olaya sabitlenmiş örtük anahtar), günlük özetler, huni / elde tutma (retention) / özel analitik, CSV ile geçmişe dönük veri ekleme

### Bu Modülün Kesin Kuralları (Zincirleme Hatalardan Ders Çıkarılmıştır)

1. **Mapper sınıfları `.mapper` ile biten paketlerde bulunmalıdır** — yanlış pakete konulursa sessizce kayıt dışı kalır (MapperScan paket adına göre eşleşir)
2. **jsonb yazımı**: Özel SQL sorgularında açıkça `::jsonb` kullanılmalıdır; JSON sütunları çıktı olarak string döndüğünde API katmanında normalize edilmelidir
3. **MyBatis anotasyonları**: `<script>` içinde `<` ifadesini `&lt;` olarak yazın; script olmayan anotasyonlarda doğrudan `<` kullanın
4. **Elle yazılan SQL'in kiracı eklentisi enjeksiyonu nedeniyle "sütun mevcut değil" hatası vermesi**: `@InterceptorIgnore(tenantLine="true")` ekleyin ve SQL içinde `tenant_id` koşulunu açıkça bulundurun (bkz. `AnalyticsSessionMapper`)
5. **eventUid idempotentliği**: Tekrarlanan `(tenant, source, event_uid)` hata fırlatmadan false döndürür; kayıt defteri (ledger) yalnızca ekleme (append-only) modundadır
6. **Oturum yeniden oluşturma kilidi + transaction**: Kilit, transaction commit sınırını dışarıdan sarmalıdır (TransactionTemplate kilit içinde olmalıdır), aksi halde eşzamanlı yeniden oluşturmalar benzersiz anahtar çakışmasına girer; okuma penceresi 30 dakika sola kaydırılır
7. **Otomatik özetleme 2 sn debounce kullanır**: Olay yazımından sonra doğrulama yapmadan önce ≥ 5 sn sleep uygulanmalıdır
8. `com.smartdock` taraması yapılandırmada üç yerde kayıtlı olmalıdır (başlatma sınıfı / bileşen taraması / yarn — mevcut yapılandırmayı esas alın, silmeyin)
9. PG `GROUP BY` takma adları (alias) büyük-küçük harfe duyarlıdır: `GROUP BY 1,2` kullanın, `GROUP BY dayOffset` değil

## Yapılandırma Notları

- Port 8090; PostgreSQL 17; demo veritabanı ve Redis bağlantı parametreleri yalnızca `.workshop/` içinde bulunur (gitignored)
- SQL izleme: P6Spy; API dokümantasyonu: `/api-docs`; SSE: `/resource/sse`
- Snowflake ID (`ASSIGN_ID`); mantıksal silme: `del_flag`; denetim alanları otomatik doldurulur (createDept/createBy/createTime/updateBy/updateTime), elle set etmeyin

## Eşlikçi Frontend Projesi

Frontend projesi `../frontend` dizinindedir (Vue 3 + Vite + Element Plus + TS). Backend uç noktalarını değiştirirken **frontend tarafı mutlaka eşzamanlı kontrol edilmelidir**:

| Backend | Frontend |
|---------|----------|
| `ruoyi-profile-engine/.../query/*Controller` | `../frontend/src/api/**/core/{profile,analytics}.ts` |
| Veri toplama demo modülü `.../controller/` | `../frontend/src/api/**/core/task.ts` |
| BO/VO alan değişiklikleri | `../frontend/src/views/**` altındaki ilgili sayfanın form kuralları (rules) / tablo sütunları / TS arayüzleri |
| Yeni yetki dizgesi | `sys_menu` perms + frontend `v-hasPermi` (üç parçalı biçimde olmalıdır) |

## Kodlama Stili

- Java 21; yapıcı (constructor) enjeksiyonu `@RequiredArgsConstructor` + `private final`
- Tüm dönüş tipleri `R<T>` olmalıdır: `R.ok()` / `R.fail()` / `R.warn()`
- Yeni kodlarda Jackson (ruoyi-common-json) kullanın, Fastjson kullanmayın
- Yorum stili: "Ne" olduğunu değil "neden" öyle yapıldığını anlatan Çince Javadoc

## Kodlama Kırmızı Çizgileri (2026-11-17, Yalnızca "Sessiz Hataya Yol Açanlar")

p3c'deki 56 kural ve kılavuzun tek tek gerçek testlerle elenmesinden türetilmiştir; biçimlendirme ve adlandırma kuralları kapsam dışıdır (2026-11-13 adlandırma kararıyla zaten yönetilmektedir).

- **`@Transactional` her zaman `rollbackFor = Exception.class` olarak yazılmalıdır**: Varsayılan olarak yalnızca `RuntimeException` durumunda geri alma (rollback) yapar; checked exception'lar **verinin yarım commit edilmesine** neden olur. Mevcut 112 kullanımın tamamında bu ifade yer alır (2026-11-22 ölçümü: 109 import yazımı + 3 paket adlı yazım); yeni kodda istisna yapmayın.
- **`Executors.new*` yasaktır** (`newScheduledThreadPool` / `newSingleThreadScheduledExecutor` hariç): İş parçacığı havuzları (thread pool) açık parametrelerle `ThreadPoolExecutor` + **adlandırılmış ThreadFactory** kullanmalıdır; sınırsız kuyruklar görev biriktiğinde reddetmek yerine sınırsızca kuyruğa alır ve thread dump tamamen `pool-1-thread-N` ile dolar. Yasaklı kullanım şu an 0 adettir (Parti 11, 2026-11-22: önceki 1 adet `AssistantAttachmentService.PARSE_EXECUTOR` davranışı değişmeden eşdeğer `ThreadPoolExecutor(1, 1, 0L, MILLISECONDS, LinkedBlockingQueue, threadFactory)` biçimine dönüştürüldü; muaf tutulan iki zamanlayıcı fabrikanın ayrıca 4 kullanımı vardır). JDK 21 sanal iş parçacığı fabrikaları `newVirtualThreadPerTaskExecutor` / `newThreadPerTaskExecutor` de yasaklı listesindedir — kullanmak için önce bu kural değiştirilmelidir.
- **`new BigDecimal(double)` yasaktır**: İkili (binary) yuvarlama hatası tutar mutabakatında bir kuruşluk farka yol açar; `new BigDecimal(String)` veya `BigDecimal.valueOf` kullanın.
- **foreach içinde üzerinde dönülen koleksiyonu değiştirmeyin**: Silmek için `removeIf` kullanın, değiştirmek için önce `new ArrayList<>(src)` ile kopyalayın; aksi halde çalışma zamanında CME oluşur.
- **Null olabilecek değişkenlerde `degisken.equals("sabit")` yazmayın**: Ters çevirerek `"sabit".equals(degisken)` yazın. **Bu kural otomatik kapı (gate) yapılmamıştır** (Parti 11 kararı Q3=1, 2026-11-22): ilk bildirilen "temizlenecek 3 mevcut kullanım" yanlış pozitifti — `TenantHelper:200` öncesinde `isNotBlank` koruması vardır, `AiBillingService:283` değeri `substring` kaynağından gelir, `SvgXssScanner:68` değeri ise `toLowerCase` dönüş değeridir; üçü de null olamaz. Metin taraması "null olabilir" ile "kesinlikle null değil" ayrımını yapamadığından kod inceleme (review) kriteri olarak bırakılmıştır.
- **`SimpleDateFormat` paylaşılan statik alan yapılmaz**: Dahili Calendar iş parçacığı güvenli (thread-safe) değildir, eşzamanlılık altında tarihler birbirine karışır; yeni kodda `DateTimeFormatter` tercih edin (mevcut durumda 0 statik, 8 yerel new kullanımı var ve olduğu gibi korunuyor: 3 adet import yazımı `DateUtils:133/146`, `AiUsageController:166`; 5 adet `java.text.` tam nitelikli ad yazımı `AiCreditController:219`, `AssistantActionService:222`, `AnalyticsService:1513/1952/1955`).

Yukarıdaki 6 kuraldan **1 / 2 / 3 / 4 / 6 numaralı olanlar Parti 11'den (2026-11-22) itibaren hata veren testlerdir**: `org.dromara.test.arch.CodeRedlineTest` (`@Tag("local")`, tüm local grubuyla birlikte çalışır), sıfır toleranslıdır, beyaz listesi veya temel çizgisi yoktur; ihlal anında kırmızıya döner ve `dosya:satir` düzeyinde raporlanır. Tarama kapsamı yalnızca `src/main/java` dizinidir (test kodunda geçici thread pool oluşturmak geçerlidir). **Kod incelemesiyle tamamlanan kaçırma alanları (false negative)**: `new BigDecimal(degisken)` (değişken double olduğunda metin taraması anlayamaz), `for (x : servis.listeAl())` gövdesi içinde koleksiyon değiştirme (alıcı nesne izlenemez), thread pool yapıcı parametreleri (kapı yalnızca "kısayol fabrika metodu kullanılmış mı" diye bakar — `new ThreadPoolExecutor(1, 1, 0L, MS, kuyruk)` adlandırılmış fabrika verilmeden de geçebilir, ancak yukarıdaki "açık parametreler + adlandırılmış ThreadFactory" şartını karşılamaz). **Bilinen yanlış pozitif alanları**: foreach döngü gövdesindeki lambda / asenkron görev içinde koleksiyon değiştirme (aslında daha sonra çalışır), yerel değişkenin üzerinde dönülen koleksiyonla aynı adı taşıması — kapı uyarı verdiğinde önce bu iki durumdan biri mi diye bakın; kapıda muafiyet yorumu yoktur, öyleyse yazım şeklini değiştirin. Kural kontrolcüsü yerleşik öz-denetim içerir (yakalanması gereken örnekler yakalanmalı, geçerli olanlar geçmelidir); regex bozulursa anında kırmızı verir.

## Paket Hijyeni ve Katmanlama Kapıları (2026-11-17'den İtibaren Zorunlu)

Altı kural `ruoyi-admin` birim testlerinde çalışır (`org.dromara.test.arch.*`, `@Tag("local")`; `PackageMigrationGuardTest` varsayılan olarak `@Tag("dev")` değerindedir, tüm kapıları çalıştırmak için `-Dsurefire.groups=local,dev` ekleyin), **kırmızı çizgi "yalnızca azalır, asla artmaz" ilkesidir**:

1. **Yeni kod yalnızca `com.smartdock.<alan>.<katman>` içine girer**; `com.smartdock.assistant.legacy` legacy'dir (2026-11-19 Parti 2'de eski kökten tüm ağaç olarak yeniden adlandırılmıştır, eski kök sıfırlanmıştır, yeniden adlandırma kaydı için git log'a bakın), **yalnızca düzenlemeye izin verilir, yeni dosya eklenemez** (**Parti 9'da tüm ağaç 0 dosyaya indirilerek sıfırlanmıştır, yeniden canlandırılması yasaktır** — geçmiş temel çizgi bölümü `legacyOrgAssistantFiles` sıfırlamayla birlikte silinmiştir; geri dönüş `PackageMigrationGuardTest.batch9LegacyTreeMustBeAbsentFromClasspath` tam ağaç yokluk bekçisi + `PackageHygieneTest` çift ağaç 0 dosya doğrulaması ile engellenir).
2. **Satır içi tam nitelikli sınıf adları yasaktır**: Kaynak kodu satırlarında `org.dromara.` / `com.smartdock.` / `java.util.` tam paket adları geçemez (import'lar, yorumlar ve string sabitleri hariçtir). Import kullanımına geçin; gerçekten alternatif bir yazım yoksa satır sonuna `// arch-ignore-fqn` ekleyip nedenini açıklayın.
3. **Controller yalnızca yetki / parametre / kiracı / yanıt sarmalama işlerini yapar**: Metot 40 satırı aşarsa Service katmanına taşıyın; Controller doğrudan `*Mapper` enjekte edemez ve asistan modülü dışındaki `*Service` sınıflarını ödünç alamaz (ArchUnit bayt kodu düzeyinde denetler; alanlar, dönüş değerleri, parametreler ve çağrıların tümü sayılır).
4. **Uç nokta çıktılarında `R<Map<String, Object>>` kullanılamaz** (List içine sarılmış hali dahil): Güçlü tipli `*Vo` tanımlayın; sözleşme dondurulmuştur, alan değiştirmek kırıcı değişiklik (breaking change) sayılır.
5. **domain üst katmanları import edemez** (Parti 1 Kural 7, sıfır tolerans): `com.smartdock.*` altındaki domain paketi service / controller / infrastructure / mapper paketlerini import edemez — katmanlar arası geçiş için `domain/gateway` arayüzü ve `infrastructure` gerçeklemesi oluşturun; temel altyapı paketleri (`org.dromara.common` vb.) üst katman sayılmaz.
6. **Yeni kök service katmanının legacy bağımlılığı yalnızca azalabilir, artamaz** (Parti 1 Kural 8, 2026-11-17'de sıfırlandı; Parti 3'ten itibaren kod satırlarındaki **satır içi** tam nitelikli adlar da hesaba katılır): `com.smartdock.*` içindeki service paketinin `com.smartdock.assistant.legacy.*` paketini import etmesi veya satır içinde kullanması doğrudan kırmızı verir (satır içi kullanım yalnızca `PackageHygieneTest#RULE8_INLINE_ALLOWED` içinde ismen muaf tutulan Parti 3 mevcut borçlarıyla sınırlıdır; sayı takiplidir, hem artışta hem güncellenmemiş azalışta kırmızı verir); eski kök `org.dromara.assistant` Parti 2'de tüm ağaç yeniden adlandırılarak ortadan kaldırılmıştır, geri dönüş kaynak kodu sıfır doğrulaması (`PackageHygieneTest` eski kök dört yol sayımı) + classpath bekçisi (`PackageMigrationGuardTest`) ile engellenir; tüm legacy bağımlılıkları gateway üzerinden toplanarak infrastructure katmanına alınmalıdır.

Mevcut ihlaller `backend/ruoyi-admin/src/test/resources/arch-baseline.json` içinde dondurulmuştur. **Bir ihlali düzelttiğinizde ilgili satırı silin** (artık satır kalırsa liste çürümesini önlemek için test kırmızı verir); listeye yeni satır eklemek yasaktır.

```bash
# Kapıları çalıştır (beş test sınıfı: kodlama kırmızı çizgileri + paket hijyeni + katmanlama + yetki parçası + ad değişikliği bekçisi; sonuncusu dev etiketlidir, groups parametresini ekleyin)
mvn -P local -DskipTests=false -pl ruoyi-admin -am test \
  -Dtest=CodeRedlineTest,PackageHygieneTest,LayeringTest,PermSegmentGuardTest,PackageMigrationGuardTest \
  -Dsurefire.groups=local,dev -DfailIfNoTests=false -Dsurefire.failIfNoSpecifiedTests=false
# Taşıma/büyük temizlik sonrası tüm temel çizgiyi yenile (mevcut tüm ihlalleri dondurur, dikkatli kullanın)
ARCH_BASELINE_UPDATE=1 mvn -P local -DskipTests=false -pl ruoyi-admin -am test -Dtest=PackageHygieneTest,LayeringTest
```

### Dört Katmanlı Yerleşim (Yeni Kod Nereye Konur)

| Ne Konur | Paket | İzin Verilen Import'lar |
|---|---|---|
| Giriş noktası / yetki / yanıt sarmalama | `controller/` | service, `domain/bo`, `domain/vo` |
| Kullanım senaryosu orkestrasyonu | `service/` | `domain/*`, gateway arayüzleri, mapper (yalnızca kendi tabloları) |
| Varlıklar (Entity) / değer nesneleri (Value Object) | `domain/model/` | service, controller, infrastructure import edilmez (MyBatis anotasyonlarına izin verilir) |
| Arayüz menüsü | `domain/gateway/` | Yalnızca domain tipleri + port sözleşmesinin gerektirdiği çerçeve tipleri (örn. `Flux` / `AguiEvent`; bu modülün service/mapper/legacy katmanlarına dokunamaz) |
| Menü gerçeklemesi | `infrastructure/` | gateway arayüzleri, legacy, üçüncü taraf istemciler |
| Tablo erişimi | `mapper/` | MyBatis-Plus |

### Gateway Ne Zaman Oluşturulur

- **Oluşturulur**: Modüller arası çağrılar, akış (streaming) / uzun süreli bağlantılar, dış servisler (gerçeklemesi değişebilecek olanlar)
- **Oluşturulmaz**: Modülün kendi tek tabloluk CRUD işlemleri (`BaseMapper` zaten bir soyutlamadır), yalnızca tek bir gerçeklemesi bulunan dahili metotlar

### Motor Çekirdeği (Dondurulmuş — İş Hatlarına Göre Taşınmaz)

`core`(54) / `tools`(12) / `automation`(14) asistan motorunu oluşturur; iş katmanındaki controller/service/mapper/bo/vo sınıfları dokunuldukça kademeli olarak taşınır. Motor paketlerinin taşınıp taşınmayacağına Parti 9'da ayrıca karar verilecektir; eski kökün yeniden adlandırılması için Karar Panosu 12D'ye (Parti 2) bakın.

### Salt Okunur Referans Depoları Listesi

Yapısal referans depoları `D:\Git\git-github\java-study` altındadır (yerelde salt okunur). Lisans katmanları: Apache-2.0 / MIT (ArchUnit, cargotracker, dddsample vb.) fikir ve yaklaşım almak için kullanılabilir; COLA (LGPL-2.1) ve halo (GPL-3.0) yalnızca yapısal inceleme içindir, **kod aktarımı kesinlikle yasaktır**; JavaNote'ta LICENSE yoktur, yalnızca kavram okunabilir, kod aktarımı yasaktır. Tam liste için bkz. `docs/agents/external-code-references.md`.

## Güvenlik Kuralları

- Yeni uç noktalar mutlaka `@SaCheckPermission` taşımalıdır (yalnızca gerçekten anonim beyaz liste gerektiren uç noktalarda `@SaIgnore` + servis katmanı öz-denetimi + `@RateLimiter` kullanılır; çerçevenin yerleşik anonim uç noktaları yalnızca giriş/captcha/SSE kapatma vb. ile sınırlıdır, iş modüllerinde şu an anonim uç nokta yoktur)
- Yetki dizgeleri **mutlaka üç parçalı biçimde olmalıdır** (`analytics:center:query`); iki parçalı dizgeler süper yönetici `*:*:*` joker eşleşmesiyle uyuşmaz
- Token / parola / açık metin IP asla loglanmaz
- İstemciden gelen `createBy`/`updateBy`/`tenantId` alanlarına güvenmeyin — çerçeve bunları otomatik doldurur
- Kiracı izolasyonu sert sınırdır: kiracılar arası veri birleştirme yapılmaz
- **ID ile "bir kullanıcıya ait" kaynak çekilirken ikincil sahiplik doğrulaması zorunludur**: `@SaCheckPermission` yalnızca "bu uç noktayı çağırabilir misin" kontrolü yapar, "bu kayıt sana mı ait" kontrolü yapmaz; okuma sonrasında `tenantId` + `userId` doğrulaması yapılmalıdır (emsaller: `AssistantMemoryService#edit`, `RunLedgerService#ensureConversation`), aksi halde ID değiştirilerek başkasının verisi okunabilir.
- **Sunum katmanında da veri maskeleme uygulanmalıdır**: Telefon numarası / e-posta / kimlik numarası alanlarına `@Sensitive` ekleyin (şablon: `SysUserVo:64,70`); **depolama şifrelemesi ≠ sunum maskelemesi**.

## Veritabanı Kuralları

- ID'ler Snowflake `ASSIGN_ID` olmalıdır, otomatik artım (auto-increment) yasaktır; iş tablolarında mantıksal silme `del_flag` kullanılır, fiziksel silme yasaktır
- Yeni tablolar mutlaka `tenant_id` içermelidir (`tenant.excludes` listesine girmediği sürece)
- **DDL değişiklikleri kalıcı hale getirilmelidir**: `script/sql/baseline/` içindeki ilgili dosya + `script/sql/migration/` altında tekrar çalıştırılabilir (idempotent) yeni taşıma (migration) betiği
- Büyük tablo işlemleri partilere bölünmeli ve tur sayısı sınırlandırılmalıdır (bkz. `ProfileRetentionJob`: tur başına 10.000 satır, üst sınır 100 tur)
- **Benzersizlik mutlaka veritabanı benzersiz indeksi (unique index) ile sağlanmalıdır**, "önce sorgula sonra ekle" yasaktır: eşzamanlılık altında kaçınılmaz olarak kirli veri üretir (doğru örnek: `uk_profile_event_uid` = `(tenant_id, source, event_uid)`).
- **Yabancı anahtar (foreign key) ve cascade yasaktır**: İlişkiler uygulama katmanında kurulur (mevcut veritabanında 0 yabancı anahtar vardır, böyle korunmalıdır); yabancı anahtarlar mantıksal silmeyi, partili temizliği ve kiracı bazlı veritabanı kurulumunu engeller.
- **SQL parametreleri her zaman `#{}` kullanmalıdır**: `${}` yalnızca MyBatis-Plus tarafından üretilen `${ew.xxx}` için serbesttir (mevcut 3 kullanımın tamamı çerçeve enjeksiyonudur); elle yazılan SQL'de `${}` görülmesi doğrudan SQL enjeksiyonu yüzeyidir.

## Menü ve Navigasyon (Q9-1, 2026-12-16)

`sys_menu` navigasyon yapısında yalnızca üç düğüm türü bulunur: `M` dizin (genişletilebilir, alt öğe içerebilir), `C` sayfa (tıklanabilir rota), `L` metin ayırıcı (yalnızca tek satırlık başlık gösterir, tıklanamaz ve genişletilemez); `F` düğme yetki noktasıdır ve navigasyon yapısı değerlendirmesine katılmaz. Kapı: `org.dromara.test.system.SysMenuStructureTest` (`@Tag("local")`), `baseline/02_reference.sql` + `baseline/04_role_menu.sql` nihai durumunu gerçek anlamda tarar (ve taşıma betikleri ile temel çizgiyi satır satır eşzamanlı karşılaştırır); menü değişikliklerinde bu kapı mutlaka yeşil kalmalıdır.

**R1–R3 Kesin Kuralları**

- **R1 Aynı üst düğüm altında tür karıştırılmaz**: Aynı `parent_id` altında `M` ile `C`/`L` aynı anda bulunamaz; `L` yalnızca `C` ile aynı üst düğümü paylaşabilir (veya tek başına bir metin ayırıcı grubu olabilir), `M` yalnızca dizin/sayfa barındırabilir, `F` ise hem sayfaya hem dizine bağlanabilir (navigasyon türüne dahil edilmez).
- **R2 Gerçek `L` düğüm sözleşmesi**: `menu_type='L'` veritabanında gerçek bir `L` olmalıdır (frontend `permission.ts` bileşeni `L` için yeniden yazılan rotaları ayıklar, `SidebarItem.vue` ise metin başlığı olarak işler); alanları sabit olarak `path='#'`, `component=NULL`, `query_param=NULL`, `perms=''`, `visible='0'`, `status='0'`, `module_key='core'`, `icon='#'` değerlerindedir ve **alt düğümü olamaz**. `L` yalnızca "ilgili grupta en az 1 görünür sayfası bulunan" rollere verilir (doğrudan rol adına göre sabit kodlanmaz, sayfa yetkilerinden türetilir); sayfası olmayan rollere `L` verilmez, böylece kenar çubuğunda tek başına boş başlık oluşması önlenir. Geçmişten kalan `12071`/`12072` (`M` + `path='#'` grup başlığı) için frontend uyumluluk kodu şimdilik korunmaktadır, yeni kodda yenisini üretmeyin.
- **R3 Tıklanabilir derinlik ≤ 2**: Kenar çubuğu kökünden görünür `C` sayfasına kadar yalnızca gerçek `M` dizin katmanları sayılır (`L` ve `path='#'` eski metin grupları katman sayılmaz); 2 katmandan fazla `M` içeren sayfalar (örneğin eski Risk Kontrol Merkezi 9080 → Risk Kontrol Yapılandırması 11910(M) → Sayfa) düzleştirilmelidir ve frontend değiştirilerek etrafından dolaşılmamalıdır. `getRouters` ağaç kurulumu, sayfanın üst ve ata düğüm yetkilerine sahip olmasını gerektirir; taşıma veya tür değişikliği sonrasında "rolün mevcut sayfalarından" geriye doğru türeterek yetki zincirini tamamlayın.

**Beş Kapı (Gizli Düğümler Dahil Tüm Veri)**

- **G1**: Aynı üst düğüm altında `order_num` tekrar edemez (gizli düğümler ve `F` dahil tüm türler); yeni ekleme veya taşıma sonrasında numaraları aralık bazında düzenli ayırın.
- **G2**: Hiç alt düğümü olmayan `M` dizini bulunamaz (gizli dizinler de denetlenir; boş gizli dizinleri doğrudan `sys_role_menu` + `sys_menu` tablolarından silin).
- **G3**: Aynı üst düğüm altında türler karıştırılmaz (`M` ile `C`/`L` aynı üst düğümü paylaşmaz; `L` yalnızca `C` ile aynı üst düğümü paylaşır) ve her `L` satırının alanları R2 ile uyumlu olmalıdır.
- **G4**: Görünür `C` sayfalarının `M` dizinleri üzerinden tıklanabilir derinliği ≤ 2 olmalıdır.
- **G5**: Gizli sayfalar (`visible='1'` olan `C`) `remark` alanında giriş noktasını `入口菜单=<menu_id>` olarak belirtmelidir ve bu giriş menüsü mevcut, `C`/`M` tipinde, görünür, normal durumda ve kendisi dışında bir düğüm olmalıdır; gerçekten arayüz girişi olmayan gizli sayfalar `TRUE_HIDDEN_PAGES` test sabitinde kayıtlı olmalı ve `remark` alanında doğrudan bağlantısı ile yapılacak işi (TODO) yazılmalıdır, boş açıklamayla geçiştirilemez.

**Sistem (1) altında order aralıkları**: Doğrudan sayfalar `1..9` aralığını alır; "Arka Ofis Yönetimi" `L=10`, altındaki sayfalar `11..19`; "Çalışma İzleme" `L=20`, sayfaları `21..28`; "Destek ve Geri Bildirim" `L=30`, sayfaları `31..33`. Gruplar arası sayfa taşımalarında rol yetkileri de birlikte gözden geçirilmelidir.
**Gizli sayfa girişi yorum formatı**: `remark` içine `入口菜单=<menu_id>` yazın (`SysMenuStructureTest` tarafından eşleştirilen "giriş menüsü" belirteci; sade bir açıklama içerebilir, ör. `入口菜单=101 (Rol Yönetimi → Kullanıcı Ata)`); menüleri değiştirirken `baseline/02_reference.sql` (Q3_Q9_MENU_START işaret bloğu içinde) ile yeni/mevcut `migration/*.sql` içindeki karşılık gelen bölümü senkronize edin; her iki taraftaki DML tutarlı olmalıdır, çünkü `SysMenuStructureTest` temel çizgiyi migrasyon öncesi duruma ayırır ve migrasyonları uyguladıktan sonra alan bazında karşılaştırır.

## API Tasarımı

- Mevcut kurallar: sorgular için GET / yazma için POST; DELETE, toplama demo modülünde eski kullanım olarak mevcuttur — yeni uç noktalar mevcut stili izlemelidir; HTTP fiillerini değiştirmeden önce aynı yoldaki çakışmaları kontrol edin
- Sayfalama: `PageQuery` girdi → `TableDataInfo<T>` çıktı; dışa aktarma için FastExcel (ruoyi-common-excel) kullanın
- **Sayfalama üst sınırlı olmalıdır**: `PageQuery.DEFAULT_PAGE_SIZE = Integer.MAX_VALUE` (`PageQuery.java:74`) — `pageSize` geçilmemesi tüm tabloyu sorgulamakla eşdeğerdir; yeni uç noktaların tümünde `Math.min(…, 100)` kullanılmalıdır (bkz. `AssistantActionController:65`, `ProfileQueryService:157`).
