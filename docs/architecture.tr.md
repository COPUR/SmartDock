[中文](architecture.md) | [English](architecture.en.md) | **Türkçe**

# SmartDock Mimari Rehberi

Bu belge, "bu kod tabanını okuyup anlamak" isteyen geliştiricilere yöneliktir: önce genel katmanlı yapıyı anlatır, ardından kritik karar noktalarını modül bazında inceler.

> **Kod hiyerarşisini katman katman okumak için**: bkz. [Arka Uç Mimarisi Detaylı İncelemesi](backend-architecture.tr.md) (derleme katmanları / dört katmanlı paket yapısı / alan bazlı iş arayüzleri / uçtan uca ajan hattı; çekirdek sınıf ve metot tabloları dahil) ve [Ön Uç Mimarisi Detaylı İncelemesi](frontend-architecture.tr.md) (başlatma zinciri / dinamik yönlendirme ve yetkiler / istek katmanı / üç asistan barındırıcısı ve AGUI olay tüketimi). Bu belge, iki detaylı inceleme için dizin ve çapraz referans niteliğinde modül düzeyinde bir genel bakış sunar; çelişki durumunda detaylı incelemelerdeki `file:line` kanıtları esas alınır.
>
> **Akış şemaları ve kontrol listeleri içeren web sürümü için**: [Arka Uç Geliştirici El Kitabı](backend-dev-manual.tr.html) (12 bölüm · 34 diyagram) ve [Ön Uç Geliştirici El Kitabı](frontend-dev-manual.tr.html) (13 bölüm · 20 diyagram) doğrudan tarayıcıda açılabilir; diyagramlardaki metinler seçilip kopyalanabilir, geniş diyagramlara tıklanarak yakınlaştırma yapılabilir.

## 1. Genel Katmanlı Yapı

![SmartDock Teknik Mimarisi](images/architecture.svg)

[Bu şema net görünmüyor mu? Yakınlaştırarak görüntüleyin →](diagrams.tr.html#architecture)

Yukarıdaki şema modül düzeyinde bir görünümdür (iki motor + yerleşik demo + platform bileşenleri + veri ve dış servisler); [README](../README.tr.md)
içindeki resmi sistem mimarisi şeması (`images/architecture-system.png`) portları, bağlantı türlerini ve bileşen açıklamalarını tek bir çizimde toplar; kodu okurken bunu esas alın.

Aşağıda aynı katmanlı yapının depodaki yerleşimi gösterilmektedir:

```
┌─ frontend (Vue3 + Element Plus)
│    views/smartdock/{mission,todo,audit,notice,dashboard,profile}   ← mikro çekirdek sayfa ailesi
│    api/smartdock/core/*                                            ← sözleşme katmanı (arka uç uç noktalarıyla bire bir)
├─ ruoyi-admin (bileşim kökü)
│    web/adapter/*    ← modüller arası port bağdaştırıcıları (bildirim köprüsü / denetim sondası); bağımlılık yönleri burada birleşir
│    com.smartdock.shared.bootstrap  ← ilk başlatmada owner oluşturma (boş DB'de ilk hesap; belirteç ortam değişkeninden)
├─ ruoyi-modules
│    ruoyi-mission            mikro çekirdek (hiçbir iş modülüne bağımlı değil)
│    ruoyi-profile-engine     profil motoru (yalnızca ortak modüllere bağımlı)
│    ruoyi-file-security      dosya güvenliği (ruoyi-system port arayüzlerine ve ruoyi-risk bildirimine bağımlı; gerçeklemelere değil)
│    ruoyi-risk / ruoyi-ai-billing / ruoyi-assistant
│    ruoyi-system             platform temeli + paylaşılan yönlendirme bileşenleri (modül kapıları / dağıtım kipi / zorunlu parola değişimi) + eklenti pazarı
└─ ruoyi-common/*     RuoYi çatı ortak modülleri (mybatis/satoken/redis/oss/...)
```

**Temel Bağımlılık Kuralı**: Mikro çekirdek hiçbir kardeş modülü import etmez; modüller arası iş birliği her zaman
"port arayüzlerinin tüketici tarafta tanımlandığı, uygulamaların ise admin bileşim kökünde (web/adapter) yer aldığı" tek yönlü bağımlılıkla sınırlandırılır.

## 2. Mikro Çekirdek (ruoyi-mission, paket com.smartdock.mission)

### 2.1 Veri Modeli (Üç Ana Tablo + Bildirimler)

- `task`: Görev başlığı. `status ∈ {DRAFT, COLLECTING, CLOSED}` üç durumlu;
  `assignee_user_ids` (hedef üyeler) ve `auditor_user_ids` (inceleyiciler) JSONB dizileridir,
  `audit_mode = PUBLISHER` (yayımcı tarafından doğrudan inceleme).
- `task_field`: Dinamik alan tanımı. `field_type ∈ {text, number, date, select, multi_select, attachment}`,
  select ailesi `options` dizisi taşır, `required` değeri 0/1'dir.
- `submission`: Gönderim. Aynı (task, user) için birden fazla satır **çoklu sürüm** anlamına gelir (version artarak ilerler),
  `status ∈ {PENDING_AUDIT, APPROVED, REJECTED}`; `data` JSONB alan değerlerini saklar.
- `notice`: Uygulama içi bildirimler. `dedup_key` + kısmi benzersiz indeks (yalnızca koşulu sağlayan satırlarda geçerli olan benzersizlik kısıtı; `uk_notice_dedup`) ile idempotent iletim sağlanır.

### 2.2 Durum Makinesi ve Temel Değişmezler

![Yerleşik demo: Görev ve gönderim durum makinesi](images/business-flow.svg)

[Bu şema net görünmüyor mu? Yakınlaştırarak görüntüleyin →](diagrams.tr.html#business-flow)

Aşağıda aynı durum makinesinin metin sürümü yer almaktadır (kesin geçiş koşulları için kodu esas alın):

```
Görev:   DRAFT ──publish──▶ COLLECTING ──close(devam eden teslimlerin denetlenmesi gerekir)──▶ CLOSED
Teslim:  (yok) ──submit──▶ PENDING_AUDIT ──approve──▶ APPROVED
                                  └──reject──▶ REJECTED ──yeniden-gönder(yeni sürüm)──▶ PENDING_AUDIT
```

- Üyeler yalnızca `COLLECTING` aşamasındayken gönderim yapabilir; mevcut bir PENDING_AUDIT/APPROVED kaydı varken mükerrer gönderim yapılamaz.
- İade sonrası yeniden gönderim yeni bir sürüm oluşturur, eski sürümler salt okunur olarak korunur (denetim izi).
- `audit` tablosu her kararı yalnızca ekleme (append-only) şeklinde kaydeder, `trail` uç noktası ise bunları gönderim bazında toplayarak yeniden oynatır.

### 2.3 Yetki Çapaları (Minimum Küme)

| Yetki Dizgesi | Kullanım Amacı |
|---|---|
| `smartdock:task:list/add/edit/publish` | Yayımcı tarafı |
| `smartdock:submission:submit` | Üye tarafı (gönderim / gönderimlerim) |
| `smartdock:audit:audit` | İnceleme kararları ve kuyruğu |
| `smartdock:notice:list` | Uygulama içi bildirimler |

`GET /task/{id}`, üç parçalı `{task, fields, mySubmission}` yapısını döndürür; böylece ön uç detay sayfası tüm veriyi tek seferde alır.

## 3. Profil Motoru (ruoyi-profile-engine, paket com.smartdock.profile)

Olay kaynaklı (event-sourced) mimarinin üç tablosu: `profile_event` (ham olaylar, `source` bazında alanlara ayrılır) →
`profile_score_dimension`/`profile_score_rule` (boyut ve kural yapılandırması) →
`profile_score_snapshot` (puan anlık görüntüleri, geçmişi korur). Yeniden hesaplamalar `profile_recalc_batch` toplu işlem kaydıyla iz bırakır.

Sorgu uç noktaları (çapa `profile:score:query`): `/profile/subject/page` (özne sayfalaması),
`/profile/score/{source}/{subjectId}` (en güncel anlık görüntü + geçmiş), `/profile/dimension/list`.

Yeni bir iş alanını entegre etmek yalnızca iki adım gerektirir: `profile_event` üzerinden olay yazın (veya admin uç noktasındaki publish API'sini kullanın),
boyut kurallarını yapılandırdıktan sonra recalc tetikleyin—motor kodunu değiştirmeye gerek yoktur.

Parti 1–4, tek bir olay defterini paylaşmaya devam ederek bu temel üzerinde dört alt alan genişletir:

| Alt Alan | Çekirdek Tablolar | Açıklama |
|---|---|---|
| Ortak Protokol | `profile_protocol`, `profile_schema_registry`, `profile_identity_link/merge` | `profile.protocol/v1` kaydı; hafif Schema doğrulaması; anonim → oturum açmış kimlik birleştirme |
| Puanlama Modeli | `profile_score_model`, `profile_model_run/snapshot` | Gruplama (binning) + ağırlık tabanlı JSON modeli; RFM yalnızca bir ön ayardır; anlık görüntü zinciri eğilimleri bağlar |
| Etiket Segmentasyonu / Gözden Geçirme | `profile_segment*`, `profile_review_queue`, `profile_engine_config` | Kural / statik liste tabanlı segmentasyon; düşük puan gözden geçirmede mükerrer kuyruğa almayı bastırma; kaynak bazlı otomatik yeniden hesaplama anahtarı |
| Analitik Merkezi | `analytics_session/daily/funnel` | Oturumlaştırma (açık sessionId veya 30 dakikalık bölümleme) → günlük özet → eğilim / huni / elde tutma / özel |

Analitik Merkezi yeni izleme noktası eklemez: `profile_event` yapısını yeniden kullanır (tek kaynak yaklaşımı kapsamında tüm olay yazımları yerleşik birleşik kaynakta toplanır).
Veri sisteme yalnızca iki yoldan girer: dahili iş sistemleri olay protokolünü (`ProfileEventPublisher`), çevrimdışı veriler ise CSV içe aktarımını kullanır;
her iki yol da idempotensi ve Schema doğrulamasından geçer (harici web sitesi veri toplama uç noktası 2026-10-23 tarihinde kaldırılmıştır).

## 4. Dosya Güvenliği (ruoyi-file-security, paket com.smartdock)

OSS yükleme olayı → `OssUploadedEventListener` kayıt oluşturma, değerlendirme sırası (sıra değiştirilemez):

```
⓪ Koruyucu sert engelleme (makro / sahte uzantı / hassas sözcük eşleşmesi → REJECTED)
⓪.5 Geri bildirim / asistan kategori muafiyeti (EXEMPT)
① Genel ana anahtar
② Yönetici muafiyeti
③ Kategori inceleme gereksinimi yapılandırması
④ Diğerleri → PENDING (manuel inceleme kuyruğu)
```

İnceleme kararları `FILE_REVIEW_REJECT` bildirimleri üretir (admin içindeki FileReviewNoticeAdapter aracılığıyla mikro çekirdek bildirim tablosuna köprülenir).

## 5. Ajan Çalışma Zamanı (ruoyi-assistant)

- Agent'lar `agentId` bazında AGUI kayıt defterine kaydedilir ve tek noktadan `POST /agui/run/{agentId}` üzerinden giriş yapar (yerleşik `smartdock-assistant` asistan uygulaması; bu uç nokta starter jar tarafından sağlanır, bu deponun kaynak kodunda yer almaz);
- SSE akışı: ön uç `api/smartdock/assistant/aguiClient.ts` üzerindeki `fetch + ReadableStream` ile çalışır (`utils/sse.ts` uygulama içi bildirim EventSource bağlantısıdır, sohbet akışı değildir);
- Üç katmanlı araç döngüsü: 21 platform aracı (`ToolRegistry`) + 3 adet `BizToolProvider` SPI (mission/profile/analytics, toplam 14 iş aracı) + kiracı düzeyinde MCP; sayfa bağlamı sohbet penceresiyle birlikte taşınır;
- Oturum durumu `agentscope` şemasına kaydedilir (JDBC state store, bağımsız şema izolasyonu);
- Faturalandırma: ai-billing içinde cüzdan/puan çift hatlı yapısı (`tenant_wallet`, `ai_credit_ledger`);
  idempotensi anahtarı yalnızca aynı abonelik içindeki yinelenen çerçeveleri kapsar, abonelikler arası veya agent yeniden oluşturulduktan sonraki yeniden oynatmalar yine de mükerrer ücretlendirmeye yol açabilir (bu sınır `BillingModelDecorator` yorumlarında kabul edilmiştir);
- Paket yapısı: yeni kod yalnızca `com.smartdock.assistant.<katman>` içine yazılır, dört katmanın her birinin rolü şöyledir—
  controller yalnızca kapı bekçiliği yapar (yetki/parametre/yanıt sarmalama), service kullanım senaryolarını orkestre eder,
  domain varlıkları (`model/`) ve katmanlar arası arayüzleri (`gateway/`) barındırır, infrastructure ise gateway uygulamalarını içerir;
  `com.smartdock.assistant.legacy` ağacının tamamı Parti 9'da (2026-11-21) sıfırlanarak kaldırılmıştır ve dizin artık mevcut değildir; yeniden legacy dizini oluşturmayın (ayrıntılar için `backend/AGENTS.md` içindeki kalite kapısı bölümüne bakın).

### 5.1 Platform Dönüşümü Ortak Bileşenleri ve Uzantı Pazaryeri (2026-12-14)

Platform dönüşümü kapsamında eklenen kodlar için yeni bir Maven modülü açılmamış, alanlarına göre mevcut üç modüle yerleştirilmiştir:

| Paket | Bulunduğu Modül | Sorumluluk | Temel Sınıflar |
|---|---|---|---|
| `com.smartdock.shared.module` | `ruoyi-system` | İş modülü geçitleri ve anahtarları: HTTP uç noktalarını `@ModuleEndpoint` aidiyetine göre engelleme; arka plan görevleri için `@ModuleEntry` + `ModuleGate`; anahtar yazma girişi, bağımlılık kapanışı, denetim ve geri yükleme noktaları | `ModuleGateImpl`, `ModuleGateInterceptor`, `ModuleEndpointRegistry`, `ModuleSwitchService`, `ModuleCatalogService` |
| `com.smartdock.shared.deployment` | `ruoyi-system` | Dağıtım kipleri (`solo` / `shared` / `org`) ve owner: kip değiştirme, geri dönüş kontrolleri ve modül yönetimi kimlik ölçütleri | `DeploymentService`, `DeploymentModes`, `DeploymentController` |
| `com.smartdock.shared.security` | `ruoyi-system` | Zorunlu parola değiştirme: bayrak okuma, katı geçit engellemesi, izin listesi ve istisna işleme | `PwdChangeRequiredInterceptor`, `PwdChangeRequiredPaths`, `PwdChangeFlagService` |
| `com.smartdock.shared.bootstrap` | `ruoyi-admin` | İlk başlatmada owner oluşturma: `/auth/bootstrap` durumu ve oluşturma işlemi, parolanın `smartdock.bootstrap.token` yapılandırma öğesinden (ortam değişkenleriyle uyumlu) okunması | `BootstrapController`, `BootstrapService`, `BootstrapTokens` |
| `com.smartdock.market` | `ruoyi-system` | Uzantı pazaryeri: katalog / detay / kurulum / etkinleştirme-devre dışı bırakma / güncelleme / kaldırma / kaynak yönetimi, manifesto doğrulaması ve tek tip yanıt | `ExtensionMarketController`, `ExtensionMarketService`, `ExtensionManifestValidator`, `ThemeExtensionHandler` |
| `com.smartdock.assistant.market` | `ruoyi-assistant` | Pazaryerindeki beceri paketi ve bağlayıcı olmak üzere iki uzantı türünün veritabanına kayıt işleyicileri | `SkillPackExtensionHandler`, `ConnectorExtensionHandler` |

> Modül geçitleri ve anahtarlarının değerlendirme ölçütleri için [Tasarım Ödünleşimleri](design-decisions.tr.md) Madde 26'ya; üç dağıtım kipi ile Çalışma Alanı / Kurumsal Yönetim Paneli görev dağılımı için Madde 27'ye; ilk kurulumda owner oluşturma için Madde 28'e; uzantı pazaryerinin kimlik bilgisi olmadan yalnızca manifesto yayınlaması için Madde 29'a; Solo / Shared hassas yazma uç noktalarının yalnızca owner tanıması için Madde 30'a; uzman incelemesi, dondurulmuş anlık görüntüler ve yetkiler için Madde 33'e bakın.
>
> Resmi uzantı manifestosunun başlangıç verisi tohumlaması (seeding) `ruoyi-admin` içindeki `com.smartdock.market.support.ExtensionCatalogSeeder` altında yer alır ve manifesto dosyası `backend/ruoyi-admin/src/main/resources/market/official-catalog.json` dosyasıdır.

## 6. Ön Uç Sözleşme Katmanı

`frontend/src/api/smartdock/core/` arka uç noktalarıyla bire bir eşleşir ve ön uç ile arka uç arasındaki **tek doğruluk kaynağıdır**:
RuoYi yakalayıcısı `R<T>` zarflarını olduğu gibi döndürürken, `TableDataInfo` için yalın `{total, rows}` döndürür—
paket açma işlemi core katmanı içinde tek tip yapılır, sayfalar yalnızca iş verisi şekillerini tüketir.

## 7. Test Haritası

- Mikro çekirdek durum makinesi / üç taraflı yetkilendirme: `ruoyi-mission` modül testleri
- Motor puanlama / yeniden hesaplama: `ruoyi-profile-engine`
- Adaptör köprüleme (kiracılar arası geçiş / idempotensi): `ruoyi-admin/src/test/.../adapter`
- Ön uç: 122 vitest test dosyası (AGUI çerçeve ayrıştırma / asistan durum geçişleri / belirteç geçitleri vb.; `environment` hâlâ `node` değerindedir, jsdom bileşen bağlama testi ve E2E yoktur); kesin test senaryosu sayısı için ilgili çalıştırmadaki `npm test` çıktısı esas alınır
