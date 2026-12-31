[中文](AGENTS.md) | [English](AGENTS.en.md) | **Türkçe**

# AGENTS.md

Bu belge, yaygın yapay zeka kodlama hatalarını azaltmak amacıyla AI kodlama ajanlarının smart-dock projesindeki çalışma biçimini sınırlar ve düzenler. Tasarımı büyük ölçüde dahili ana depodaki aynı adlı dosyayı temel alır (ana deponun konumu ve salt okunur kullanım kuralları yalnızca `.workshop/` dahili belgelerinde kayıtlıdır; kesinlikle git'e yazılmaz ve tek bir karakteri bile değiştirilmez) ve açık kaynak sürümünün konumlandırmasına göre uyarlanmıştır. Projeye özgü kurallar bu temel üzerine eklenmeye devam edilebilir.
Ödünleşim notu: Bu kurallar en hızlı tamamlamadan ziyade temkinli olmayı ve doğrulanabilirliği önceliklendirir. Çok küçük ve basit görevlerde süreç duruma göre sadeleştirilebilir.

## Başlangıç Kontrol Listesi (Her Yeni Oturum / Model Değişikliği Öncesinde Zorunlu)

1. Bu AGENTS.md dosyasını okuyun; backend değişikliği yapacaksanız ayrıca `backend/AGENTS.md`, frontend değişikliği yapacaksanız ayrıca `frontend/AGENTS.md` dosyasını okuyun
2. `.workshop/plans/` içinde dosya adına gömülü tarihi en güncel olan plan grubunu okuyun (aynı güne ait birden fazla dosya varsa hepsini okuyun; bulmak için `ls -t .workshop/plans/ | head` yardımcı olur); 2. Aşama yetkili planı `phase2-development-plan.html` dosyasıdır
3. `git log --oneline -10` ile en son çapa noktasına hizalanın — tamamlanma durumu için yalnızca git log esas alınır; eski belgelere veya eski anlık görüntülere dayanarak mevcut durumu çıkarmak yasaktır
4. `.workshop/logs/phase2-profile-analytics.md` dosyasının son iki bölümünü okuyun (son yapılanlar / sıradaki adımlar)
5. Mevcut aşamada değiştirilecek metotların / dosyaların gerçekten var olduğunu grep ile doğrulayın
6. Bu çalışma yeni bir gereksinim veya yeni bir parti ise: **karar onay HTML'inin üretildiğini ve öz denetimden geçtiğini** doğrulayın (kriterler için bkz. §6 Ön Koşul Kesin Kuralları ve Üç İçerik Kapısı) — **onay sayfası yoksa işe başlanmaz**; sayfa henüz üretilmediyse önce onu üretin
7. Rapor verin: "X okundu, Y yapılmaya hazır, Z'nin varlığı doğrulandı"

---

## Çalışma Alanı Dizin Yapısı

```
D:\Git\git-gitee\smart-dock\   # Tek depo: ön uç + arka uç (açık kaynak)
├── backend/                  # Arka uç (Spring Boot 3.5 + Java 21 + PostgreSQL 18, RuoYi-Vue-Plus 5.6.1 tabanı)
│   └── AGENTS.md             # Ayrıntılı arka uç kuralları <- arka uç değiştirmeden önce okuyun
├── frontend/                 # Ön uç (Vue 3 + Vite + Element Plus + TypeScript, Node>=20.19)
│   └── AGENTS.md             # Ayrıntılı ön uç kuralları <- ön uç değiştirmeden önce okuyun
├── .workshop/                # Oturum çalışma alanı (tamamen gitignored; dahili belgeler asla git'e girmez)
│   ├── plans/                #   Plan HTML/MD, karar panoları, kabul istemleri, tasarım belgeleri
│   ├── logs/                 #   Okunabilir çalışma günlükleri (ne/neden/nasıl doğrulandı)
│   ├── tmp/                  #   Geçici betikler/projeler/günlükler — temizlemek için bu dizini silin
│   ├── scripts/              #   Kalıcı işletim betikleri (başlat/durdur/paketle/sıfırla)
│   ├── evidence/  shots/     #   Kanıt ekran görüntüleri / demo veri çekirdekleri
│   └── BLUEPRINT.md / BOOT_PROMPT.md / HANDOFF_PROMPT.md ...  # Geçmiş atölye belgeleri
├── docs/                     # Herkese açık belgeler (README seti, mimari/kullanım/dağıtım)
└── README.md
```

---

## Çıktı Yerleşimi Kesin Kuralları (Açık Kullanıcı Talebi — İhlali Yeniden İşlem Gerektirir)

**Tüm ajan çıktıları yalnızca bu depodaki `.workshop/` altında yer alan özel alt dizinlere konulmalıdır; dosyaları rastgele yerlere dağıtmak kesinlikle yasaktır.**

| Çıktı Türü | Standart Yol | Açıklama |
|---------|---------|------|
| Plan HTML / Plan MD / Karar onay sayfaları / Kabul istemleri / Tasarım belgeleri / Karar kayıtları | `.workshop/plans/` | gitignored, commit edilmez |
| Sade dilli çalışma günlüğü | `.workshop/logs/` | Her parti kapanışında mutlaka eklenir |
| Geçici betikler, geçici projeler (node/playwright vb.), komut günlükleri, doğrulama çıktıları | `.workshop/tmp/` | Adlandırmada tarih + amaç belirtilir, kullanım sonrası hemen silinir |
| Kalıcı operasyon betikleri (başlat-durdur/paketleme/sıfırlama) | `.workshop/scripts/` | |
| Kanıt ekran görüntüleri, mutabakat anlık görüntüleri | `.workshop/evidence/` | |
| Demo veri tohumları (seed) | `.workshop/shots/` | |
| Oturum görselleştirme HTML'i (karar onay sayfaları / öncesi-sonrası karşılaştırmaları) | **Yalnızca** `.workshop/plans/` konumuna yazılır (tek yetkili kaynak) | Oturum görselleştirme dizinine / ev dizinine / C sürücüsündeki herhangi bir konuma yazılmaz; önizleme için depo içi dosyayı `file://` ile açın (2026-11-19 kullanıcı kural değişikliği, "çift yazma" kaldırıldı) |
| Playwright `take_screenshot` varsayılan çıktısı | `frontend/.playwright-mcp/` | gitignored, commit edilmez |

### Yasaklı Davranışlar

- ❌ Sistem `/tmp` dizinine (`C:\Users\<user>\AppData\Local\Temp` dahil), ev dizinine, diğer sürücü köklerine veya depo dışındaki herhangi bir konuma yazmak — **ZCode oturum görselleştirme dizini `C:\Users\<user>\.zcode\cli\artifacts\…` dahil** (bu dizin ana uygulama tarafından sağlansa da bu deponun çıktı dizini değildir, içine kesinlikle HTML yazılmaz; 2026-11-19'da kullanıcının doğrudan uyarısı üzerine eklendi)
- ❌ Çıktıları doğrudan depo köküne veya `.workshop/` köküne düz olarak bırakmak — yeni bir çıktı türü için karşılık gelen bir dizin yoksa `.workshop/` altında **özel bir alt dizin oluşturun**
- ❌ `.workshop/` dahili belgelerini git'e commit etmek
- ❌ Karar onay sayfalarını / öncesi-sonrası karşılaştırma sayfalarını oturum görselleştirme dizinine veya ev dizinine yazmak (yalnızca `.workshop/plans/` geçerlidir; kullanıcıya verilen bağlantılar her zaman depo içi yollar olmalıdır)
- ❌ İç ağ IP'lerini, parolaları, gerçek kişi/şirket/okul adlarını veya e-posta adreslerini git tarafından izlenen herhangi bir dosyaya (bu dosya dahil) yazmak

### Dışa Açık Görünürlük (2026-11-02 Eklendi)

- **`.workshop/` tamamen gitignore kapsamında kalır; "yalnızca bir kısmını gönderme" gibi hiçbir istisna tanınmaz.** Git geçmişinden kolayca silinemez: `git rm` yalnızca çalışma alanından siler, `git log -S` ile geçmişten yine bulunabilir (bu depodaki örnek: `docs/decisions/20261027-style-direction-board.html` içindeki iç ağ IP'si; içerik temizlendi ancak geçmişte hâlâ duruyor). Gerçek silme işlemi `filter-repo` + force push gerektirir ki maliyeti faydasından çok daha büyüktür.
- **"Sırada ne var / neleri açıkça yapmayacağız" bilgisini paylaşmak için → yalnızca tek sayfalık `docs/roadmap.md` dosyasını güncelleyin** ve durumlar için metin rozetleri kullanın (Tamamlandı / Yapılıyor / Başlangıç Bekliyor / Tartışılıyor / Açıkça Yapılmayacak). Tamamlanmamış ham plan dosyalarını göndermeyin.
- **"Neden böyle tasarlandı" bilgisini paylaşmak için → yalnızca `docs/design-decisions.md` dosyasını güncelleyin** (zamana göre değil, konuya göre düzenlenir).
- **Seçilmiş karar panolarının arşivlenmesi**: Yalnızca sonucu uzun vadeli referans değeri taşıyanlar hassas verilerden arındırılarak `docs/decisions/` içine alınır ve `docs/decisions/README.md` dizinine bir satır eklenir. Arındırma = iç ağ adreslerinin, yerel makine yollarının, dahili kod adlarının (eski sistemden devralınan adlar dahil) ve dahili iş birliği bağlamının çıkarılmasıdır.
- **İzin verilenler**: Gerçek kod tanımlayıcıları (çalıştırılabilir tablo adları / agentId / yapılandırma anahtarları) dahili kod adı sayılmaz; Parti 9 (2026-11-21) itibarıyla altı katmanda dcs tamamen temizlenmiştir ve yeni kodlarda dcs öneki kesinlikle kullanılmaz; bilinçli olarak korunan istisnalar için "Kod Yerleşimi ve Yapısal Kapılar" bölümündeki veri düzlemi beyaz listesine bakın.
- **Her parti kapanışında zorunlu**: `docs/roadmap.md` dosyasını güncelleyin (durum değişikliği ≤5 satır).

---

## Herhangi Bir İşe Başlamadan Önce: Mutlaka Okunacaklar

1. **İş konumlandırması** → `README.md` (Profilleme + AI Asistanı çift motoru; çoklu görev veri toplama yalnızca yerleşik demo amaçlıdır)
2. **Mevcut aşama planı** → `.workshop/plans/` içindeki en güncel grup (2. Aşama yetkili planı: `phase2-development-plan.html`)
3. **Backend değişiklikleri** → `backend/AGENTS.md`
4. **Frontend değişiklikleri** → `frontend/AGENTS.md`
5. **Komut / ortam / doğrulama kriterleri** → `.workshop/plans/acceptance-prompt-*.md` (beşli araç yedekleme seti ve servis başlatma/durdurma dahil; bağlantı dizgeleri gibi hassas bilgiler yalnızca .workshop içinde tutulur, asla git'e girmez)

---

## Proje Özeti

**SmartDock** — RuoYi-Vue-Plus 5.6.1 tabanlı, dahili bir veri toplama sisteminin açık kaynak dönüşüm sürümü.
Konumlandırma: **Kullanıcı Profilleme + AI Asistanı çift motorlu** genel amaçlı platform; önceki çok kademeli görev yönlendirme ve veri toplama özelliği yalnızca yerleşik demo yeteneği olarak korunmuştur.

Temel alt sistemler:
- **Profilleme Motoru** (`ruoyi-profile-engine` içindeki `com.smartdock.profile`): Genel Olay Protokolü v1 → Kimlik Grafiği → Puanlama Modelleri / RFM / Segmentasyon / Düşük Puan İncelemesi, izlenebilir anlık görüntü zinciri
- **Davranış Analizi Merkezi** (`com.smartdock.analytics`): Oturum yeniden oluşturma, günlük özetleme, trafik/sayfa/huni/tutundurma/özel analizler, CSV geriye dönük veri girişi (dış web siteleri için açık veri toplama uç noktası ve SDK 2026-10-23 tarihinde kaldırıldı)
- **AI Asistanı** (`ruoyi-assistant` + `ruoyi-assistant-spi`): Ana zinciri AgentScope yönetir, Spring AI yalnızca arka plan görevlerini yürütür
- **Çoklu Görev Veri Toplama Demosu** (yerleşik demo modülü): Görev/yapılacaklar/denetim için asgari kapalı döngüyü korur

Teknoloji yığını: Spring Boot 3.5 / Java 21 / PostgreSQL 18 / MyBatis-Plus / Sa-Token / Redisson + Vue 3 / Vite / Element Plus / Pinia / TypeScript.

## SmartDock Alan Kavramları Hızlı Başvuru (Yeni Oturumlarda Aynı Hataları Önlemek İçin)

> Profilleme/analiz/veri toplama kısımlarını değiştirmeden önce gözden geçirin. Tanımlar yanlış olursa tüm istatistiksel sayılar yanlış çıkar.

| Kavram | Tek Cümlelik Tanım |
|------|-----------|
| Olay Zarfı | `ProfileEventBo`: eventName/eventUid/özne/oturum/bağlam/özellikler; iş akışlarından beslenen tüm olaylar yalnızca `ProfileEventPublisher` cephesinden (facade) geçer |
| eventUid Eşkuvvetliliği (Idempotency) | (tenant, source, event_uid) mükerrer gönderiminde hata fırlatmadan false döner; transaction içi çağrıda true dönmesi = kabul edildi demektir (commit sonrasında deftere yazılır ve mükerrerlik o aşamada değerlendirilir), kesin mutabakat `publishBatchDetailed` üzerinden yapılır; olay defteri append-only çalışır, yeniden oynatma (replay) ile eksikler tamamlanabilir |
| Kimlik Grafiği | Anonim ID ↔ oturum açmış özne `resolveAndLink` üzerinden birleştirilir; paylaşılan tarayıcıda hesap değiştirildiğinde yalnızca anonim bağlantı yeniden ilişkilendirilir, **diğer kullanıcının kimliği kesinlikle taşınmaz**; analizlerde oturum açmış kullanıcı önceliklidir |
| Oturum Tanımı | Açık sessionId önceliklidir, yoksa 30 dakikalık hareketsizlikte bölünür; örtük oturum anahtarı **ilk olaya sabitlenir**; yeni ziyaretçi = ilgili kaynaktaki ilk oturum; hemen çıkma (bounce) = tek sayfalık oturum (arama varsa hemen çıkma sayılmaz; page_leave "devam etme" sayılmaz) |
| Puanlama Modeli | Metrik → dilimleme (binning) → ağırlık → seviye, tamamı tek bir JSON yapılandırmasıdır; her hesaplama anlık görüntüye kaydedilir, `prev_snapshot_id` eğilim zincirini birbirine bağlar; RFM yalnızca yerleşik bir ön ayardır |
| Segmentasyon | Kural tabanlı segmentasyon (koşul ağacı + önizleme) ve statik liste (CSV / satır satır) olmak üzere iki türdür; üye anlık görüntüleri izlenebilir |
| Düşük Puan İncelemesi | Eşiğin altındakiler kuyruğa girer; onaylandıktan veya yoksayıldıktan sonra puan daha da düşmedikçe tekrar uyarı üretmez |
| Veri İçe Aktarma | Dış web sitesi entegrasyonu (açık toplama uç noktası / SDK / siteKey) 2026-10-23 tarihinde kaldırıldı; sisteme veri girişi için yalnızca iki yol vardır: iş sistemleri `ProfileEventPublisher` üzerinden, çevrimdışı veriler CSV geriye dönük veri girişiyle |
| Otomatik Özetleme | Olay yazımı → 2 sn sıçrama önleme (debounce) → oturum yeniden oluşturma (kilit + transaction, okuma penceresi 30 dakika geriye kaydırılır) → günlük özet |
| Demo Temel Çizgisi | Dahili iş birliği hikayesi kriterleri (2026-10-28 tek kaynaklı yeniden yapılandırma E diliminden itibaren geçerlidir; eski altı ziyaretçi metriği 531/135/316/40/29.63%/2.34 geçersizdir): olay ~292 / kullanıcı 4 / oturum 81 / tek sayfa ayrılma %28.4 / haftalık aktif 4 / yeni çalışma arkadaşı 1 ilk hafta aktivasyonu %100 / iki adımda başlangıç %100 — **test sonrasında bu sayılara geri döndürün** (öz izleme çalışırken doğal küçük sapmalar olur, ±%10 aralığı geri yüklenmiş sayılır; tohum=seed-internal-ops-demo.js, uid öneki demo-io-) |

## DDL ve Dağıtım Kriterleri

`backend/script/sql/` altında:
- `baseline/01..07_*.sql` — Tam temel çizgi (01 şeması yetkili yapıdır, 07 analiz merkezidir)
- `migration/*.sql` — Artımlı migrasyonlar (dosya adındaki tarih sırasına göre çalıştırılır)

**Yeni tablo/alan/indeks/tetikleyici/görünüm eklerken DDL eşzamanlı yazılmalıdır**: ilgili baseline dosyası + yeni bir migration dosyası (tekrar çalıştırılabilir: IF NOT EXISTS / ON CONFLICT); aksi takdirde yeni ortam kurulumları başarısız olur.

## Geçmiş Tamamlanma Durumu Beyanı

Geçmişteki herhangi bir aşamanın tamamlanma durumu için **yalnızca `git log` ve `.workshop/` arşivleri esas alınır**; bu dosyada geçmiş listesi tutulmaz. Eski belgelere veya eski anlık görüntülere dayanarak mevcut durumu çıkarmak yasaktır.

---

## Depolar Arası (Frontend ve Backend) İş Birliği Kuralları

Aşağıdaki durumlardan herhangi biri söz konusu olduğunda **frontend ve backend birlikte değiştirilmelidir**:

| Tetikleyici Koşul | Backend Değişikliği | Frontend Değişikliği |
|---------|---------|---------|
| Yeni API uç noktası | Controller + Service + BO/VO | `src/api/**` altındaki ilgili iş dizini + TypeScript tipleri |
| BO alanı ekleme/silme/yeniden adlandırma | BO sınıfı + Validation anotasyonları | Form model + rules |
| VO alanı ekleme/silme/yeniden adlandırma | VO sınıfı | Table sütun tanımları + TS arayüzleri |
| Yeni yetki dizgesi | `@SaCheckPermission("a:b:c")` | `sys_menu` tablosu perms + `v-hasPermi="['a:b:c']"` |
| Yeni menü/sayfa | `sys_menu` SQL (baseline + migration eşzamanlı) | Backend güdümlü dinamik yönlendirme, elle kayıt gerekmez |
| Yeni tablo/alan | Entity + Mapper + DDL kaydı | — |

### Backend ve Frontend Kritik Yol Eşleştirmesi

| Backend | Frontend |
|------|------|
| `analytics/query/AnalyticsController.java` | `profile/analytics.vue` + `core/analytics.ts` |
| `profile/query/ProfileQueryController / ProfileDimensionController` | `profile/{index,studio,detail}.vue` + `core/profile.ts` |
| `profile/query/ProfileScoreModelController` | `profile/rfm.vue` |
| `profile/query/ProfileSegmentController` | `profile/segments.vue` |
| `profile/query/ProfileReviewController` | `profile/review/ReviewPanel.vue` |
| `profile/protocol/ProfileProtocol|SchemaController` | Profil Yönetimi sayfası "Protokol ve Schema" sekmesi (`profile/ops/AdminPane.vue`) |
| Veri toplama demosu görev Controller'ı (demo modülü içinde) | `mission/todo` sayfası + `core/task.ts` |

---

## Katmanlar Arası Genel Mimari Kısıtlamalar

1. **ID'ler için Snowflake algoritması kullanılır** — `ASSIGN_ID`; otomatik artan (auto-increment) veya UUID kullanılmaz
2. **PostgreSQL lehçesi** — ters tırnak (backtick) / `LIMIT offset,n` / `GROUP_CONCAT` yasaktır; `string_agg` kullanın
3. **Sa-Token oturum açma ID formatı**: `userType:userId` (örn. `"00:1"`), `LoginHelper.getUserId()` ile ayrıştırılır
4. **Frontend API çağrıları `src/utils/request.ts` üzerinden geçmelidir** — doğrudan ham axios kullanmayın
5. **Frontend yetkilerinde `v-hasPermi` kullanılır** — yetki dizgeleri **üç parçalı** olmalıdır (örn. `analytics:center:edit`); iki parçalı dizgiler süper yönetici `*:*:*` ile eşleşmez
6. **Çoklu kiracılık (Multi-tenancy)**: İş tabloları `tenant_id` içerir; kiracılar arası işlemler `TenantHelper` üzerinden yapılır (dikkat: `TenantHelper.dynamic` süper yönetici kiracı değiştirme durumunu siler, önce saklayıp sonra geri yükleyin); elle yazılan SQL'e kiracı eklentisi müdahale edip "sütun mevcut değil" hatası verdiğinde `@InterceptorIgnore(tenantLine="true")` ekleyin ve kiracı koşulunu doğrudan SQL içinde belirtin
7. **Tablo yapısı değişiklikleri DDL'e işlenmelidir** (yukarıdaki "DDL ve Dağıtım Kriterleri" bölümüne bakın)
8. **Saat dilimi kesin kuralı**: Backend GMT+8 olarak sabitlenmiştir (başlatma parametresi `-Duser.timezone=GMT+8`); tohum (seed) ve test verileri UTC+8 duvar saatiyle üretilir
9. **Güvenlik anahtarı kesin kuralı (2026-11-02 anahtar iyileştirmesi; 2026-12-19 itibarıyla harici YAML desteği)**: Gerçek şifreleme anahtarlarının depo tarafından izlenen dosyalara (kaynak kodu / classpath yml / SQL / seed / belge örnekleri) yazılması yasaktır; yerel makinelerde veya güvenilir sunucularda gitignore kapsamındaki harici bir YAML dosyası kullanılabilir (şablon `backend/config.example.yml`; sıfır boş veritabanı için `backend/script/bin/init-backend-config.sh` veya yerel Windows `backend/script/bin/init-backend-config.ps1` çalıştırılarak üretilebilir, aynı seviyedeki backend/config/smartdock.yml konumuna kopyalandığında başlatma betikleri otomatik yükler) ya da ortam değişkenleri kullanılmaya devam edilebilir
   - `smartdock.encrypt.ai-config-key` / `smartdock.encrypt.kb-credential-key` / `smartdock.bootstrap.token` yapılandırma öğeleri harici YAML ile de ezilebilir; `SMARTDOCK_AI_CONFIG_KEY` / `SMARTDOCK_MCP_HEADERS_KEY` / `SMARTDOCK_KB_CREDENTIAL_KEY` / `SMARTDOCK_BOOTSTRAP_TOKEN` ortam değişkenleriyle uyumludur
   - `smartdock.encrypt.ai-config-key` → `ai_config.api_key` ve `ai_provider_access.api_key` alanlarını korur (Parti 9 öncesinde tablo adları `dcs_` öneki taşıyordu)
   - `smartdock.encrypt.mcp-headers-key` → `mcp_server.headers` alanını korur (üçüncü taraf MCP istek başlığı belirteçleri)
   - `smartdock.encrypt.kb-credential-key` → `kb_connection.credential_ciphertext` alanını korur (harici bilgi tabanı API Anahtarı); harici bilgi tabanı bağlantısı yapılandırılmadan önce ayarlanmalıdır; etkinleştirilmiş bilgi tabanı bağlantısı varken eksikse servis başlamayı reddeder (`KbCredentialKeyStartupRunner`), henüz etkin bağlantı yoksa servis başlar ancak bağlantı kaydetme reddedilir
   - Üç anahtar da birbirinden farklı ve 16/24/32 karakter görünür ASCII olmalıdır; AI / MCP anahtarları yapılandırılmamışsa / uzunluğu hatalıysa / hâlâ eski yerleşik anahtarı kullanıyorsa → servis **başlamayı reddeder** (`EncryptKeyStartupRunner`)
   - `@EncryptField` içindeki password alanına yalnızca `${smartdock.encrypt.*}` yer tutucusu yazılır ve çatı (framework) tarafından çalışma zamanında çözümlenir; yeni eklenen şifreli alanlar da aynı şekilde ele alınır, sabit değer (literal) yazmak yasaktır
   - Eski yerleşik anahtarlarla korunan geçmiş AI / MCP şifreli metinleri, başlatma sırasında `EncryptKeyMigrationRunner` tarafından otomatik olarak yeni anahtarla yeniden şifrelenir (eski anahtar yalnızca şifre çözmek için kullanılır, asla şifreleme yapmaz); taşıma işlemi MyBatis şifreleme/çözme kesicisini (interceptor) atlamak için ham SQL üzerinden yürütülür. Harici bilgi tabanı tablosunda eski yerleşik anahtarla şifrelenmiş veri bulunmadığından bu taşımaya dahil değildir
   - Anahtar yenileme süreci: Ortam değişkenleri değiştirildikten sonra eski AI / MCP şifreli metinleri otomatik olarak yeniden şifrelenmez, arayüzden ilgili Key / belirteçlerin yeniden kaydedilmesi gerekir; harici bilgi tabanı bağlantıları için de API Key yeniden kaydedilmelidir → ardından sağlayıcı panelinden ilgili Key / belirteçleri de yenileyin (eski anahtar ifşa olduysa mutlaka değiştirilmelidir, git geçmişini temizlemek işe yaramaz)

---

## Kod Yerleşimi ve Yapısal Kapılar (2026-11-17 İtibarıyla)

- Yeni kodlar yalnızca `com.smartdock.<alan>.<katman>` içine girer; `com.smartdock.assistant.legacy` legacy kapsamındadır (2026-11-19 Parti 2'de eski kökten topluca yeniden adlandırılmıştır, kayıtlar için bkz. git log), yalnızca düzenlemeye izin verilir, yeni dosya eklemek yasaktır
- Tek cümlede dört katman: controller yalnızca kapı bekçiliği yapar / service orkestrasyonu yürütür / domain varlıkları (entity) ve arayüzleri barındırır / infrastructure gerçeklemeleri (implementation) barındırır
- gateway yalnızca üç sınır türünde oluşturulur: modüller arası geçiş, akışlı uzun süreli bağlantılar ve dış servisler; modülün kendi tek tablolu CRUD işlemleri için oluşturulmaz
- Yapıyı değiştirmeden önce `backend/AGENTS.md` içindeki "Paket Hijyeni ve Katmanlama Kapıları" bölümünü okuyun; kapanışta `PackageHygieneTest` + `LayeringTest` çalıştırın
- **Parti 9 (2026-11-21) itibarıyla altı katmanda dcs tamamen temizlenmiştir, yeni kodlarda bir daha dcs geçemez**: `Dcs*` sınıf adları, `com.smartdock.dcs` paketleri, `dcs_` tabloları, `/dcs` yolları, `dcs:` yetki dizgeleri, `dcs-assistant` agentId ve `dcs.*` yapılandırma anahtarları kesinlikle yazılmaz (yetkilerde `smartdock:` üç parçalı formatı, yapılandırma anahtarlarında `assistant.*` gibi alan bazlı yalın adlar kullanılır). **Veri düzlemi beyaz liste istisnaları** (bilinçli olarak korunan, değiştirilmeyen ve taşınmayanlar): `dcs_changelog` / `dcs_mid` / `dcs_assistant_conversation_title_bak_*` tabloları, profilleme kaynağı `'dcs'` (`ProfileSources.UNIFIED`, geçmiş veriler taşınmaz), gömülü anahtar adları `DcsAiCfgEncKey16` / `DcsMcpHeadersK16` (`EncryptKey*Runner` tarafından eski anahtarları tanımak için kullanılır), `PackageMigrationGuardTest` içinde sabitlenmiş taşıma öncesi eski tam adlar, yorum satırlarında "Parti 9 öncesi adı" ifadesini içeren tarihsel açıklamalar ve `backend/script/sql/migration/` geçmiş migrasyon dosyaları (Parti 9'da yeni tablo adları ve yetki dizgeleriyle topluca yeniden yazılmıştır, orijinalleri git geçmişindedir — böylece "yeni baseline + tam migrasyon yeniden oynatma" kendi içinde tutarlı kalır; mevcut eski veritabanlarının yükseltmesi 2026-11-21_b9_strip_dcs_prefix.sql üzerinden yapılır). Koruyucular: `PackageMigrationGuardTest.batch9LegacyTreeMustBeAbsentFromClasspath` (tüm classpath ağacında bulunmama) + `PackageHygieneTest` (çift legacy ağacında 0 dosya)
- **Frontend `.dcs-*` sınıf adları ve `--dcs-*` tasarım belirteçleri (design token): bu partide değiştirilmeyecek, topluca görsel partiye bırakılmıştır (2026-11-22 Parti 10 kararı Q3)**. Tekrar tartışılmaması için gerekçesi ve sınırları açıkça yazılmıştır: 75 dosyada 357 sınıf adı + 82 dosyada 1094 belirteç basit bir metin değiştirme değil, **stil sistemi yeniden adlandırmasıdır**. **Ölçülen bağlanma yüzeyi (Parti 10 çoklu inceleme sınır masası tarafından tek tek doğrulandı, 2026-11-22'de önceki üç hatalı bildirim düzeltildi)**:
  - **JS sınıf adı seçicileri 11 nokta / 6 dosya**: `querySelector*` 9 nokta (eski sayımda atlanan 3 adet TS jenerik yazımı `querySelectorAll<HTMLElement>(` dahil) — `AssistantDrawer.vue:1129`, `AssistantWorkspace.vue:762`, `MsgFlow.vue:266/288/962`, `StatPanel.vue:442/461`, `TurnBlock.vue:943`, `util.ts:27`; `closest` 2 nokta — `ConfirmCard.vue:449`, `MsgFlow.vue:948`. **Ayrıca 1 adet öznitelik (attribute) seçicisi vardır** (`TurnBlock.vue:1735` içindeki `[data-dcs-link]`) — öznitelik adları ile sınıf adları iki ayrı mekanizmadır, sınıf yeniden adlandırmasından etkilenmez; ancak `data-dcs-*` da birlikte temizlenecekse aynı partide ele alınmalıdır.
  - **Sınıf adına göre dizge eşleştirmesi yapan frontend testi yalnızca 1 dosyadır**: `components/Assistant/md.test.ts:153/207` (`class="dcs-link"` / `class="dcs-chart"` doğrulaması yapar). **Bu gürültülü bir hatadır, sessiz bir mayın değildir** — yeniden adlandırmada unutulursa mutlaka kırmızı yanar (Parti 10 gerçek testi: `md.ts` içindeki `dcs-link` değerini `sd-link` yapmak → ilgili dosyada 1 kırmızı 40 yeşil verir).
  - **Hem `vite build` hem de `vitest` tarafında hata vermeyen kısım yalnızca JS seçicileri yarısıdır** (Parti 10 gerçek testi: `HitlDock.vue` sınıf adı değiştirilip `util.ts:27` seçicisine dokunulmadığında → build EXIT=0, vitest 278/278 tamamen yeşil çıkar, ancak onay bekleyen kenetlenme alanı sessizce işlevini yitirir).
  - **`tokens.test.ts` belirteç adlarını asla kontrol etmez** (Parti 10 çoklu inceleme testi eski iddiayı çürüttü): kontrol ettiği kural `if (/^\d/.test(v) && !FONT_OK.has(v))` şeklindedir — `var(--herhangi-bir-ad)` rakamla başlamadığı için her zaman geçer. `--dcs-` kullanımını gerçekten sabitleyen şey, `tokens-baseline.json` içindeki allow anahtarıdır ve o da **`.scss` dosya yollarıdır** (örn. `src/assets/styles/dcs-ui-kit.scss|radius|0`): **`.scss` dosya adını değiştirmek kırmızı yakar, belirteç değişken adını değiştirmek kırmızı yakmaz**.
  
  Görsel partide yeniden adlandırma yapılırken zorunlu adımlar: ① Önce **"`.dcs-*` tamamen temizlendi" kapısı (değişiklik öncesi kırmızı → yeniden adlandırma sonrası yeşil)** ve buna ek olarak "değiştirilen her sınıf adının seçicisi de aynı partide değiştirilmelidir" şeklinde bire bir eşleştirme doğrulaması eklenmelidir — **bunu "değişiklik öncesi de sonrası da yeşil" şeklinde yazmayın**, bu tür doğrulamaların "gözden kaçanları" yakalama kapasitesi sıfırdır; ② JS seçicilerini ve ekran görüntüsü betiklerini aynı partide güncelleyin; ③ "Stil değişikliklerinde görsel kabul zorunludur" sürecinin tamamını uygulayın (DOM doğrulamaları + ekran görüntüsü + doğrudan görsel okuma + ≥2 veri ölçeği). **O zamana kadar yeni kodlarda `.dcs-*` ve `--dcs-*` kullanımına devam edilmesine izin verilir** (dikkat: bu istisnanın arkasında koruyucu bir kapı yoktur ve yeniden adlandırma yüzeyi giderek büyüyecektir; görsel parti başlamadan önce ① maddesini tamamlayın).

---

## Veri Düzlemi Kriterleri (PG / Redis)

> Bu depo iki yerleşik veri düzlemi MCP sunucusuyla birlikte gelir: `dock-pg` / `dock-redis` (sunucu kaynak kodu `tools/mcp/` içindedir, depoyla birlikte açık kaynaktır).
> Bağlantı bilgileri her zaman yalnızca gitignore kapsamındaki `.zcode/config.json` dosyasına yazılır, git tarafından izlenen hiçbir dosyaya kesinlikle yazılmaz;
> gerçek ortam adresleri ve parolaları için ayrıca bkz. `.workshop/plans/acceptance-prompt-*.md` (gitignored).

**İlk kurulum (kullanıcı henüz yapılandırmadıysa adım atlamadan bu akışı izleyin):**

1. `.zcode/config.json` dosyasının var olup olmadığını ve `dock-pg`/`dock-redis` içerip içermediğini; `tools/mcp/*/dist/` çıktısının derlenmiş olup olmadığını kontrol edin. Hepsi hazırsa doğrudan kullanın ve bu akışı atlayın.
2. **İşe başlamadan önce kullanıcıdan bağlantı bilgilerini isteyin**, hiçbiri eksik olmamalıdır: PG için host/port/veritabanı adı/kullanıcı adı/parola; Redis için host/port/db indeksi/parola (opsiyonel). Adres tahmin etmek veya başka projelerin bağlantı bilgilerini kullanmak yasaktır.
3. Bilgileri aldıktan sonra sırasıyla: `dist/` eksikse ilgili dizine girip `npm install && npm run build` çalıştırın (Node ≥ 20.19) → her iki paketin README dosyasındaki şablona göre `.zcode/config.json` dosyasını yazın (yollar için deponun mutlak yolunu kullanın) → değişikliklerin geçerli olması için kullanıcıya oturumu yeniden başlatmasını hatırlatın.
4. Kurulum sonrası duman testi (smoke test): `pg_query` üzerinde `select current_database()`, `redis_command` üzerinde `PING` çalıştırarak kullanıcının verdiği veritabanlarına bağlanıldığını doğrulayın.

**Günlük kullanım kriterleri:**

1. Yerel makinede 5432 portunda PG ve 6379 portunda Redis yoktur; yml içindeki `127.0.0.1` şablon varsayılanıdır, backend başlatılırken ezme (override) parametreleri verilmelidir (bkz. kabul istemi kesin kuralları).
2. Bu deponun veri düzlemini sorgularken **her zaman yalnızca `dock-pg` / `dock-redis` kullanın**; oturumda varsayılan veritabanı bu projeye ait olmayan başka PG/Redis araçları bağlıysa hiçbirini kullanmayın.
3. Veritabanı görev dağılımı (yerel geliştirme ortamı, 2026-11-25 kesinleşti): **Ana veritabanı = `smartdock_shots`** (backend 8090, demo, ekran görüntüsü ve kabul testlerinin tamamı bunu kullanır; profilleme/analiz sorguları ve demo temel çizgisi için bkz. "SmartDock Alan Kavramları Hızlı Başvuru"); **Deneysel veritabanı = `smartdock_scratch`** (yeniden kurulum ve yıkıcı testler yalnızca burada yapılır). Aynı sunucu örneği üzerinde `smartdock_` öneki taşımayan veritabanlarını okumak veya yazmak kesinlikle yasaktır.
4. MCP disiplini: önce tablo listesini alın, sonra sütun tanımlarını inceleyin, en son SQL yazın; `pg_query` çağrılarında her seferinde tek sorgu çalıştırın ve parametreleri `$1/$2` ile bağlayın; DDL/DML öncesinde aynı koşullarla SELECT çalıştırıp etki alanını doğrulayın ve kullanıcı onayını bekleyin; tahmini satır sayıları geçersizdir, kesin sayı için `count(*)` kullanın.

**Ana veritabanı koruması (2026-11-25 kararı, tekrar ihlal edilmemesi için kesin kural):**

- `smartdock_shots` **tek ana veritabanıdır**: `DROP`, yeniden oluşturma, boşaltma veya baseline ile yeniden başlatma kesinlikle yasaktır; yapısal değişiklikler yalnızca `backend/script/sql/migration/*.sql` artımlı migrasyonları üzerinden yapılır. 2026-11-21 Parti 9 sırasında yapılan "yeni temel çizgiyle sıfırdan kurulum" veritabanındaki model yapılandırmalarını tamamen silmiştir; bu ders kayıtlardadır.
- Üretim (production) veritabanına dokunmadan önce mutlaka `.workshop/evidence/db-backups/` konumuna (gitignored) yedek alın: en az `ai_config` / `ai_provider_access` / `assistant_model_setting` olmak üzere üç tabloyu dışa aktarın; mümkünse tüm veritabanının tam dökümünü (dump) alın.
- 2026-11-25 tarihinde uzak eski veritabanından **23 model yapılandırması (10'u silinmemiş) + 4 sağlayıcı entegrasyonu + 1 varsayılan model ayarı** geri yüklendi; 4 geçmiş anlık görüntü veritabanı (`smartdock_baseline_check` / `smartdock_baseline_test` / `smartdock_gate_20261023b` / `smartdock_replay_20261018`) yedeklendikten sonra silindi.
- Uzak eski veritabanındaki şifrelenmiş anahtar metinleri yerel `SMARTDOCK_AI_CONFIG_KEY` ile eşleşmiyor; geri yükleme sonrasında "AI Modelleri ve Anahtarlar → Anahtar Yönetimi" altından 4 sağlayıcı anahtarının (DeepSeek / MiniMax / OpenCode / OpenRouter) yeniden girilmesi gerekir; model yapılandırmalarının kendisinin yeniden ayarlanmasına gerek yoktur.
- dcs ile ilgili hiçbir şeye dokunulmaz: `dcs_mid` ve `dcs_server` adlı iki veritabanı ile üretim veritabanı içindeki `dcs_changelog` gibi beyaz listedeki tablolar.

---

## Dallanma ve Commit Stratejisi

### Roller ve Yetkiler

| Rol | Doküman / Yazım Hatası / Sürüm No | Kod / API / DB / Yapılandırma |
|------|--------------------|------------------------|
| Bakımcı (kullanıcının kendisi) | Doğrudan `master` üzerine commit atabilir | Kısa ömürlü dal + PR öz incelemesi önerilir; acil düzeltmeler doğrudan push edilip sonradan açıklama eklenebilir |
| AI Ajanı (bu belgenin muhatabı) | Yalnızca kullanıcı açıkça "master'a commit et" dediğinde doğrudan push edebilir | Her zaman kısa ömürlü dal veya worktree kullanır; diff + doğrulama kanıtı üretir, **birleştirme (merge) kararını kullanıcı verir** |
| Dış Katkıda Bulunan | fork + PR | fork + PR (süreç için bkz. `CONTRIBUTING.md`) |

### Katı Kurallar

1. `master` her zaman yayınlanabilir durumda kalmalıdır; yeni bir oturum başladığında doğrulamak için önce `git branch --show-current` çalıştırın.
2. **AI ajanı, kullanıcının açık yetkisi olmadan push edemez ve birleştirme (merge) yapamaz**; "düzenlemeyi bitir", "devam et", "bir bak" gibi ifadeler yetki sayılmaz.
3. Dallar en güncel `origin/master` üzerinden açılır ve `<type>/<kisa-konu>` biçiminde adlandırılır (burada type, Conventional Commits türlerinden biridir); **birleştirildiği anda silinir, uzun süreli tutulmaz**.
4. **Worktree**: Her görev için bir dal kullanılır; commit öncesinde `git switch -c <type>/<konu>` çalıştırılır (detached HEAD durumunda doğrudan commit atılamaz); worktree içinde `master` checkout yapılamaz; birleştirme sonrasında hem dal hem worktree silinir.
5. Commit mesajlarında **Conventional Commits** (`feat|fix|docs|chore|test|refactor|perf|ci`) kullanılır, iş paketlerine göre bölünür ve anlaşılır, sade bir dilde başlık (subject) yazılır.
6. **Çok pencereli paralel çalışma disiplini**: Yalnızca kendi değiştirdiğiniz dosyalar için `git add` çalıştırın; `git add -A` / `git add .` yasaktır; push öncesinde `git diff --cached` ile yalnızca mevcut paketteki dosyaların dahil olduğunu kontrol edin; başkalarının üzerinde çalıştığı dosyalara (ör. ön yüz kabuğu index.html / layout / changelog / AI asistan bileşenleri / vite yapılandırması) dokunmayın.
7. `force push` kullanımına ve push edilmiş geçmişin yeniden yazılmasına izin verilmez; çalışan arka uç (backend) jar dosyasını kilitleyeceğinden **paketlemeden önce süreci durdurun**.

## AI İş Birliği Kuralları

### 1. Kod Yazmadan Önce Netleştirin
Anlamış gibi davranmayın ve belirsizlikleri gizlemeyin. Varsayımlarınızı açıkça yazın; emin değilseniz sorun. Gereksinimin birden fazla yorumu varsa sessizce birini seçmek yerine tamamını listeleyin. Daha basit bir yöntem varsa bunu kendiliğinizden belirtin. İtiraz edilmesi gereken yerde itiraz edin.

### 2. Önce Basitlik
Yalnızca mevcut sorunu çözmek için gereken en az kodu yazın, varsayıma dayalı genişletmeler yapmayın. Kullanıcının istemediği özellikleri eklemeyin; yalnızca bir kez kullanılacak kod için soyutlama katmanı tasarlamayın; 200 satır 50 satıra indirilebiliyorsa geri dönüp sadeleştirin. Öz denetim: Kıdemli bir mühendis bunu görse aşırı tasarım (overengineering) olduğunu düşünür mü? Cevap evetse sadeleştirin.

### 3. Cerrahi Hassasiyette Değişiklikler
Yalnızca değiştirilmesi zorunlu olan yerlere dokunun ve yalnızca kendi yol açtığınız sorunları temizleyin. Hazır eliniz değmişken yanındaki kodu, yorumları veya biçimlendirmeyi "optimize" etmeyin; bozuk olmayan kısımları yeniden yapılandırmayın (refactor etmeyin); projenin mevcut stiline uyum sağlayın. İlgisiz ölü kod fark ederseniz kısaca belirtebilirsiniz ancak doğrudan silmeyin. Kontrol ölçütü: Değiştirilen her satır doğrudan bu taleple ilişkilendirilebilmelidir.

### 4. Hedef Odaklı Yürütme
Görevleri doğrulanabilir hedeflere dönüştürün ve doğrulama tamamlanana kadar döngüyü sürdürün. "Doğrulama ekle" → "Önce geçersiz girdi testini yaz, sonra testi geçir"; "Hata düzelt" → "Önce hatayı yeniden üreten testi yaz, sonra test geçene kadar düzelt"; çok adımlı görevlerde önce kısa bir plan yazın: `adım -> doğrulama`. **Hata düzeltmeleri kırmızı-yeşil kapalı döngüsünü eksiksiz tamamlamalıdır: düzeltme öncesi tutarlı şekilde kırmızı (aynı test arka arkaya 2 kez başarısız olur) → düzeltme sonrası aynı koşullarda yeşil → düzeltme geri alındığında tekrar kırmızı (yalnızca kanıt toplamak amacıyla değiştirilen dosyayı çalışma alanında geçici olarak eski haline getirin, çalıştırdıktan hemen sonra düzeltmeyi geri yükleyin, commit'e dahil etmeyin)** — bu adım atlanırsa "gerçekten düzeltildi" ile "bu test zaten bunu ölçmüyordu" birbirinden ayırt edilemez. Salt görsel olan veya testi yazılamayan düzeltmelerde, §5'teki DOM assertion'larını veya canlı ortam assertion'larını eşdeğer "kırmızı" olarak kullanın (düzeltme öncesinde çalıştırıldığında mutlaka başarısız olmalıdır) ve "Ön Yüz Düzeltme Tam Süreci" uyarınca karşılaştırma sayfasına ekleyin.

### 5. Kalite Kapıları (her iş paketini kapatırken geçilmesi zorunludur; ayrıntılı sürüm ana depodaki QUALITY_GATES.md dosyasından uyarlanmıştır)

**Dört Kırmızı Çizgi (Özet):**

1. Arka uç derlemesi + birim testlerinin tamamı yeşil (yeni özellikler, `AnalyticsSessionizerTest` referans alınarak `@Tag("local")` saf fonksiyon birim testleriyle birlikte yazılmalıdır)
2. Ön yüz `vite build` başarılı geçer
3. **Canlı doğrulama**: Servisi başlatıp gerçek ortamda test edin, "API çalışıyor = arayüz kullanılabilir" varsayımı yasaktır; tarayıcıda **çift perspektiften** (süper yönetici + standart kullanıcı) yetki testi yapın; hesap değiştirmeden önce localStorage'ı temizleyin
4. Test verileri için bağımsız bir eventUid öneki kullanın, doğrulama sonrasında silip yeniden oluşturun (rebuild) ve **metrikleri demo temel çizgisine geri döndürün (hızlı başvuru tablosundaki ilgili satıra bakın)**; istatistiksel doğrulamalar somut sayılara dayanmalıdır, "veri var gibi görünüyor" yaklaşımına izin verilmez

**Tamamlayıcı Kurallar:**

- **Stil değişikliklerinde görsel kabul zorunludur**: CSS/stil/grafik/renk/yerleşim değiştirildiğinde, kodlama sonrasında DOM assertion (`getComputedStyle` gerçek değeri; attribute değeri ≠ işlenmiş değer) → ekran görüntüsü → **mevcut modelin görseli doğrudan Read ile açıp gözle incelemesi** (model görsel girdisini destekliyorsa görsel MCP çağrılmaz) → en az 2 farklı veri ölçeğinde regresyon adımlarının tamamı eksiksiz uygulanmalıdır. Yalnızca model görsel girdisini desteklemiyorsa veya kullanıcı açıkça talep ettiyse görsel MCP'ye düşülür. SVG stillerinde her zaman `:style` CSS nesneleri kullanılmalıdır (bkz. frontend/AGENTS.md kesin kuralı)
- **Tekrarlı kabulü önleme / Çift perspektif matrisi**: Teslimat kabul listesine yazılan her adımı (hangi hesap → hangi sayfa → neye tıklanacak → ne görülmeli), teslimattan önce kendiniz **birebir aynı adımlarla** uygulayıp her "ne görülmeli" maddesini bizzat görerek doğrulamalısınız; yetki/görünürlük/durum içeren değişiklikler en az iki perspektiften (süper yönetici + standart kullanıcı) doğrulanmalıdır, yalnızca süper yöneticiyi test etmek işin yarısını test etmektir; **ilk kullanım yolu** (önbellek temizlenerek soğuk başlangıç) da mutlaka yürütülmelidir
- **Arayüz değiştiğinde README ekran görüntülerini de yenileyin**: Kullanıcının gördüğü arayüzlere (kabuk/ana sayfa/profiller/analitik/asistan) dokunulduğunda, paketi kapatmadan önce `cd frontend && node scripts/readme-screenshots.mjs` çalıştırarak 6 görseli (4 temel aksiyon GIF'i + 2 statik görsel, 1440×900 açık tema) yeniden çekin ve görsel alt yazılarındaki sürüm numarasını güncelleyin; demo veritabanını `backend/script/demo/seed-internal-ops-demo.js --days 30` + "Veri Analitiği → Özeti Yeniden Oluştur" ile yenileyin (iç iş birliği senaryosu, uid öneki demo-io-); gün aşırı veya parametre değiştirerek yeniden oynatmadan önce eski verileri `demo-io-` önekine göre temizleyip metrikleri yeni temel çizgiye döndürün (bkz. "Alan Kavramları Hızlı Başvuru · Demo Temel Çizgisi" satırı). Eski seed-analytics-demo.js emekliye ayrılmış ziyaretçi senaryosu sürümüdür; yalnızca arşiv amacıyla tutulur ve artık temel çizgi olarak kullanılmaz
- **Alışılmış bir arayüzü değiştirmek beş koşulu sağlamalıdır**: sıfır işlemle varsayılan değer / mevcut yeteneklerde gerileme olmaması / temel akışlarda ≤2 tıklama / gerçek kullanıcılar tarafından kullanılabilirlik / paralel kademeli geçiş — sağlanmıyorsa değiştirmeyin
- Düzeltme türündeki commit'ler değişiklik günlüğü (changelog) sayfasına sade dilde maddeler (≤3 madde, tür = Yeni/İyileştirme/Düzeltme) eklemeli ve ilk sıradaki rozeti doğrulamalıdır; 2026-10-23 itibarıyla günlük veritabanı güdümlüdür (`dcs_changelog`, taslak → yayınla → bildir), işlem kuralları için `frontend/AGENTS.md` içindeki "Değişiklik Günlüğü Kesin Kuralları" bölümüne bakın
- Sade dildeki günlükleri `.workshop/logs/` dosyasına ekleyin; çoktan seçmeli sorular için her zaman bir HTML karar sayfası hazırlayın (`.workshop/plans/` altında arşivlenir, oturum dizinine yazılmaz), **yanıt için tek geçerli kanal = kullanıcının sohbette açıkça söylemesidir**
- **`deploy/converter/worker.py` (dönüştürme işçisi) değiştiğinde testlerini manuel çalıştırın**: `cd deploy/converter && python -m unittest discover -s tests` — Python ile yazılmıştır, Maven veya vitest kalite kapılarının hiçbirinde yer almaz ve depoda bunu sizin yerinize çalıştıracak bir CI yoktur. Windows üzerinde "tüm grubu sonlandırma" testi tasarım gereği atlanır; değişiklikleriniz buraya dokunuyorsa testleri bir de Linux makinede çalıştırın

**Kanıt Toplama ve Sonuç Standartları (inceleme raporları / alt ajan çıktıları / hata sınıflandırması için geçerlidir; küçük arayüz ve metin düzeltmeleri muaftır):**

- **Hata sınıflandırması dört yönlü çapraz doğrulama gerektirir — kodu bizzat okuma + git log + mevcut veri + çalışma zamanı doğrulaması; sonuçlar kanıt düzeyine göre dört kademeye ayrılır**: ① Testle doğrulandı (mevcut ana dalda başarısız olan bir test ekleyin) ② Testle çürütüldü (geçerli bir çıktıdır, rapora aynı şekilde yazılır) ③ Kaynak kodu takibiyle doğrulandı (neden test yazılamadığını açıklayın) ④ Doğrulanmadı (eksik olan somut koşulları yazın, genelgeçer biçimde "ortam gerekiyor" yazmak yasaktır). Kademeler arasında seviye atlanamaz: statik çıkarım yalnızca "bu yol mevcut" diyebilir, test yalnızca "verilen girdide hata oluşuyor" diyebilir; **yalnızca çalışma zamanı günlükleri "canlı ortamda gerçekten yaşandı, ne sıklıkta ve ne boyutta oldu" diyebilir**. İnceleme raporları (çok koltuklu inceleme / alt ajanlar) **sonuç değil ipucudur**; doğrulanmadan hata gibi düzeltilemez ve yeniden üretilemeyen sorunlar düzeltilmiş gibi raporlanamaz.
- **Kanıt kademesi yazılı olarak kayda geçirilmelidir; etiket yoksa doğrulama da yoktur**: Her hata sonucu ve her düzeltme commit'i için sade dildeki günlükte / inceleme raporunda dört kademeden hangisine girdiği + kırmızı-yeşil kapalı döngü sonucu belirtilmelidir. İncelemeler boyunca biriken "Doğrulanmadı" listesi test altyapısının yapılacaklar listesidir; "AI yeteneği yetersiz" denilerek geçiştirilemez.
- **"Sorun yok" sonuçları denetlenebilir olmalıdır**: "Sorun yok / güvenli olduğu doğrulandı" yazarken aynı maddede kontrol edilen yolları (satır numaralarıyla) ve **açıkça kontrol edilmeyen yüksek riskli alanları** listeleyin (yoksa "bilinen kapsanmamış alan yok" yazın; boş bırakmak veya "sorun yok gibi görünüyor" tarzı muğlak ifadelerle geçiştirmek yasaktır — bu da başka bir yanlış beyan biçimidir); yetki aşımı / enjeksiyon / veri bozulması türündeki güvenlik sonuçlarında en bariz karşıt örneğin neden geçerli olmadığı da açıklanmalıdır.
- **Çok koltuklu mutabakat ≠ doğruluk**: Aynı bağlamdan yoksun şekilde aynı diff'i okuyan birden fazla inceleme koltuğu aynı yerde tutarlı biçimde yanılır — "N koltuk mutabakatı" bir geçerlik ölçütü değil yalnızca örtüşme oranıdır; her madde yine yukarıdaki dört kademeye göre tek tek doğrulanmalıdır. Mekanizma düzeyindeki önlem **her koltuğa farklı bir perspektife ait kontrol listesi vermektir** (eşzamanlılık / sözleşme / işlem (transaction) / yetki aşımı için ayrı birer koltuk); aynı sorunun birden fazla modelle yeniden hesaplanması çapraz doğrulama sağlayabilir ancak nihai onay damgası yerine geçmez.
- **İnceleme raporları iki noktayı açıkça yazmalıdır**: ① **Hangi kodun incelendiği** — başlangıçta temel alınan commit hash'ini yazın (veya "commit edilmemiş çalışma alanı değişikliklerini içerir" notunu düşün), depo durumu iddialarına (neyin izlendiği / commit edilip edilmediği / çakışma olup olmadığı) gerçek dal üzerinde çalıştırılan komutları ve çıktılarını ekleyin; PR web sayfasındaki diff gerçek değişikliklerin yalnızca bir kısmını gösterdiğinden inceleme öncesinde yerelde üç yönlü (three-way) diff ile doğrulayın; ② **Arama/erişim gerilemesi olup olmadığı** — dizinleme başarısız olup grep'e düşüldüyse veya dosyaların yalnızca bir kısmı okunarak sonuca varıldıysa bunu raporda belirtin (bu erişim gerilemesidir; "Sık Kullanılan Komutlar" bölümündeki araç yedeklemesinden farklıdır).
- **Testlerin yeşile dönmesi ≠ sorunun çözülmesi**: Assertion değiştirmek, bağımlılıkları her zaman başarılı dönen sahte nesnelerle (stub) değiştirmek veya test senaryolarını atlamak **doğrulama kapsamını değiştirir** — gerekçesi ve kapsam değişimi mutlaka yazılmalı ve düzeltmenin bir tek vakayı değil bir sorun sınıfını çözdüğünü teyit etmek için **en az bir benzer girdi / senaryo ile daha doğrulanmalıdır** (veya tüm depoda neden yalnızca bu noktada bulunduğunu açıklayın). Testin geçmesi yalnızca verilen ortam ve assertion sınırları içindeki davranışın sağlandığını kanıtlar; ne canlı ortamda daha önce yaşandığını ne de sistemin bütünüyle doğru çalıştığını kanıtlar.

### 6. Karar Sayfası ve Plan Dokümanı Standartları (Ana-Alt İki Katmanlı Yapı + Süreç Boyunca Görünürlük, Kullanıcının Zorunlu Kuralı)

**Dokümanlar iki katmana ayrılır**:
- **Ana Karar HTML'i + Ana Plan MD'si** (her iş hattı için birer set, ör. `20261021-ability2-master-plan.md`, `phase2-master-plan.md`): paketler arası yol haritası ve tek ana kayıt defteri. **Her paketin kapanışında ana plan durumu güncellenmelidir (onay işareti + commit bağlantısı)** — yalnızca karar sayfasını/günlüğü güncelleyip ana defteri atlamak, kodu eksik teslim etmekle eşdeğer suçtur (2026-10-22 tarihinde güncellenmesi duran iki ana defter kullanıcı tarafından tespit edilmiş olup ders olarak kayıtlardadır).
- **Çoklu Alt Karar HTML'leri + Alt Plan MD'leri** (her pakete başlamadan önce birer adet üretilir; yalnızca `.workshop/plans/` konumuna yazılır, oturum viz dizinine yazılmaz).

**Ön Koşul Kesin Kuralı (2026-10-27 kullanıcı ek kuralı)**: **Her yeni gereksinim geliştirmesinde, kod yazmaya başlamadan önce mutlaka karar HTML'i çıkarılmalıdır** — karar sayfası yoksa işe başlanmaz; sayfadaki her soru için (salt arka uç soruları dahil) yalnızca arayüz sorularında seçenek sunmakla yetinilmeyip **2-3 seçenek üzerine beyin fırtınası yapılmalı** ve karşılaştırılarak en iyi öneri sunulmalıdır. Çok küçük yamalar muaf tutulabilir ancak "yeni gereksinim / yeni iş paketi / metrik değişikliği / etkileşim değişikliği" kesinlikle muaf değildir.

**Alt Karar Sayfası Katı Kuralları (biri bile eksikse yeniden yapılır):**
1. Her soru için **2-3 seçenek + ★ Öneri + sade dilde neden/risk (why/risk)** üretin; tek seçenek sunup doğrudan önermek yasaktır (2026-10-22 tarihinde sıkıştırılmış sayfadaki 4 tek seçenekli soru kullanıcı tarafından yakalandıktan sonra tamamlanmıştır). **Arka uç soruları için de aynı kural geçerlidir**: API tasarımı / tablo şeması / eşzamanlılık stratejisi / geçiş yolu için aday seçenekler maliyet ve riskleriyle karşılaştırıldıktan sonra öneri sunulmalıdır.
2. **Sıfır jargon**: Kullanıcıya dönük her yerde tamamen sade günlük dil kullanın; teknik terimleri ya hiç yazmayın ya da hemen yanında parantez içinde tek cümlelik sade açıklamayla verin. Soru listesi, akış şemaları ve tablo hücrelerinin tamamı bu süzgeçten geçmelidir.
3. Sayfayı üretmeden önce **bir görsel tasarım becerisini (skill) inceleyin** (ör. design-taste-frontend) ve kurallarına göre dizgi yapın: mobil görünümde sıfır yatay taşma, durumlar için metin rozetleri ve sunmadan önce **modelin yerleşik görsel okuma doğrulaması** (ekran görüntüsünü Read ile açarak inceleme).
4. **Ön yüzle ilgili sorular mutlaka "Düzeltme Öncesi ve Sonrası Temsili Arayüz" karşılaştırması içermelidir** (elle yazılmış HTML/CSS mock yeterlidir; "Temsili görsel; uygulama sonrasında gerçek ekran görüntüsüyle değiştirilecektir" notu düşülmelidir).
5. Sayfa sonuna revizyon geçmişi yazın (ne zaman, neyin, neden eklendiği/değiştirildiği).
6. **Zorunlu sayfa yapısı (2026-10-27 kullanıcı ek kuralı)**: ① **Yürütme Akışı bölümü** (bu paketteki işlerin hangi sırayla yapılacağı ve her adımın nasıl doğrulanacağı); ② **Tıklanabilir Soru Kontrol Listesi** (bağlantı navigasyonu ile listedeki soru numarasından ilgili alt bölüme doğrudan geçiş ve yanıtladıktan sonra geri dönüp bakabilme); ③ Soru numarası / sonuç / düzeltildi durumunun metin rozetleriyle ilk bakışta anlaşılır olması.
7. **Seçenek numaralandırmasında her zaman 1 / 2 / 3 şeklinde Arap rakamları kullanın (2026-11-10 kullanıcı kural değişikliği)**: Geleneksel harf veya sıra etiketleri (A/B/C vb.) kullanmayın — rakamlar sohbette kolayca telaffuz edilir ve karar yanıtında net yazılır (`Q1-3`, `Q2 -> 2`). Kararlaştırıldı / Kullanımdan Kaldırıldı gibi durumlar numara işgal etmeden metin rozetleriyle (`Karar verildi · Uzman`, `Vazgeçildi`) gösterilir.
8. **Her seçeneğin kendine ait gerçekçi bir arayüz görseli olmalıdır (2026-11-10 kullanıcı kural değişikliği)**: Yalnızca önerilen seçeneğe görsel çizip diğer seçenekleri metinle geçiştirmek yasaktır. Aynı sorunun tüm seçeneklerinde aynı veri seti ve aynı boyut (1440×900) kullanılarak yan yana bakıldığında "hangisinin daha rahat göründüğü" kıyaslanabilmelidir; farkın hangi satırlarda/alanlarda olduğunu okuyucuya aratmak yerine metin içinde açıkça yazın. En az bir "Mevcut Durum / Olduğu Gibi" kontrol seçeneği bulunduğunda açıkça "Önerilmez" olarak işaretleyin.
9. **Oturum içi açılır katman (popover/overlay) çözümlerinde veri adedinin yeterli olduğu kanıtlanmalıdır**: Liste türündeki giriş noktalarına yalnızca 3-4 göstermelik kayıt koymayın — gerçek veri hacmine göre doldurun (bu deponun demo temel çizgisi: 8 uzman + Genel), arama/gruplama ekleyin ve ekran görüntüsünde kayıt sayısı sayılabilir olsun.
10. **Karar sayfası HTML iskeletini `docs/agents/board-skeleton.md` şablonuna göre yazın** (header / 01 Öncesi-Sonrası Karşılaştırma / … / 10 Revizyon Geçmişi / footer yanıt dizgesi; tüm görseller tıklandığında orijinal boyutta açılabilir olmalıdır); diyagramları gerçek grafik kütüphanesiyle çizin (Kural 12) ve kalite kapısından mutlaka geçirin (Kural 11).
11. **Karar sayfası kalite kapısı (her seferinde çalıştırılması zorunludur, betik `.workshop/tmp/` konumunda tutulur)**: 1440 ve 390 çift görünüm genişliğinde `scrollWidth == innerWidth`, öğe bazında sağ kenar (right) taraması `bad=[]`, `#q0..#qN` + `#qlist` bağlantılarının (anchor) tamamı mevcut, tüm `<img>` öğeleri `naturalWidth>0` koşulunu sağlıyor ve `pageerror`/console error boş; ardından değiştirilen bölümlerin bölgesel ekran görüntülerini alıp **modelin yerleşik Read aracıyla görselleri okuyarak** kontrol edin. Sayfayı yalnızca tüm kapılar yeşil olduğunda sunun; dosyayı **yalnızca `.workshop/plans/` konumuna** kaydedin (oturum viz dizinine yazmayın, çift yazma yapmayın, md5 kopya kontrolü yapmayın); eski sayfaların üstüne "Yerini vX aldı" bandı ekleyin ve yeni yanıt kabul etmeden yalnızca arşiv olarak tutun.
12. **Akış şemaları gerçek bir grafik kütüphanesiyle çizilmelidir, metin düğümleriyle uydurulamaz (2026-11-19 kullanıcı ek kuralı)**: Yerelde `drawio-skill` kuruludur (ayrıca mermaid kullanılabilir); her paketin kanıt bölümündeki yürütme akış şemaları ve çağrı zinciri diyagramları SVG olarak dışa aktarılıp sayfaya gömülmeli (`<img>`, `.workshop/plans/assets-*/x.svg` hedefine işaret edecek şekilde) ve çizim tamamlandığında **yerleşik Read ile SVG/PNG açılarak gözle kontrol edilmelidir**; `<div class="fnode">` ile okları uç uca dizmek yalnızca taslak sayılır, teslimat sayılmaz.

**Yeni Gereksinimler İçin Üç İçerik Kapısı (2026-12-14'te eklendi; dört ürün becerisinin gerçek testi sonrasında damıtıldı):**

> **Neden yalnızca çıktıları zorunlu tutuyoruz**: 2026-12-14 tarihinde gerçek bir gereksinime ait yedi soruluk bir karar sayfası üzerinde `before-you-build` / `opportunity-solution-tree` / `write-spec` / `strategy-red-team` test edildi (tek model, tek gereksinim) — becerileri takip etmek **fazladan sorun bulmadı**, sağladığı tek ek katkı sayfada başlangıçta eksik olan aşağıdaki üç unsur oldu. Bu yüzden tabloda çıktılar zorunlu tutulmuştur, beceriler ise yalnızca örnek şablondur: beceri kurulu değilse veya çalıştırılamıyorsa "Zorunlu Çıktı" sütununa göre hareket etmeniz yeterlidir. Bu üç kapı yalnızca karar sayfası hazırlama, sayfayı sunma ve alt plan yazma aşamalarını yönetir; kod yazma / inceleme / kabul aşamalarında kullanılmaz; çok küçük yamalar ön koşul kesin kuralına göre muaftır. Etkisi doğrulandı: aynı yaklaşım söz konusu eski sayfada bir kez çalıştırıldığında, doğrudan kaynak metni okuyarak belirlenebilen 17 sorunun 14'ü yakalandı — düzen/görünüm kapıları da bu tür sorunların hiçbirini yakalayamaz.

| Aşama | Zorunlu Çıktı | Referans Beceri |
|------|---------|-------------|
| **Sayfayı hazırlarken** | ① Sayfa başına **"Tamamlanmış Sayılması İçin Ölçüt"** başlıklı kısa bir alt bölüm ekleyin: ölçülebilen 1-3 sayı (şu an kaç → hedef kaç → ne kadar süre sonra ölçülecek); gerçekten ölçülemiyorsa nedenini yazıp ölçülebilen başka bir göstergeyle değiştirin. ② Her sorunun ★ seçeneğindeki `.risk` altına üç cümle ekleyin: **ilk çökmesi en muhtemel varsayım**, **en düşük maliyetli doğrulama yöntemi** (yarım günde yapılabilecek: kod okuma / prob çalıştırma / veri sorgulama), **hangi noktada vazgeçileceği veya seçenek değiştirileceği** | `write-spec` (①); `strategy-red-team` (②); `before-you-build` kırmızı takımın (red-team) alt kümesidir, tek başına kullanılmaz |
| **Sayfayı sunmadan önce** (önce kusurları bulup sayfayı güncelleyin, ardından Katı Kural 11'deki düzen kapısından geçirin — kapı güncellenmiş sayfayı esas alır) | Sayfadaki tüm ★ seçeneklerini **bir tur eleştirel incelemeden geçirin**: önce önerilen seçeneği çarpıtmadan en güçlü haliyle savunun, ardından "hangi koşullarda çökeceğini" açıkça yazın. Üç kategoriyi kontrol edin: sayfa içindeki tutarsızlıklar, yazılması gerekirken yazılmayanlar (yetki / kiracı (tenant) / eşzamanlılık / maliyet / temizlik / `docs/roadmap.md` içindeki "Açıkça Kapsam Dışı" listesiyle mutabakat) ve kod gerçekleri veya git log ile çelişkiler. Metni okuyarak netleştirilebilenleri anında sayfada düzeltin; çalıştırılmadan bilinemeyecek olanları soru listesine alıp "Canlı Test Bekliyor" olarak etiketleyin; yapılan değişiklikleri sayfa sonundaki revizyon geçmişine kaydedin | `strategy-red-team`; çağırırken **"tamamı sade günlük Çince olsun" diye açıkça belirtin** — şablonundaki İngilizce etiketler aksi halde çıktıya olduğu gibi sızar ve Katı Kural 2'yi ihlal eder |
| **Karar yanıtı sonrası alt plan yazarken** | Üç bölümü eksiksiz ekleyin: **Başarı Göstergeleri** (sayfa başındaki sayı grubunu buraya kopyalayın), **Yapılmayacaklar Listesi** (sayfadaki "Açıkça Kapsam Dışı" maddeleri + yanıt sırasında yeni çıkarılanlar), **Yanıt Bekleyen Sorular** (her maddeyi kimin yanıtlayacağı ve işe başlamayı engelleyip engellemediği). Başarı göstergelerini eşzamanlı olarak `acceptance-prompt-*.md` içine de kopyalayın, paketi kapatırken sayıları tek tek karşılaştırın; ölçüm zamanı henüz gelmediyse hangi gün ölçüleceğini yazın. Tamamını kopyalayıp gereksinim dokümanına dönüştürmeyin — geri kalan bölümler alt plan / mühendislik kırılımı / kabul istemiyle (prompt) mükerrerdir | `write-spec`; sizden "kullanıcıya sohbet havasında takip soruları sormanızı" ister — tüm takip sorularını ayrı ayrı sormak yerine sayfadaki yanıt bekleyen sorulara dahil edin |

Soru "yapmaya değer mi / önce hangi parçadan başlanmalı" türündeyse sayfayı hazırlarken iki unsur daha ekleyin: ölçülebilir bir sonuç (şu an kaç → hedeflenen kaç) ve "göstergenin kaça ulaşmasının başarı sayılacağı" önceden belirlenmiş küçük bir deney (`opportunity-solution-tree`); elinizde kullanım verisi veya kullanıcı görüşmesi yoksa açıkça "Bu bir varsayımdır" şeklinde belirtin.

Üç kapının çıktılarını aşağıdaki şablona göre doldurun (her satıra bir öğe; eksik öğe varsa yapılmamış sayılır):

```
Karar panosu yayınlarken başa şunu yazın:
Şimdi: <metrik> = <mevcut> | Hedef: yayından <N> gün sonra <X> | Ölçüm: <hangi tablo / sayfa / SQL>
Önerilen seçenek için üç satır ekleyin:
Çökme olasılığı en yüksek varsayım: <tek cümle> | En ucuz doğrulama: <yarım günde yapılabilecek somut bir test> | Vazgeçme ölçütü: <ne olursa ilerlemekten vazgeçilir>
Yayın öncesi kontrol listesi (her kutuyu işaretleyin):
[ ] Pano içi çelişkiler  [ ] Eksik maddeler (yetki/kiracı/eşzamanlılık/maliyet/temizlik/roadmap uyumu)  [ ] Kod gerçekleri veya git log ile çelişki
```

### Arayüz Karar Sayfası, Temsili Karşılaştırma ve Yeniden İşlemeyi Önleme Katı Kuralları

1. **Önce bilgi mimarisi, sonra veri mimarisi**: Sayfa yapısı / navigasyon içeren sayfalarda önce kullanıcı görevlerini yazın (nerede bulunur, kaç adımda tıklanır, ne görülür, değişiklik kimi etkiler); veri kapsamı, yetkiler ve tablo şemalarını yalnızca gerekçe bölümüne yazın. İçeride var olmayan varlıklar arayüz navigasyonuna dönüştürülemez; arka uç kavramları doğrudan sol menü haline getirilemez.
2. **Sayfa başına tek konu, ≤8 soru; incelemeler yalnızca eke girer**: 8 soruyu aşarsa sayfa bölünmeli veya önce alt sayfa açılmalıdır; çok koltuklu inceleme / OCR kaynaklı P0–P2 listeleri tek cümlelik sade dile çevrilerek ek / yapılacaklar bölümüne alınır; sınıf adları ve satır numaraları soru metnine yığılmaz, yeni soru numaraları ekleyerek sayfa şişirilmez.
3. **Aynı anda yalnızca tek bir ana aktif karar sayfası tutulur**: Yeni sayfa yayınlandığında diğer sayfalar "Sırada / Beklemede / Yerini Yenisi Aldı" olarak işaretlenmelidir; yerini yenisi alan eski sayfanın üstüne bant eklenir, gövdede yalnızca güncel sonuçlar bırakılır, eski tartışmalar, inceleme süreci ve sürüm geçmişi revizyon geçmişine veya daraltılabilir alanlara taşınır; sayfa başındaki giriş özeti (lede) ≤5 satır olmalı ve önce sonuç ile öneriyi vermelidir. İki sayfada aynı anda "Yanıt Bekleniyor" yazarak kullanıcıyı ve ajanı tahmine zorlamak yasaktır.
4. **"Tüm Öneriler Uygulandığındaki Bütüncül Arayüz" teslim edilmelidir**: Her sorunun seçenek görsellerine ek olarak, 5 gerçek görev üzerinden (bul → gir → değiştir → kaydet → geri dön) her adımda ≤2 tıklama ile yürütülen en az 1 adet 1440 + 1 adet 390 birleşik prototip sunulmalıdır; bütüncül çözüm ortaya konulmadan sayfa yayınlanmaz.
5. **Düzeltme Öncesi/Sonrası temsili görseller için beş kural**:
   - **Düzeltme öncesi için elle çizim değil, gerçek uygulama ekran görüntüsü kullanılır**; yalnızca yepyeni sayfalarda salt temsili çizime izin verilir ve "Temsili görsel; uygulama sonrasında gerçek ekran görüntüsüyle değiştirilecektir" notu düşülür.
   - **Aynı boyut, aynı veri, aynı bileşen spesifikasyonu**: Gerçek bileşenler / stiller / token'lar temel alınarak çizilir; mevcut bileşenlerin yapamayacağı efektleri çizmek yasaktır; yeni bileşen gerekiyorsa iş kırılımında listelenir.
   - **Temsili görseller yalnızca çözümü anlatır, kabul kanıtı yerine geçemez**: Uygulama sonrasında gerçek 1440 / 390 (yönetici + üye) ekran görüntüleriyle değiştirilmelidir; karşılaştırma sayfasında yalnızca iki görsel göstermekle yetinilmeyip hangi satırların değiştiği ve her adımın kaç tıklama sürdüğü açıkça yazılır.
   - **Kritik durumları kapsayın**: Normal / boş durum / yükleniyor / hata / yetkisiz durumlarından en az birer örnek yer almalıdır; yalnızca verili ve şık görünen durum çizilemez.
   - **Veriler ve işlemler gerçek API / yetkilerle örtüşmelidir**: Görseldeki düğmeler, alanlar ve durumlar gerçek uç noktalara ve yetkilere karşılık gelmelidir; karşılığı olmayan hiçbir öğe çizilmez.
6. **Öznel görsel etkilerde kullanıcı gerçek uygulamayı erkenden görmelidir**: Sayfa yapısını ilgilendiren veya 3 soruyu aşan büyük değişikliklerde, karar yanıtı sonrasında önce 1 sayfalık "Nihai Yaklaşım + Değişecek Sayfalar + Değişmeyecekler" özetini çıkarın ve gerçek bir alt bölüm üzerinde dikey kesit prototipi (gerçek bileşen + gerçek API + 1440/390 ekran görüntüsü) hazırlayıp kullanıcıya gösterin; onay alındıktan sonra toplu yaygınlaştırmaya geçin. Her şeyi bitirip kullanıcıya gerçek uygulamayı ilk kez en sonda göstermek yasaktır.
7. **Kullanıcının kendi sözlerini önce "X istediğinizi, Y istemediğinizi anlıyorum" şeklinde yeniden ifade edin**: "Yalnızca kişisel ayarlar kalsın" gibi kelime anlamıyla aşırı genelleştirilmeye açık ifadeler için sayfada karşıt örnekleri açıkça yazın; yeni sayfa eski sayfayla çeliştiğinde iki farklı sonucun bir arada yaşamaması için eski sayfanın durumunu güncelleyip hangisinin diğerinin yerini aldığını belirtin.
8. **Yanıt ve kapsam disiplini**: "Önerilene göre ilerle" onayı yalnızca sayfada açıkça listelenen sorular için geçerlidir; sayfa dışı konular veya incelemede yeni bulunan bulgular yapım talimatı sayılmaz; yeni fark edilen sorunlar mevcut pakete sıkıştırılmaz, yalnızca yapılacaklar listesine kaydedilir; geliştirmeye başlamadan önce mevcut paketin kapsamı ve yapılmayacaklar listesi tek cümleyle yeniden özetlenir.
9. **Başarı göstergelerinden en az biri kullanıcı deneyimi sonucu olmalıdır**: Yalnızca "API X döndürür / sol menüde N öğe var / 0 taşma" gibi teknik ölçütlerle yetinilemez; "tüm görevler uçtan uca tamamlanıyor, iç içe geçmiş eski paneller yok, mükerrer açıklama kartları yok, 'XX Yönetimine Git' çıkmaz sokakları yok" gibi deneyim sonuçları bulunmalı ve kapanışta kullanıcının kendi ifadelerine göre madde madde işaretlenmelidir.
10. **Kalite kapısı olarak yazılabilen her kural kapı haline getirilmelidir**: Karar sayfası kapısı soru sayısını, birleşik prototipi, temsili görsel etiketlerini ve yasaklı kelimeleri denetler; uygulama kapısı gerçek rotaları / gerçek bileşen ekran görüntülerini / çift rol ve çift boyutu / boş ve hata durumlarını denetler. Her oturumda bağlamı doldurmamak için kural dosyalarına vaka dosya adları, tarihli olaylar ve uzun dosya yolları değil yalnızca genel kurallar yazılır (vakalar `.workshop/logs/` içinde tutulur).

**Arayüz Öğesi Yetkilendirme ve Mutabakat Kesin Kuralı (Kullanıcının Zorunlu Kuralı):**

1. **Yalnızca iki geçerli kaynak vardır**: kullanıcının mevcut sohbet turundaki açık talebi veya karar HTML'inde madde madde listelenen soru metinleri / seçenek yazıları. Sayfada tek tek belirtilmeyen hiçbir görünür arayüz öğesi (düğme, anahtar, rozet, köşe sayacı, chip, etiket, simge/logo, grup başlığı, ek açıklama metni, sekme, menü öğesi, bildirim/toast) kesinlikle eklenmez. Eski kodda bulunması, referans ürünlerde (ZCode vb.) yer alması, eski mock / eski ekran görüntülerinde görülmesi, uygulama planına sonradan eklenen kırılımlar veya şablon yer tutucuları — **bunların hiçbiri yetki teşkil etmez**.
2. **"Önerildiği Gibi" tam yetki anlamına gelmez**: Yalnızca karar panosundaki soru numarası ve ilgili seçenekte açıkça yazılan uygulama için geçerlidir; mock görsellerine karışmış eski sayfa öğelerini, eski temel çizgi bileşenlerini veya listelenmemiş ayrıntıları birlikte hayata geçirme yetkisi vermez; pano dışı bulgular = yalnızca yapılacaklar listesine kaydedilir, mevcut partiye sıkıştırılmaz. Kullanıcının daha önce kaldırılmasını istediği arayüz öğeleri "eski temel çizgide hâlâ var / X'e benzetildi / 1:1 kopyalandı" gerekçeleriyle yeniden ortaya çıkamaz; geri eklenmesi kullanıcının bu turda açık talimat vermesini gerektirir.
3. **Uygulamadan önce "Görünür Öğe Kaynak Tablosu" yazın**: Bu partide eklenen veya değiştirilen kullanıcıya görünür her öğenin kaynağını tek tek belirtin (pano soru no + seçenek / kullanıcının kendi ifadeleri / kullanıcının korunmasını onayladığı mevcut temel çizgi); kaynağı bulunamıyorsa silin ya da durup sorun, "önce yapalım sonra bakarız" demeyin. Uygulama planını karar panosuyla kalem kalem mutabakata tabi tutun; planda ortaya çıkan yeni UI öğelerini önce panoya dönerek onaylatın.
4. **Arka uç kavramlarını arayüze taşımayın**: Kapsam (kişisel / mevcut kiracı / platform düzeyi / kiracı), yetki dizgeleri, tablo adları / alan adları gibi arka uç kavramları kendi başınıza sayfa rozetlerine, köşe etiketlerine, başlık chip'lerine, sol panel gruplarına veya açıklama metinlerine dönüştürülemez; arayüzde yalnızca kullanıcı görev dili kullanılır (bu bölümün 1. maddesiyle uyumlu olarak). Başlıkların yanına panoda onaylanmamış rol / kapsam / salt okunur rozetleri eklenmez ("Salt okunur" gibi durum açıklamaları panoda açıkça belirtilen biçimde sunulur, fazladan chip yığılmaz).
5. **Kapanışta çift taraflı mutabakat (kapı kontrolü olarak yazılabilen her şey kapı kontrolü yapılmalıdır)**: `git diff` içinde eklenen/değiştirilen şablonlar için "öğe ↔ kaynak" bazında kalem kalem mutabakat yapın; ardından kaynaksız öğe olup olmadığını canlı ortam DOM doğrulamaları + 1440/390 ekran görüntüleri + modelin yerleşik Read görsel okumasıyla tekrar kontrol edin; fazladan öğe bulunursa önce silip yeniden doğrulayın ve günlüğün tuzaklar bölümüne kaydedin. Kritik kısıtları (ör. sol panelde kapsam rozeti olmaması, araç çubuğunda yetkisiz anahtar bulunmaması) kaynak kodu bağlantı koruma testlerine dönüştürün ki geri döndüklerinde testler kesinlikle kırmızı yansın.

**Önyüz düzeltmelerinde uçtan uca görünürlük (üç adımın tamamı zorunludur, katı kapanış kapı kontrolü):**
① Karar/planlama aşamasında düzeltme öncesi ve sonrası **simüle UI** karşılaştırması sunun → ② Koda dokunmadan önce **canlı ortam düzeltme öncesi** ekran görüntüsü alıp `.workshop/evidence/` konumuna kaydedin → ③ Düzeltme bittikten sonra **canlı ortam düzeltme sonrası** ekran görüntüsü alın, **öncesi/sonrası karşılaştırma HTML'i** üretin (`.workshop/plans/` konumuna kaydedilir) + neyin değiştiğini sade dille açıklayın. **Düzeltme kapanış kontrol listesi mutlaka "Karşılaştırma sayfası üretildi" maddesini içermelidir**—2026-10-27'de beşli incelemeden kaçan karşılaştırma sayfası kullanıcı tarafından bizzat işaret edilerek sonradan tamamlatıldı, ders kayıtlardadır; arayüz değişikliği olmayan salt arka uç düzeltmeleri karşılaştırma sayfasında birim testi / canlı doğrulama çapalarıyla açıklanır.

**Tuzak kaydı ve tekrarını önleme:**
- Her tuzak (eksiklik / sahte yeşil ışık / sessiz hata / güncellenmeyen doküman) sade dil günlüğünün "Tuzaklar" bölümüne kaydedilir ve mutlaka **mekanizma düzeyinde önlem** (katı kapı kontrolü / doğrulama / kontrol listesi maddesi) yazılır; "bir dahaki sefere dikkat ederiz" kabul edilmez.
- Kalıcı hale getirilmiş ders örnekleri: ana tablonun güncellenmemesi → kapanış kontrol listesine "Ana planı güncelle" maddesi eklendi; tek seçenekli sorular / eksik mock → bu bölümdeki katı kurallar 1/4; kapanışta söz verilen çıktılar (ör. PR bağlantıları) sözlü unutmaları önlemek için alt planla tek tek karşılaştırılıp işaretlenir; test sayısının çift sayılması (478) → her zaman tekilleştirilmiş gerçek sayı (239) esas alınır, eski sayıya atıf yapılmaz; vitest süresinde ani sıçrama = sonsuz döngü dedektörü; beşli incelemede karşılaştırma sayfasının atlanması → kapanış kontrol listesine "Öncesi/sonrası karşılaştırma sayfası" eklendi; **`@Tag("p0probe")` sonda grubu hiçbir standart kapı kontrolünde yer almaz** (`backend/pom.xml` içindeki iki profilin varsayılan grupları yalnızca `local` / `dev` içerir, çalışması için açıkça `-Dsurefire.groups=p0probe` verilmelidir) → sonda testleri uzun süre kimse fark etmeden kırmızı kalabilir (Parti 10'da tespit edilen `Au03ThinkingTierTest` içindeki 3 güncelliğini yitirmiş doğrulama `c310075` ile düzeltildi, 2026-12-11'de yeniden çalıştırıldığında 6/6 yeşil geçti, artık aktif kusur sayılmaz); **her parti kapanışında `p0probe` grubu mutlaka açıkça bir kez çalıştırılmalı**, tamamlandığında hata listesi `.workshop/plans/20261212-p0probe-known-red.md` (nedene göre sınıflandırılmış 47 maddelik bilinen çevresel kırmızı temel çizgisi) ile diff edilmelidir—yeni eklenen her kırmızı tek tek açıklanmalıdır; yalnızca `local` / `dev` yeşil diye kapanış ilan edilemez.

### 7. Alt Ajan Tempo Disiplini (2026-12-16 Kullanıcı Kuralı)

1. Kullanıcı konuşmada açıkça "hızlandır / teslimatı iste / ilerlemeyi sor" talebinde bulunmadıkça, ana ajan alt ajanlara kendiliğinden hiçbir acele ettirme, teslimat sıkıştırma veya kapsam daraltma mesajı gönderemez; buna "ilerleme senkronizasyonu", "lütfen ilerlemeyi bildirin", "lütfen nihai raporu teslim edin", "derhal", "en kısa sürede", "daha fazla genişletmeyin", "tahmini ne kadar sürer" gibi türevler dahildir.
2. Bekleme süresince ana ajan yalnızca iki şey yapar: ona bağımlı olmayan işleri bağımsız olarak ilerletir ya da dosya değişiklikleri, süreçler ve görev bildirimleri üzerinden durumu değerlendirir; tekrar tekrar kontrol etmez ve belirli aralıklarla mesaj göndermez.
3. Yalnızca alt ajan kendisi soru sorduğunda veya bir engel bildirdiğinde yanıt verilir; sadece soruyu yanıtlayıp karar verin, araya acele ettirici ifadeler sıkıştırmayın.
4. Sapmaları önlemek, iş ortasında kapsam daraltmakla değil; görevlendirme sırasında kapsamı, kabul kriterlerini, zorunlu kapı kontrollerini ve "tamamlandığında doğrudan nihai raporu teslim edin, ara bildirim gerekmez" notunu net yazmakla sağlanır.
5. Yanlışlıkla acele ettirme mesajı gönderilirse derhal geri çekin ve ilgili alt ajana açıkça "orijinal kalite gereksinimlerine göre tamamlayın, işi teslim etmek uğruna adım atlamayın" deyin.
6. Her görevlendirme isteminin sonuna şu sabit cümleyi ekleyin: "Orijinal iş emrine göre tüm geliştirmeyi, kırmızı-yeşil/geri alma doğrulamasını ve kapı kontrollerini tamamladıktan sonra nihai raporu teslim edin; ara ilerleme raporu vermenize gerek yoktur."

---

## Sık Kullanılan Komutlar ve Araçlar Listesi


> Ortam değişkenleri, arka uç derleme/başlatma-durdurma, birim testleri, önyüz komutları, test hesapları ve bağlantı dizgelerinin tamamı için bkz.
> `.workshop/plans/acceptance-prompt-*.md` (gitignored; hassas bilgiler yalnızca .workshop içinde tutulur).
> **Kesin Port Kuralı (yerel makine, 2026-10-24'te kullanıcı tarafından sıkılaştırıldı)**: Önyüz **her zaman 5188**, arka uç **her zaman 8090**—
> bu iki port dışında **hiçbir port kesinlikle açılamaz** (5189/5190/5192/5193 gibi port atlama/kaçınma yaklaşımlarının tamamı geçersizdir);
> önyüz her zaman `npx vite --port 5188 --host --strictPort` ile doğrudan başlatılır (strictPort: port doluysa hata verip temizlenir, otomatik port atlamaya izin verilmez);
> önyüzü yeniden başlatmadan önce eski örnek sürecinin kapandığını doğrulayın (Windows'ta npx altındaki vite alt süreçleri açık kalıp portu işgal edebilir ve yeni örneğin port atlamasına yol açar);
> arka uç da 8090 üzerinde tek örnek olarak sabittir. Herhangi bir doküman/istem/kabul adımında port yazılırken yalnızca 5188 / 8090 yazılır.
> **Kesin Süreç Hijyeni Kuralı (2026-11-01'de kullanıcı sorgusu sonrası eklendi)**: ZCode açılan her oturum/alt ajan için bir dizi
> `cmd → npx → node` MCP sunucusu (vision/z_ai/playwright/context7/dcs-pg/dcs-ssh) başlatır; Windows altında
> alt ajan bittiğinde sarmalayıcı bunları her zaman temizlemeyebilir; çok koltuklu incelemeler/iş akışları sık çalıştırıldığında yüzlerce yetim süreç birikebilir.
> Her parti kapanışında / uzun oturum sonunda mutlaka `.workshop/scripts/cleanup-stale-mcp.ps1 -Hours 6` çalıştırılmalı
> (varsayılan olarak yalnızca npx türevlerini temizler ve mevcut oturumu korur; eski dcs-pg/dcs-ssh süreçlerini de birlikte temizlemek için `-IncludeDcs` ekleyin),
> ve `netstat` ile 5188/8090 dışında hiçbir proje dinleyicisi kalmadığı doğrulanmalıdır.
> Karar sayfalarını görüntülemek için `python -m http.server` gibi geçici statik sunucular kullanmak **yasaktır**—doğrudan `file://` ile açın,
> Playwright için `page.goto('file:///...')` kullanın; bu tür sunucular hem kesin port kuralını ihlal eder hem de yetim süreç bırakır.
> Sık kullanılan giriş noktaları: `.workshop/tmp/package-backend.ps1` (mvn paketleme, dahili yerel depo + JDK21 içerir),
> `.workshop/tmp/start-backend-8090.ps1` ve önyüzü doğrudan başlatmak için `npx vite --port 5188 --host`.
> Doküman tutarlılığı kapı kontrolü: bu dosyayı veya README ekran görüntüsü ifadelerini değiştirdikten sonra `cd frontend && npm run check:agents` çalıştırın
> (AgentScope sürüm çapasını, ekran görüntüsü sayısını ve dokümanlardaki dosya yollarının gerçekten var olup olmadığını mekanik olarak doğrular; kırmızı = güncelliğini yitirmiş açıklama var).
> Araç geri dönüşü (varsayılan olarak MCP/skill yokken): veritabanı için node+pg veya psql (`PGCLIENTENCODING=UTF8`), HTTP için curl/node fetch,
> tarayıcı için öncelikle playwright MCP yoksa .workshop/tmp içinde özel betik, araştırma için resmi dokümantasyon sitelerinden fetch; seçim sonuçları sade dil günlüğüne yazılır.
> **Kesin Görsel Okuma Kuralı**: Mevcut model görsel girdisini desteklediğinde, ekran görüntüsü doğrulaması için PNG/JPG dosyalarını doğrudan `Read` ile açın, varsayılan olarak görsel MCP üzerinden dolanmak yasaktır; görsel MCP yalnızca model görsel desteklemediğinde veya kullanıcı açıkça istediğinde çağrılır.

## Önerilen Sık Kullanılan Skill Listesi (Senaryoya Göre, Sahada Sınanmış Olanlar Öncelikli)

> Kullanım: Skill aracıyla ada göre çağrılır; bu liste tam kapsamlı bir katalog değil, "sık kullanılan + önerilen" seçkisidir. ★ ile işaretlenenler bu projede kullanıcının katı zorunluluğu veya sık kullanılan zorunlu araçlardır.

| Senaryo | Önerilen skill | Tek Cümlelik Açıklama |
|------|-----------|-----------|
| ★ Önyüz UI değiştirme / karar sayfası hazırlama | `design-taste-frontend` | Katı kullanıcı kuralı: önyüz UI değişikliği yapılan her dalgada önce okunmalıdır (yönetim konsolu app-screens modunu izler: sakin kenarlıklar / küçük etiketler, gradyan parıltı yasak) |
| Element Plus bileşeni yazma/değiştirme | `el-dialog` `el-form` `el-table` `el-select` `el-date-picker` `el-drawer` `el-upload` `el-tabs` `el-message-box` | Her bileşen için bir sayfalık tuzak rehberi (props sessiz geri dönüşü / teleport stilleri / boş dizgenin boş değer sayılması vb., tamamı bu depoda yaşanmıştır) |
| EP teması ve tasarım dili | `element-plus-design-color` / `-typography` / `-layout` / `-border` / `element-plus-theming` | Yarım piksellik yazı boyutlarının geri dönmesini önlemek için tema token'larına / yazı boyutu kademelerine dokunmadan önce gözden geçirin |
| Vue kod kalitesi | `vue-best-practices` `vue-pinia-best-practices` `vue-router-best-practices` | Gereksiz dolambaçlardan kaçınmak için store/rota/bileşen değiştirmeden önce hızlıca göz atın |
| Zorlu Vue sorunlarını ayıklama | `vue-debug-guides` | Tepkisellik (reactivity) / yaşam döngüsü kaynaklı tuhaf davranışlarda müdahale etmeden önce buraya bakın |
| ★ Karar sayfası hazırlamadan önce beyin fırtınası | `brainstorming` | Soru başına 2-3 seçenek üretmek için malzeme kaynağı; §6 pano hazırlama standartlarıyla birlikte kullanılır |
| ★ Yeni gereksinimler için pano hazırlama / yayın öncesi eleştirel inceleme | `strategy-red-team` (`before-you-build` bunun alt kümesidir, tek başına kullanılmaz) | Yöntem ve zorunlu çıktılar için §6 "Yeni Gereksinimler İçin Üç İçerik Kapısı" bölümüne bakın; şablonunda İngilizce etiketler bulunduğundan çağırırken açıkça "tamamı sade Çince olsun" diye belirtin |
| ★ Karar yanıtından sonra alt plan yazma | `write-spec` | Yalnızca üç bölümü ödünç alınır (Başarı Göstergeleri / Yapılmayacaklar Listesi / Açık Soruları Kim Yanıtlayacak); takip soruları ayrı soru penceresi açılmadan panodaki açık sorulara dahil edilir |
| Yapmaya değer mi / önce hangisi yapılmalı soruları | `opportunity-solution-tree` | Ölçülebilir sonuç + önceden "kaça ulaşırsa başarılı sayılacağı" belirlenmiş küçük bir deney; kullanım verisi yoksa varsayım olduğu açıkça belirtilir |
| ★ Kendini sorgulama (self-grill) / öz inceleme | `grill-me` `grilling` `grill-with-docs` | Kapanıştan önce kendi çözümünüzü ve diff'inizi bu üç keskin araçla sorgulayın (kullanıcının özel talebi) |
| Kod inceleme işbirliği | `requesting-code-review` `receiving-code-review` `review-agent` | İnceleme koltuğu görevlendirirken / inceleme raporu alırken izlenecek yaklaşım (raporlar nihai hüküm değil, ipucudur) |
| E2E / canlı doğrulama | `webapp-testing` | Playwright gezintisi, doğrulamalar (assertions) ve ekran görüntüsü alma kalıpları |
| Sistematik sorunları ayıklama | `systematic-debugging` `verification-before-completion` | Önce yeniden üretin sonra düzeltin; bitirmeden önce sezgiye dayanmadan madde madde doğrulayın |
| Planlama ve yürütme | `writing-plans` `executing-plans` `planning-with-files-zh` | Parti planlaması ve oturumlar arası devam çalışmalarında kullanılır |
| Ekran görüntüsünden koda dönüştürme | `image-to-code` | Tasarım taslaklarından veya rakip ekran görüntülerinden sayfa oluşturma |
| Oturum içi görselleştirme | `visualize` | HTML görselleştirme kartları (karşılaştırma sayfaları / şemalar) üretir, `.workshop/plans/` konumuna kaydedilir |
| ★ Gerçek akış şeması / mimari diyagram çizme | `drawio-skill` | 2026-11-19'da eklenen kullanıcı kuralı: akış şemaları mutlaka grafik kütüphanesiyle çizilmelidir (drawio'dan SVG dışa aktarıp panoya gömerek), metin düğümleriyle geçiştirilemez; ayrıca mermaid de kullanılabilir |
| Doküman işbirliği | `documents:docx` `doc-coauthoring` | Word türü materyallerin teslimi |
| İş akışı orkestrasyonu | `dynamic-workflows` (betik yazmadan önce skill'i okuyun) `dispatching-parallel-agents` `subagent-driven-development` | Çok koltuklu paralel inceleme / toplu çalıştırma için; iş akışları yalnızca kullanıcı açıkça söylediğinde başlatılır |
| Yeni araç geliştirme | `skill-creator` (yeni skill oluşturma) `mcp-builder` (MCP aracı oluşturma) | Yeniden kullanılabilir yetenekleri kalıcı hale getirirken |
| Görsel materyaller | `imagegen` `banner-design` `brand` | README banner / ikon türleri |

**Disiplin**: Skill bir kalkan değil, referans girdisidir—sonuçlar yine "hesaplanmış stil doğrulamaları + ekran görüntüleri + yerleşik görsel okuma" üçlüsüne dayanmalıdır; hangi skill'in çağrıldığı ve hangi önerilerin benimsenip hangilerinin reddedildiği sade dil günlüğüne yazılmalıdır.

---

## Harici Ajan Kaynak Kodu Referans Kitaplığı (Yerelde Salt Okunur)

> `docs/agents/external-code-references.md` konumuna taşındı: yereldeki `D:\Git\git-github\` altında bulunan 11 referans depo, sürüm çapaları, her birinin bu depoda nereye karşılık geldiği, göreve göre hızlı arama ve "Dahil Edilmeyenler" listesinin tamamı bu sayfadadır.
> Üç disiplin kuralı (**salt okunur**, **lisans katmanlaması**, **sürümler yalnızca karşılaştırma amaçlıdır**) sayfayla birlikte taşınmıştır ve kapsamı değişmemiştir: AGPL-3.0 / GPL-3.0 / Open WebUI özel lisanslı depolar salt okunurdur, **kodlarının bu depoya aktarılması kesinlikle yasaktır** (bu depo Apache-2.0 lisanslıdır).
> AI asistanını, ajan motorunu, konuşma arayüzünü veya model kanallarını değiştirmeden önce bu sayfaya bakın; dizin mevcut değilse atlayın ve CI / betik / pom içine yazmayın.

---

## 🔥 Mevcut Giriş Noktaları (Yeni Oturumlarda Önce Okuyun)

- Tek çalışma alanı: `D:\Git\git-gitee\smart-dock`; varsayılan geliştirme dalı: `master`; bakımcılar doğrudan commit atabilir, AI ajanları kısa ömürlü dallar/taslaklar üzerinden ilerler ve birleştirme kararı kullanıcıya aittir (bkz. "Dal ve Commit Stratejisi")
- 2. Faz plan girişi: `.workshop/plans/phase2-development-plan.html` (Parti 7-12 + 1. Faz kalan işleri sıfırlama tablosu)
- Son gelişmeler: `git log --oneline -10` + `.workshop/logs/phase2-profile-analytics.md` son kısmı
- Her partiye başlamadan önce karar sayfası hazırlayın (çoktan seçmeli sorular HTML içine konur, soru penceresi açılmaz, tahminde bulunulmaz; pano hazırlama standartları ve üç içerik kapısı için bkz. §6); Parti 7-12: Veri Toplama Kalitesi → Analiz Derinliği → Profil Operasyonelleştirme → Çoklu Örnek → Güvenlik ve Uyumluluk → Deneyim Teslimatı

---

---

## Adlandırma ve Token Kuralları (2026-11-13 Kararları Q1–Q4, Yanıtta Tamamı Önerildiği Gibi Onaylandı)

> Dört sorunun orijinal metni ve aday seçenekleri `.workshop/plans/20261113-naming-visual-board.html` içindeki Q1–Q4'tedir. Kararlar kesinleşmiştir ve uygulama kuralları burada yazılıdır; bu bölümle çelişen eski yazımlarda her zaman bu bölüm esas alınır.

### Paket Adları ve Dizinler: Alan Öncelikli

- **Arka uç** (Q1=1, Q2=1): Yeni kodlar yalnızca `com.smartdock.<alan>.<katman>` içine yazılır.
  - Alanlar: `profile` / `analytics` / `aibilling` / `filesecurity` / `assistant` / `shared`
  - Katmanlar: `controller` / `service` / `mapper` / `domain/bo` / `domain/vo` / `config` / `query` / `protocol` / `engine` / `tools` / `support`
  - **Yeni katman öncelikli paket açmak yasaktır**: `com.smartdock.controller.*`, `com.smartdock.service.*`, `com.smartdock.mapper.*` ve `com.smartdock.domain.*`, ai-billing / file-security modüllerinin geçmişteki biçimleridir ve **dondurulmuştur**—içlerine yeni dosya eklenmez, başka alanlar buraya taşınmaz.
- **İki kök paketin yalıtımı** (Q2=1): `org.dromara.*` temel altyapı ve asistan ana hattıdır; **eskiler taşınmaz, yalnızca gerekli yerlerde değiştirilir**; yeni alan kodları `com.smartdock.*` içine girer. Sırf "tekdüzelik" uğruna 600 dosyalık büyük bir taşıma yapmayın.
- **Önyüz**: `views/<alan>/<sayfa>.vue`, `api/<alan>/<kaynak>.ts`; sayfalar arası yeniden kullanılan bileşenler `components/` içine girer, alana özgü bileşenler kendi alan dizininde kalır.

### Giriş / Çıkış Parametresi Sonekleri: Dörtlü Set

(Q3=1) `*Bo` giriş (API giriş parametresi), `*Vo` çıkış (API çıkış parametresi), `*DTO` modüller arası aktarım, `*Query` sorgu koşulları.
Artık yeni `*Request` / `*Response` / `*Command` eklenmez; mevcut dosya adlarına dokunulmaz (yeniden adlandırmanın getirisi sıfır, maliyeti ise tüm import'ların kırmızıya dönmesidir).

### Token'lar: Altı Yazı Boyutu Kademesi, Dört Köşe Yuvarlaklığı Kademesi — Bu Kez Testlerle Yakalanacak

(Q4=1) Kurallar üç dosyada yer alır ve üçü de zorunludur:

- Tanımlar: `frontend/src/assets/styles/dcs-tokens.scss` (yazı boyutları 12/13/14/15/20/26; köşe yuvarlaklıkları 2/4/8/12, kapsül 999px)
- **Kapı kontrolü**: `frontend/src/assets/styles/tokens.test.ts` — `src/**/*.vue` içindeki `<style>` ve `*.scss` bildirimlerini tarar; kademe dışı **sabit (literal) px** yakaladığında başarısız olur ve `dosya:satır` raporlar (`var(--dcs-*)` token yazımına izin verilir)
- Mevcut kod muafiyetleri: `frontend/src/assets/styles/tokens-baseline.json`, **yalnızca azalır, artmaz**—bir yer düzeltildiğinde ilgili satır silinir (artık satırlar ikinci test senaryosu tarafından yakalanır); **yeni kodların buraya eklenmesi yasaktır**

### Görsel Uygulama Kapsamı (Q6=1)

Bu turda yalnızca **üç bağımsız çalışma alanı sayfası** (`/agent`, `/agent/settings`, `/agent/automation`) ile Ayarlar sayfasının Bellek bölümüne dokunulur; `/ai/*` iş kabuğu kapsam dışıdır (marka logosu ve genel ana renk dışında görsel olarak hiçbir şeye dokunulmaz).

### Araç / Beceri / MCP Yetkileri (Q12=1)

"API + Rol + Kiracı" olmak üzere üç katmanda kalınır, **kişi bazlı açma/kapama anahtarı yapılmaz**: API katmanında `@SaCheckPermission`, çalışma zamanı katmanında üç kademeli `ToolIdentity` + kiracı `tool_gate` (3 yürütme noktası: `AssistantSkillGateMiddleware` / `AssistantSkillUsageMiddleware` / `AssistantMcpController`). Yetenekleri kısıtlamak gerektiğinde rolü veya kiracı şalterini değiştirin, bireylere özel ayrıcalık kapısı açmayın.

## Son Hatırlatmalar

- Daha zayıf bir modele geçildiğinde, katı kısıtlar halihazırda kontrol listesi / numaralı liste biçiminde olduğundan kolayca gözden kaçmaz
- Kullanıcı tercihleri / proje hafızası ZCode bellek dizinine yazılır (feedback ve project türleri)
- Büyük kararlar yalnızca konuşmada bırakılmaz, aynı zamanda commit mesajlarına da yansıtılır
- **Üç Temel Yargı** (2026-11-10, Meituan Teknik Ekibi'nin *"Dağıtık Depolamada AI Coding Pratikleri ve Sınırları"* yazısından alıntı): AI darboğazı "yazmaktan" "doğrulamaya" taşır; AI hatalarının çoğu kodun içinde değil, kodun dışındadır (operasyon süreçleri, tasarım kararları, ekip sözleşmeleri); akıcılık kanıt değildir, tutarlılık doğruluk değildir, yeşile dönmek çözüm değildir—son ikisi §5 kuralları olarak kalıcı hale getirilmiştir.
