[中文](frontend-architecture.md) | [English](frontend-architecture.en.md) | **Türkçe**

# SmartDock Frontend Mimarisi Detaylı Rehberi: Katmanlar, Veri Akışı ve AI Asistanı

> **Bu doküman hangi sorunu çözer**: `frontend/src` içindeki her dizinin ne işe yaradığını, bir sayfa açıldığında yönlendirme (routing) ve yetkilerin nasıl çalıştığını, bir isteğin sayfadan backend'e nasıl ulaştığını ve AI Asistanı sohbet penceresinin "bir mesaj göndermekten" "yanıtı karakter karakter yazdırmaya" kadar hangi bileşenlerden ve durumlardan geçtiğini anlamanızı sağlar.
>
> **Temel alınan durum**: 2026-12-14 tarihli mevcut çalışma ağacı. Ölçek: 212 adet `.vue`, 359 adet `.ts`, 121 sayfa dosyası, 91 API dosyası, 122 test dosyası.
>
> **Web sürümü**: Aynı içeriğin geliştirici el kitabı biçimi (17 akış şeması + kontrol listeleri + sorun giderme ağaçları) için bkz. [frontend-dev-manual.html](frontend-dev-manual.tr.html).
>
> **Nasıl okunmalı**: "Başlatma — dizinler — sayfalar" genel resmini oluşturmak için önce 0, 2 ve 3. bölümlere bakın; belirli bir sayfanın backend'i nasıl çağırdığını öğrenmek için 7. bölüme bakın; yalnızca AI Asistanı'nı anlamak istiyorsanız (bu belgenin en kapsamlı kısmı) 8. bölüme geçin; "neden yetki yok / veri gelmiyor" sorunlarını gidermek için 4 ve 5. bölümlere bakın.

---

## 0. Bir Dakikada Genel Bakış

Üç cümleyle:

1. **Teknoloji yığını**: Vue 3.5 + Vite 7 + Element Plus 2.13 + Pinia 3 + TypeScript; Node ≥ 20.19; geliştirme portu sabit **5188**, backend portu sabit **8090**.
2. **Rotalar sabit kodlanmamıştır**: Giriş yaptıktan sonra önce `GET /system/menu/getRouters` ile backend'deki `sys_menu` tarafından üretilen menü ağacı alınır, frontend tarafında `filterAsyncRouter` bileşen dizgelerini gerçek bileşenlere dönüştürür ve ardından `router.addRoute` ile dinamik olarak bağlanır. `v-hasPermi` yalnızca düğme düzeyinde görünürlüğü yönetir.
3. **AI Asistanı bir "tekil durum makinesi + üç barındırıcı (host)" yapısıdır**: `useAssistant` uygulama genelinde yalnızca tek bir örnek oluşturur; yüzen düğme çekmecesi, `/agent` çalışma alanı ve oturum yönetimi sayfası bu örneği paylaşır; sohbetler `aguiClient.ts` içindeki `fetch + ReadableStream` üzerinden ilerler (bildirim gönderimi için kullanılan `utils/sse.ts` üzerinden değil).

Genel görünüm şeması:

```mermaid
flowchart TB
  subgraph BOOT["Başlatma"]
    M["main.ts<br/>Stiller / Eklentiler / Yönergeler / Yönlendirici"]
    A["App.vue<br/>el-config-provider + router-view"]
    P["permission.ts<br/>Genel yönlendirme koruyucusu"]
  end
  subgraph SHELL["Kabuk"]
    L["layout/index.vue<br/>Kenar çubuğu / Üst çubuk / Ana alan / Ayarlar"]
    S["Sidebar + Navbar + AppMain"]
  end
  subgraph PAGES["Sayfalar"]
    MISSION["views/smartdock/*<br/>Profil / Analiz / Görev / Faturalandırma / Risk..."]
    AGENT["views/smartdock/agent<br/>Ajan çalışma alanı"]
    ADMIN["views/smartdock/assistant<br/>Oturum / Bellek / Operasyon konsolu"]
  end
  subgraph DATA["Veri ve İletişim"]
    API["api/smartdock/**<br/>Sözleşme katmanı"]
    REQ["utils/request.ts<br/>Axios yakalayıcıları"]
    AGUI["api/smartdock/assistant/aguiClient.ts<br/>AGUI SSE"]
    STORE["store/modules/*<br/>Pinia"]
  end
  B["Backend 8090"]
  M --> A --> P --> L --> S
  S --> MISSION
  S --> AGENT
  S --> ADMIN
  MISSION --> API
  AGENT --> AGUI
  ADMIN --> API
  API --> REQ
  REQ --> B
  AGUI --> B
  MISSION --> STORE
```

---

## 1. Terimler Sözlüğü (Önce Göz Atın)

| Terim | Yalın Açıklama |
|---|---|
| **SPA** | Tek Sayfalı Uygulama (Single-Page Application): tüm sitede yalnızca tek bir `index.html` bulunur; sayfa geçişleri tam sayfa yenilenmeden frontend yönlendirmesiyle yapılır. |
| **Yönlendirici (router)** | "Hangi URL hangi bileşeni gösterir" eşleme tablosu. |
| **Yönlendirme koruyucusu (guard)** | Her sayfa geçişinden önce çalışan kontrol fonksiyonu; bu depoda oturum doğrulama, kullanıcı bilgilerini çekme ve dinamik rotaları bağlama için kullanılır. |
| **Dinamik rotalar** | Frontend koduna sabit yazılmayan, giriş sonrasında backend menü arayüzünden alınıp dinamik olarak eklenen rotalar. |
| **Pinia** | Vue'nun genel durum (state) deposu; bir `store`, paylaşılan veri kümesi + bu veriyi değiştiren metotlardan oluşur. |
| **composable** | Durum ve mantığı bir arada paketleyen, `useXxx()` biçiminde yeniden kullanılabilir bileşim fonksiyonu. |
| **v-hasPermi** | Özel yönerge (directive): mevcut kullanıcı belirli bir yetki dizgesine sahip olmadığında ilgili öğeyi DOM'dan kaldırır. |
| **Sözleşme katmanı** | `api/**` dizini: her backend uç noktası bir frontend fonksiyonuna karşılık gelir; sayfalar doğrudan URL yazmak yerine yalnızca fonksiyon çağırır. |
| **AGUI** | Ajan (agent) ↔ frontend olay protokolü; frontend olay türüne göre (metin/araç/plan/onay kartı) arayüzü işler. |
| **SSE** | Sunucunun tarayıcıya tek yönlü ve sürekli veri ittiği kanal; sohbet yanıtlarının akışlı (streaming) iletiminde kullanılır. |
| **HITL** | Human-In-The-Loop: devam edebilmek için kullanıcının "Onayla/İptal" seçmesini gerektiren akış. |
| **Tekil örnek (singleton)** | Uygulama genelinde yalnızca tek bir örneği oluşturulan yapı; asistan durumu tekil olmalıdır, aksi halde iki farklı barındırıcı (host) birbirinden kopuk çalışır. |
| **Teleport** | Vue'nun bir bileşeni DOM'un başka bir noktasına işleme yeteneği; açılır katmanlarda sıkça kullanılır. |
| **Daktilo efekti** | Yanıtın karakter karakter belirdiği görsel efekt; bu depoda her karakterde yeniden işleme (re-render) yapmak yerine tamponlama + zamanlı dilimleme ile gerçekleştirilir. |

---

## 2. Başlatma Zinciri: `index.html` Dosyasından İlk Sayfaya

```mermaid
sequenceDiagram
  autonumber
  participant H as index.html
  participant M as main.ts
  participant R as router
  participant G as permission.ts
  participant U as userStore
  participant P as permissionStore
  participant B as Backend

  H->>M: Giriş betiğini yükle
  M->>M: Genel CSS / UnoCSS / Element Plus koyu tema değişkenleri
  M->>M: applyInitialSkin() (önce görünümü belirle, ilk kare sıçramasını önle)
  M->>M: createApp(App) + Pinia + Router + i18n + VXETable
  M->>M: Genel eklentileri kaydet ($tab/$modal/$cache/$download/$auth...)
  M->>M: Yönergeleri kaydet (copyText/hasPermi/hasRoles)
  M->>G: import './permission' (yan etkiyle koruyucu kaydı)
  M->>R: app.use(router) + mount('#app')
  R->>G: beforeEach(to)
  alt Token var ve roles boş
    G->>U: getInfo()
    U->>B: GET /system/user/getInfo
    G->>U: restoreDynamicTenant(userId, tenantId)
    G->>P: generateRoutes()
    P->>B: GET /system/menu/getRouters
    P->>P: filterAsyncRouter → bileşen eşleme
    G->>R: router.addRoute(her biri)
    G->>R: Mevcut gezinmeyi replace ile yeniden oynat
  else Token var ve roles hazır
    G->>R: Doğrudan izin ver (404 genel eşleşme → /403)
  else Token yok
    G->>R: Beyaz listedekilere izin ver, aksi halde /login?redirect=...
  end
```

### 2.1 `main.ts` İçindeki 12 Adım

Dosya: `frontend/src/main.ts`

| Sıra | Ne Yapar | Neden |
|---:|---|---|
| 1 | `virtual:uno.css`, Element Plus koyu tema değişkenleri ve `@/assets/styles/index.scss` içe aktarılır | Genel stil altyapısı |
| 2 | `applyInitialSkin()` | İlk karenin önce T1 (varsayılan tema, diğeri T7; bkz. §10 theme-framed.scss) ile çizilip ardından tema sıçraması yapmasını önlemek için `createApp` öncesinde `html[data-skin]` değerini belirler |
| 3 | `App.vue`, `store` ve `router` içe aktarılır | Uygulama girişi |
| 4 | `./directive` yönergeleri kaydedilir | `copyText`/`hasPermi`/`hasRoles` |
| 5 | `./plugins/index` genel eklentileri kaydedilir | `$tab`/`$modal`/`$cache`/`$download`/`$auth`/`useDict`/`getConfigKey`/`parseTime`/`handleTree`/`animate` |
| 6 | highlight.js ve Vue eklentisi içe aktarılır | Asistan yanıtlarındaki kod renklendirmesi |
| 7 | SVG ikonları kaydedilir | `virtual:svg-icons-register` + Element ikonları |
| 8 | `import './permission'` | Yan etki (side-effect) olarak `beforeEach`/`afterEach` kaydını yapar |
| 9 | i18n | `@/lang/index` |
| 10 | VXETable yapılandırması | `zIndex = 999999` |
| 11 | Element Plus varsayılanları | `ElDialog.props.closeOnClickModal.default = false` |
| 12 | `app.mount('#app')` | Bağlama (mount) |

### 2.2 `App.vue` İçinde Kritik Bir Ayrıntı

`App.vue` dosyasındaki `setup` üst düzeyinde `applyThemeMode(settingsStore.dark)` **senkron** olarak çağrılır; `onMounted` içine konulmamalıdır. Nedeni: alt bileşenlerdeki `useChartTokens()`, bağlanma (mount) sırasında `:root` varsayılan renklerini önbelleğe alır; tema bir adım geç uygulanırsa grafikler yenileme sonrasında temayla birlikte değişmez. Bu, "sadece bir sıralama meselesi gibi görünen ama gerçekte görsel hataya yol açan" bir ayrıntıdır.

---

## 3. Dizin Hiyerarşisi: Hangi Klasörde Ne Var

### 3.1 `src` Birinci Seviye Dizinleri

| Dizin | İçerik | Tipik Dosyalar |
|---|---|---|
| `api` | Alana (domain) göre ayrılmış backend arayüz modülleri; `api/smartdock` iş mantığı, `api/system`/`api/monitor` ise RuoYi altyapısıdır | `api/smartdock/assistant/index.ts`, `api/smartdock/core/profile.ts` |
| `assets` | İkonlar, görseller, Logo, 401/404 görselleri, genel stiller ve tasarım belirteçleri (design tokens) | `assets/styles/dcs-tokens.scss` |
| `components` | Paylaşılan/genel bileşenler; `Assistant` tüm AI Asistanı bileşen paketini barındırır | `components/Assistant/*` |
| `composables` | Bileşenler arası yeniden kullanılan bileşim fonksiyonları (composables) | `tenantMirror.ts`, `useWorkspace.ts` |
| `directive` | Genel yönergeler (directives) | `permission/index.ts` (`hasPermi`) |
| `enums` | Dil / menü türü / gezinme türü / yanıt kodu sabit listeleri (enum) | `enums/*` |
| `hooks` | Genel amaçlı hook'lar | `useDialog.ts` |
| `lang` | vue-i18n başlatma ve Çince/İngilizce sözlükler | `lang/index.ts` |
| `layout` | Uygulama kabuğu (shell): kenar çubuğu, üst çubuk, ana alan, ayarlar çekmecesi, bildirimler, kullanıcı menüsü | `layout/index.vue` |
| `plugins` | Genel özellikler/eklentiler: modal, tab, download, cache, auth, svgicon | `plugins/*` |
| `router` | Sabit rotalar, dinamik rota dizileri, Router örneği | `router/index.ts` |
| `store` | Pinia kök örneği ve modülleri | `store/modules/*` |
| `types` | Genel / otomatik içe aktarma / Axios / ortam değişkenleri / rota tip bildirimleri | `types/global.d.ts` |
| `utils` | `request`, `auth`, `crypto`, SSE, WebSocket, tema, sözlük, yetkiler, biçimlendirme, hatalar, i18n | `utils/request.ts` |
| `views` | Sayfalar: RuoYi sistem/izleme, giriş/kayıt/sözleşmeler/hata/yönlendirme, smartdock iş sayfaları | `views/smartdock/*` |

### 3.2 `views/smartdock/*` Sayfa Aileleri

| Sayfa Ailesi | İşlevi |
|---|---|
| `agent` | Ajan çalışma alanı (`index.vue`), çalışma alanı ayarları (`settings.vue`, beş kişisel öğe + altı ajan öğesi), Uzman Merkezi ve Uzmanlarım (`experts/`: Uzman Merkezi, Uzmanlarım, yeni oluşturma / düzenleme formu, inceleme paneli, detay penceresi, uzman kartı; giriş kutusundaki "Uzman ▾" seçicisi ve avatar etiketi paylaşılan `components/Assistant/ExpertPicker.vue` / `ExpertChip.vue` bileşenleridir, API sarmalayıcısı `api/smartdock/assistant/expert.ts`), otomasyon (`automation/`), iş modülleri (`modules/`), bağımsız dağıtım biçimi sayfası (`deployment/`), eklenti mağazası (`market/`), onay bekleyenler gelen kutusu (`reviewInbox/`), MCP (`mcp/`), derin bağlantı yardımcıları (`bridge.ts`/`prefill.ts`; uzman sayfasındaki "Çağır" eylemi `bridge.ts` içindeki `pendingExpert` aracılığıyla çalışma alanında yeni göreve taşınır) |
| `assistant` | AI Asistanı yönetim alanı: `admin` operasyon konsolu, `audit` eylem denetimi, `memory` bellek yönetimi, `session` oturumlar sayfası, `caps` yetenek merkezi sayfası (eski yönetim menüsü 12063'ün `/ai/assistant-caps` rotası, altı bölüm; çalışma alanı ayar kabuğu içindeki Beceriler / Araçlar / MCP `/agent/settings?s=…` altındadır, Alt Ajanlar / Davranış da Araçlar ile birlikte altı öğeye dahildir; Otomasyon `/agent/automation` altındadır, eski `/agent/caps?s=skills\|tools\|mcp` ayar kabuğuna yönlendirilir) |
| `profile` | Kullanıcı profilleme: ana sayfa, detay, analiz, RFM, segmentasyon, stüdyo, uyumluluk, operasyon, inceleme |
| `mission` / `todo` / `audit` / `notice` / `dashboard` | Veri toplama demosu: görevler, yapılacaklar, inceleme, bildirimler, istatistikler |
| `risk` | Risk kontrolü: gösterge paneli, olaylar, kurallar, beyaz liste, müdahale, içerik yapılandırması, hassas kelimeler, doğrulama kodu penceresi |
| `fileReview` | Dosya inceleme merkezi: liste, onay bekleyenler, onaylanan/reddedilen, yapılandırma, güvenlik taraması istatistikleri/günlükleri |
| `account-billing` / `tenant-wallet` / `tenant-wallet-ledger` / `wallet-payment-order` | Hesap ve faturalandırma; eski üç sayfa `account-billing` adresine yönlendirilmiştir, dosyalar ise korunmaktadır |
| `ai-config` / `ai-credit` / `ai-usage` / `ai-doc-domain` | Model yapılandırması, kota paketleri, kullanım, doküman alan adları |
| `feedback` / `announcement` / `changelog` | Geri bildirim, duyurular, değişiklik günlüğü |
| `service-charge-rule` | Hizmet bedeli kuralları |
| `support` | Yalnızca paylaşılan `SupportPageHead.vue` içerir, bağımsız sayfası yoktur |
| `utils` | `safeLoad.ts`, görünür hata uyarılı asenkron yükleme yardımcısı |

### 3.3 `api/smartdock/*` ile Backend Eşleşmesi

| Frontend Modülü | Ana Uç Noktalar | Backend Controller |
|---|---|---|
| `api/smartdock/core/task.ts` | `/task/*`, `/mission/stats/overview` | `TaskController`, `StatsController` |
| `api/smartdock/core/submission.ts` | `/submission/*`, `/audit/*` | `SubmissionController`, `AuditController` |
| `api/smartdock/core/notice.ts` | `/notice/*` | `NoticeController` |
| `api/smartdock/core/analytics.ts` | `/analytics/*`, `/analytics/replay/*`, `/analytics/health` | `AnalyticsController`, `AnalyticsReplayController`, `AnalyticsHealthController` |
| `api/smartdock/core/profile.ts` | `/profile/*` | 15 adet profile Controller (bkz. backend dokümanı Ek A.1) |
| `api/smartdock/assistant/*` | `/assistant/**`, `/agui/run/smartdock-assistant` | 37 adet assistant Controller + AGUI çalışma zamanı |
| `api/smartdock/ai/*` | `/ai-config`, `/ai-price`, `/ai-model-price`, `/ai-usage`, `/ai/capability` | `AiConfigController` dahil 5 adet |
| `api/smartdock/risk/*` | `/risk/*`, `/captcha/*` | 8 adet risk Controller |
| `api/smartdock/fileReview/*` | `/fileReview/*` | `FileReviewController` |
| `api/mission/feedback/*` | `/mission/feedback/*` | `FeedbackController` |
| `api/smartdock/announcement/*` | `/announcement/*` | `SysNoticePortalController` |
| `api/smartdock/changelog/*` | `/changelog/*` | `ChangelogController` |
| `api/smartdock/market/*` | `/smartdock/market/*` | `ExtensionMarketController` |
| `api/smartdock/module/*` | `/smartdock/module/*` | `ModuleController` |
| `api/smartdock/deployment/*` | `/smartdock/deployment` | `DeploymentController` |
| `api/system/auth/bootstrap.ts` | `/auth/bootstrap`, `/auth/bootstrap/status` | `BootstrapController` |
| `api/smartdock/account-billing/*` | `/tenant-wallet/summary` + eski üç grubun re-export yapısı | `TenantWalletController` vb. |

`api/smartdock/core/`, smartdock mikro çekirdeğinin "sözleşme katmanı"dır: backend uç noktalarıyla bire bir eşleşir; sayfalar doğrudan URL birleştirmek yerine yalnızca iş veri yapılarını tüketir. İçindeki `r<T>()`, `R<T>.data` değerini alır; `table<T>()` ise tam `TableDataInfo<T>` yapısını döndürür.

---

## 4. Yönlendirme (Routing) ve Yetkiler

### 4.1 İki Tür Rota

| Tür | Kaynak | Örnekler |
|---|---|---|
| Sabit rotalar | `router/index.ts` içindeki `constantRoutes` | `/login`, `/register`, `/401`, `/403`, `/index`, `/user/profile` |
| Dinamik rotalar | Giriş sonrası `GET /system/menu/getRouters` tarafından döndürülen menü ağacı | Kenar çubuğundaki tüm iş sayfaları |

Önemli birkaç sabit rota:

| Rota | Açıklama |
|---|---|
| `/agent` | Ajan çalışma alanı, `views/smartdock/agent/index.vue`, `hidden: true`, **iş Layout kabuğuna sarılmaz** (bağımsız tam ekran) |
| `/agent/modules` / `/agent/market` / `/agent/review-inbox` | Çalışma alanı ana bölge alt rotaları (`hidden: true`); eklenti mağazasına sol sütundan girilir, dağıtım biçimi sayfası `/agent/deployment` bağımsız alt rota olarak kalır, iş modülleri girişi kurumsal yönetim panelindedir, onay bekleyenler gelen kutusu yalnızca derin bağlantı olarak korunur; kurumsal yönetim panelindeki "Sistem Ayarları", `SettingsGateway` üzerinden `/agent/deployment` adresine aktarılır; eski `/agent/caps?s=skills\|tools\|mcp`, `/agent/settings?s=<bölüm>` adresine yönlendirilir (eksik/bilinmeyen değerler engellenmez), `s=automation` ise `/agent/automation` adresine yönlendirilir (`router/settingsRedirects.ts`) |
| `/agent/settings` | Çalışma alanı ayarları, üst düzey tam ekran rota |
| `/agent/experts` | Uzman Merkezi (Uzman Merkezi / Uzmanlarım adlı iki sekme, oluşturma ve düzenleme, inceleme, detay penceresi), `views/smartdock/agent/experts/index.vue`, `hidden: true`, çalışma alanı ana bölge alt rotası; giriş noktası sol sütunun ilk satırındaki "Uzmanlar" öğesidir (`agentNav.ts` içindeki `canSeeExperts`: `smartdock:assistant:use` varsa gösterilir); normal üyeler yalnızca paylaşılan uzmanları görür, yeni oluşturma / toplu işlem / durum filtresi / "Uzmanlarım" gösterilmez |
| `/bootstrap` | İlk çalıştırmada owner oluşturma, oturum açmadan erişilebilir; veritabanı boşken ve henüz hesap yokken giriş sayfası tarafından buraya yönlendirilir |
| Kök yol | Sabit `redirect` tanımlanmaz; yönlendirme koruyucusu `landingPath` değerine göre `/agent` veya kurumsal yönetim paneli `/index` rotasına düşürür |
| `/mission/detail/:id` | Görev detayı, `hidden: true` |
| `/insight/profile-detail/:source/:subjectId` | Profil detayı, `hidden: true` |
| `/review-task` | İnceleme öğesi, `hidden: true` |
| Çoklu legacy redirect | `/profile` → `/insight/profile`, `/tenant/tenant-wallet*` → `/tenant/account-billing?tab=...` |

> Not: Statik gizli rotalarda `permissions` alanı tanımlanmış olsa da `permission.ts` içindeki genel koruyucu (guard) **bunu tüketmez**. Gerçek erişim kontrolü, sayfa içi öz denetime + backend arayüz yetkilerine dayanır. Bu bir hata değerlendirmesi değil, kodun mevcut durumunun tespitidir.
>
> Platform yönelimi (2026-12-14): Dinamik rotalar üretilmeden önce backend, mevcut kiracıda (tenant) kapatılmış iş modüllerinin menülerini ayıklar; kullanıcının elinde eski bir adres kalmışsa koruyucu, yol önekine göre ilgili modülü tanır ve kullanıcıyı `/403?module=...` üzerindeki "Özellik Etkin Değil" açıklama sayfasına düşürür.

### 4.2 Genel Yönlendirme Koruyucusu Akışı

Dosya: `frontend/src/permission.ts`

```mermaid
flowchart TB
  A["Herhangi bir rotaya eriş"] --> B{"Token var mı?"}
  B -- Hayır --> C{"Beyaz listede mi?"}
  C -- Evet --> Z["İzin ver"]
  C -- Hayır --> D["/login?redirect=mevcutAdres adresine git"]
  B -- Evet --> E{"/login adresine mi gidiliyor?"}
  E -- Evet --> F["/ adresine yönlendir"]
  E -- Hayır --> G{"userStore.roles boş mu?"}
  G -- Hayır --> H{"Son eşleşme 404 genel eşleşme mi?"}
  H -- Evet --> I["/403 rotasına yönlendir"]
  H -- Hayır --> Z
  G -- Evet --> J["userStore.getInfo()"]
  J -- Başarısız --> K["logout + uyarı + / adresine dön"]
  J -- Başarılı --> L["restoreDynamicTenant(userId, tenantId)"]
  L --> M["permissionStore.generateRoutes()"]
  M --> N["Her biri için router.addRoute(route)"]
  N --> O["sessionStorage üzerindeki giriş yönlendirme sahipliğini tüket"]
  O --> P["Mevcut gezinmeyi replace ile yeniden oynat"]
  P --> Z
```

Beyaz liste: `/login`, `/register`, `/social-callback`, `/register*`, `/agreement*`.

Üç kritik nokta:

1. **Önce dinamik kiracıyı (tenant) geri yükle, sonra rotaları bağla**: Aksi halde kabuk B kurumunu gösterirken ilk ekran verileri hâlâ A kurumuna ait kalır. `restoreDynamicTenant`, `composables/tenantMirror.ts` içindedir.
2. **404'lerin tamamı `/403` rotasına yönlendirilir**: Frontend, "sistemde var ama kullanıcının yetkisi yok" ile "gerçekten mevcut değil" durumlarını ayırt edemediğinden tümünü yetkisiz erişim olarak ele alır.
3. **`isRelogin` tekrarlı açılır pencereleri önler**: 401 durumunda yeniden giriş penceresi yalnızca bir kez gösterilir; `login-redirect-owner` yönlendirme sahipliğini kaydederek hesap değiştirildiğinde önceki hesabın yetkili olduğu sayfaya atlanmasını engeller.

### 4.3 Dinamik Menü: `sys_menu` Nasıl Kenar Çubuğuna Dönüşür

```mermaid
sequenceDiagram
  participant DB as sys_menu
  participant B as SysMenuServiceImpl
  participant API as GET /system/menu/getRouters
  participant P as permissionStore
  participant R as router
  participant UI as Kenar çubuğu / Üst çubuk
  DB->>B: Menü satırları (dizin / menü / düğme)
  B->>B: selectMenuTreeByUserId (süper yönetici için tümü, normal kullanıcı için rol + paket)
  B->>B: buildMenus → RouterVo (path/component/meta/children)
  B->>API: Ağacı döndür
  API->>P: generateRoutes()
  P->>P: filterAsyncRouter: component dizgesi → gerçek bileşen
  P->>P: Üç rota kümesi (sidebar/topbar/default) + tekilleştirme kontrolü
  P->>R: permission.ts her biri için addRoute çağırır
  R->>UI: sidebarRouters / topbarRouters işlenir
```

`filterAsyncRouter` bileşen eşleme kuralları:

| Backend `component` | Frontend Bileşeni |
|---|---|
| `Layout` | `layout/index.vue` |
| `ParentView` | Boş kabuk üst görünüm |
| `InnerLink` | iframe iç bağlantısı |
| Diğer dizgeler | `import.meta.glob('../../views/**/*.vue')` ile eşleştirilir, `createCustomNameComponent` ile sarmalanır |

### 4.4 `v-hasPermi` Gerçekte Nasıl Çalışır

Dosya: `frontend/src/directive/permission/index.ts`

```ts
mounted(el, binding) {
  const { permissions } = useUserStore();
  const has = permissions.some(p => p === '*:*:*' || binding.value.includes(p));
  if (!has) el.parentNode?.removeChild(el);   // display:none değil
}
```

Bilinmesi gereken iki nokta:

- **Yalnızca `mounted` aşamasında çalışır**, reaktif değildir; yetkiler sonradan değişirse silinmiş DOM öğeleri kendiliğinden geri gelmez (genellikle yeniden giriş/yenileme ile düzelir).
- **Yetki yoksa öğeyi gizlemez, doğrudan kaldırır**. Bu nedenle "yer tutsun ama tıklanamasın" etkileşimleri için kullanılamaz; bu tür senaryolarda `v-if` + `checkPermi()` kullanın.

Ayrıca mantıksal kontroller için `utils/permission.ts` içindeki `checkPermi()` / `checkRole()` kullanılabilir; `plugins/auth.ts` ise `hasPermi/hasPermiOr/hasPermiAnd` sağlar.

---

## 5. İstek Katmanı: Sayfalar Backend ile Nasıl Konuşur

### 5.1 Standart Bir İstek

```mermaid
sequenceDiagram
  autonumber
  participant P as Sayfa
  participant A as api/smartdock/** fonksiyonu
  participant R as utils/request.ts
  participant V as Vite proxy /dev-api
  participant C as Spring Controller
  participant DB as PostgreSQL

  P->>A: İş fonksiyonunu çağır (örn. pageTasks(params))
  A->>R: service({ url, method, params/data })
  R->>R: İstek yakalayıcısı: Content-Language / token / clientid / mükerrer koruma / şifreleme
  R->>V: baseURL = /dev-api
  V->>C: 8090 portuna yönlendir
  C->>DB: Service/Mapper
  DB-->>C: Satırlar
  C-->>R: R<T> veya TableDataInfo
  R->>R: Yanıt yakalayıcısı: şifre çözme / 401 / 500 / 601 / diğer
  R-->>A: Tüm yanıt gövdesini döndür (data alanını otomatik açmaz)
  A-->>P: r<T>() data alır / table<T>() tam sayfalı yanıtı döndürür
```

### 5.2 Axios Örneği ve Yakalayıcılar (Interceptors)

Dosya: `frontend/src/utils/request.ts` (258 satır)

| Öğe | Değer / Davranış |
|---|---|
| `baseURL` | `import.meta.env.VITE_APP_BASE_API`, geliştirme ortamında `/dev-api` |
| `timeout` | 50000ms |
| Varsayılan `Content-Type` | `application/json;charset=utf-8` |
| Varsayılan `clientid` | `VITE_APP_CLIENT_ID` |
| Token depolama | `utils/auth.ts`, anahtar `Admin-Token`, localStorage |
| İstek başlıkları | `Authorization: Bearer <token>`, `clientid`, `Content-Language` |
| Mükerrer gönderim koruması | 500ms içinde aynı URL ve aynı data ile POST/PUT → "Veri işleniyor, lütfen tekrar göndermeyin" hatasıyla reject |
| Şifreleme | `VITE_APP_ENCRYPT=true` etkin ve istek başlığında `isEncrypt=true` varsa: body AES ile şifrelenir, AES key RSA ile şifrelenip `encrypt-key` içine konur |
| FormData | Tarayıcının kendi boundary değerini eklemesi için `Content-Type` silinir |

**Yanıt yakalayıcısının (response interceptor) dalları**:

| Durum | Davranış |
|---|---|
| `blob`/`arraybuffer` | Doğrudan döndürülür; yanıt bir JSON hata gövdesiyse ayrıştırılıp reject edilir (hata JSON'ının dosya olarak indirilmesini önler) |
| `code === 401` | silent değilse: yeniden giriş onay kutusu → logout → redirect sahipliğini kaydet → giriş sayfasına git; silent ise: doğrudan reject |
| `code === 500` | silent değilse error mesajı göster; `BusinessError` ile reject |
| `code === 601` (WARN) | silent değilse warning mesajı göster; reject |
| Diğer 200 dışı kodlar | 4601 (doğrulama kodu sınaması) bildirim göstermez; diğerlerinde silent değilse `ElNotification.error` kullanılır; reject |
| 200 | `Promise.resolve(res.data)`, **tüm yanıt gövdesini döndürür** |

**Sayfalarda neden her yerde `res.data` var**: Yakalayıcı, yanıtı kasıtlı olarak `data` alanına göre açmaz; kararı çağıran tarafa bırakmak için `R<T>` zarfını korur. `api/smartdock/core` içindeki `r<T>()` ve `table<T>()` bu iki farklı paket açma yaklaşımıdır.

### 5.3 İndirme ve Yükleme

| Senaryo | Yaklaşım |
|---|---|
| İndirme | `download(url, params, fileName)`: POST + `application/x-www-form-urlencoded` + `responseType: 'blob'`; `blobValidate` yanıtın dosya olup olmadığını kontrol eder, değilse hata JSON'ını ayrıştırır |
| Standart yükleme | `FileUpload`/`ImageUpload` içinde `<el-upload :action="baseUrl + '/resource/oss/upload'">` + `globalHeaders()` kullanılır |
| Asistan ekleri | `Composer.vue` doğrudan `fetch(VITE_APP_BASE_API + '/resource/oss/upload', { headers: globalHeaders(), body: FormData })` kullanır, başarılı olduğunda `registerAssistantAttachment` çağrılır |
| OSS indirme | `plugins/download.ts` içindeki `$download.oss(ossId)` / `$download.zip(url, name)` |

### 5.4 Kiracı (Tenant): İstek Başlıklarında Değildir

`request.ts` **kiracı istek başlığı eklemez**. Dinamik kiracı **sunucu tarafı durumudur**:

- Değiştirme: `/system/tenant/dynamic/{tenantId}`
- Temizleme: `/system/tenant/dynamic/clear`
- Yerel yansıma (mirror): `dynamic-tenant:<userId>` (`composables/tenantMirror.ts`)
- Sayfa yenilendikten sonra `restoreDynamicTenant(userId, tenantId)` yerel yansımayı sunucuya yeniden iletir ve ardından rotaya geçiş izni verir

Bu, "sayfa yenilendiğinde seçili kurumun neden kaybolmadığını" açıklayan mekanizmadır.

### 5.5 `utils/sse.ts` ve AGUI İki Ayrı Kanaldır

| Dosya | Amaç | İletim | Temel Davranışlar |
|---|---|---|---|
| `utils/sse.ts` | **Bildirim gönderimi** (sohbet değil) | `EventSource` / `useEventSource` | URL içinde `Authorization` + `clientid` taşınır; `{event,data}` ayrıştırılır; `DCS_NOTIFY` ile tekilleştirildikten sonra notice store içine eklenir; 5 sn arayla 5 kez otomatik yeniden bağlanır |
| `api/smartdock/assistant/aguiClient.ts` | **AI sohbeti** | `fetch` POST + özel yazılmış SSE çerçeve ayrıştırıcısı | `POST /agui/run/smartdock-assistant`; `Accept: text/event-stream`; `X-Thread-Id`; üstel geri çekilmeli yeniden deneme (her denemede bekleme süresi ikiye katlanır); 600 sn takılma bekçisi (watchdog); `attach()` ile kaldığı yerden izlemeye devam etme |

Bağlanma noktası: `layout/index.vue` içindeki `onMounted` altında `initSSE(BASE_URL + '/resource/sse')`; AGUI ise asistan bileşenleri tarafından ihtiyaç duyuldukça başlatılır.

---

## 6. Durum Yönetimi: Pinia İçinde Neler Var

### 6.1 Store Listesi

| Store | Dosya | Sorumluluk | Temel Durumlar / Eylemler |
|---|---|---|---|
| `app` | `store/modules/app.ts` | Kabuk (shell) UI | `sidebarStatus`, `sidebarOpenedMenus`, `size`, `language`, `device`, `locale`; `toggleSideBar`, `setOpenedMenus` |
| `user` | `store/modules/user.ts` | Oturum açmış kullanıcı | `token`, `name`, `userId`, `tenantId`, `avatar`, `roles`, `permissions`; `login`, `getInfo`, `logout` |
| `permission` | `store/modules/permission.ts` | Dinamik rotalar / menüler | `routes`, `addRoutes`, `defaultRoutes`, `topbarRouters`, `sidebarRouters`; `generateRoutes`, `filterAsyncRouter` |
| `settings` | `store/modules/settings.ts` | Görünüm / yerleşim | `theme`, `themeMode`, `sideTheme`, `dark`, `skin`, `palette`, `tenantPalette`, `navType`, `radiusBase`; `setThemeMode`, `setDark`, `setSkin`, `setPalette`, `applyServerPalette` |
| `tagsView` | `store/modules/tagsView.ts` | keep-alive önbelleği | `visitedViews`, `cachedViews`; `addView`, `delView` |
| `dict` | `store/modules/dict.ts` | Sözlük önbelleği | `Map<string, DictDataOption[]>` |
| `notice` | `store/modules/notice.ts` | Bildirim merkezi | `notices`, `unreadCount`; `refreshUnreadCount`, `addNotice`, `readAll` |
| `announcement` | `store/modules/announcement.ts` | Okunmamış duyurular | `unreadCount`; `refreshUnreadCount`, `consumeOne` |
| `fileReviewBadge` | `store/modules/fileReviewBadge.ts` | Dosya inceleme rozeti | Bekleyen inceleme sayısını 60 sn'de bir yoklar; `badgeCount`, `ensureStarted`, `decrement` |

### 6.2 Temel Yerel Depolama Anahtarları

| Alan | Anahtar | Amaç |
|---|---|---|
| Kimlik Doğrulama | `Admin-Token` | Giriş token'ı |
| Kiracı | `dynamic-tenant:<userId>` | Dinamik kiracı yansıması |
| Asistan | `assistant:thread:<tenantId>:<userId>:<scope>` | Mevcut oturum threadId değeri |
| Asistan | `assistant:thinkLevel:<tenantId>:<userId>:<scope>` | Düşünme seviyesi |
| Asistan | `assistant:modelPin:<tenantId>:<userId>:<scope>:<threadId>` | Oturum düzeyinde model sabitleme (pin) |
| Asistan | `assistant:webOn:v2:<tenantId>:<userId>:<scope>:<threadId>` | Eski web erişimi anahtarı saklama alanı (modül korundu ancak bağlı değil; 2026-12-19 itibarıyla giriş kutusunda anahtar kaldırıldı, yerleşik `web_search` varsayılan olarak kullanılabilir) |
| Asistan | `assistant:skill:<tenantId>:<userId>:<scope>:<threadId>` | Oturum düzeyinde beceriler |
| Asistan | `assistant:autoLevel:<tenantId>:<userId>:<scope>` | Özerklik seviyesi |
| Asistan | `smartdock-agent-prefs:v1:<tenantId>:<userId>:<scope>` | Sekiz tercih ayarı |
| Asistan | `smartdock-agent-drafts:v1:<tenantId>:<userId>:<scope>:<draftScope>` | Taslak (taslak durumunda `draftScope=draft`, gönderildikten sonra threadId) |
| Asistan | `assistant:pins:<tenantId>:<userId>:<scope>` | Oturum sabitleme |
| Görünüm | `app-theme-mode` | Üç temadan biri: `system` / `light` / `dark` (varsayılan açık tema); eski `useDarkKey` anahtarı yalnızca geçiş uyumluluğu içindir |
| Görünüm | `app-palette` | Renk paleti tercihi (sabit `zcode`; yalnızca `/agent*` üzerinde `data-palette='zcode'` uygulanır) |
| Güvenlik | `smartdock:pwd-prompt-dismissed` | Varsayılan parola uyarı çubuğunu mevcut giriş oturumu için kapatma (sessionStorage) |
| Güvenlik | `smartdock:pwd-prompt-never:<userId>` | Varsayılan parola uyarı çubuğunu kalıcı olarak kapatma (localStorage, kullanıcı bazında yalıtılmış; eski tek yuvalı anahtar salt okunur uyumlu) |
| Giriş | `login-redirect-owner` | 401 yeniden girişinde redirect hedefi sahipliği |
| Tablo | `table-columns:<storageKey>` | Sütun ayarları |

---

## 7. Sayfa Haritası: Sayfa → API → Arka Uç

| Sayfa / Giriş | Ön Uç API'si | Ana Uç Noktalar | Arka Uç Controller |
|---|---|---|---|
| Ajan Çalışma Alanı `/agent` | `api/smartdock/assistant/index.ts` + `aguiClient` | `/assistant/status`, `/conversation/*`, `/hitl/pending`, `/plan/state`, `/agui/run/smartdock-assistant` | `AssistantStatusController`, `AssistantConversationController`, `AssistantHitlController` + AGUI |
| Oturum Yönetimi Sayfası (`views/smartdock/assistant/session/index.vue`, URL dinamik menü tarafından belirlenir) | Yukarıdakiyle aynı | `/conversation/list`, `/by-thread`, `/{id}/messages`, `/{id}/title`, `/conversation/stop`, `/conversation/attach` | `AssistantConversationController` |
| Bellek Yönetimi | Yukarıdakiyle aynı | `/assistant/memory/*` | `AssistantMemoryController` |
| Beceri Yönetimi | Yukarıdakiyle aynı | `/assistant/skills`, `/skill/*` | `AssistantSkillViewerController`, `AssistantSkillAdminController` |
| MCP | Yukarıdakiyle aynı | `/assistant/mcp/*` | `AssistantMcpController` |
| Otomasyon | `api/smartdock/assistant/automation.ts` | `/assistant/automations/*` | `AssistantAutomationController` |
| Asistan Operasyon Konsolu | `api/smartdock/assistant/index.ts` | `/assistant/admin/*`, `/quota/*`, `/toolgate`, `/tools`, `/config`, `/feedback/*` | `AssistantStatusController`, `AssistantQuotaController`, `AssistantToolGateController` vb. |
| Profiller | `api/smartdock/core/profile.ts` | `/profile/*` | 15 adet profile Controller |
| Analitik | `api/smartdock/core/analytics.ts` | `/analytics/*` | `AnalyticsController` vb. |
| Görevler / Yapılacaklar / Onaylar | `api/smartdock/core/task.ts`, `submission.ts`, `notice.ts` | `/task/*`, `/submission/*`, `/audit/*`, `/notice/*` | `TaskController` vb. |
| Hesap ve Faturalandırma | `api/smartdock/account-billing/*` | `/tenant-wallet/summary` + eski üç grup | `TenantWalletController` vb. |
| AI Kotası | `api/smartdock/ai-credit/*` | `/ai-credit/*` | `AiCreditController` |
| AI Yapılandırması / Kullanımı | `api/smartdock/ai/*` | `/ai-config/*`, `/ai-price/*`, `/ai-usage/*` | `AiConfigController` vb. |
| Risk Kontrolü | `api/smartdock/risk/*`, `api/smartdock/sensitive-word/*` | `/risk/*`, `/sensitive-word/*`, `/captcha/*` | 8 adet risk Controller |
| Dosya İnceleme | `api/smartdock/fileReview/*` | `/fileReview/*` | `FileReviewController` |
| Ana Sayfa `/index` | Birleşik çağrılar | `/analytics/overview`, `/profile/overview`, `/mission/stats/overview`, `/assistant/status`, `/changelog/list` | İlgili Controller'lar |

> Kalıntı öğeler: `api/smartdock/audit-log` dizini mevcut ancak aynı adlı bir arka uç Controller veya sayfa içe aktarımı (import) bulunamadı, bağlantı yapılmamış görünüyor; `views/smartdock/support` yalnızca paylaşılan bir sayfa üstbilgisine sahip ve bağımsız bir sayfası yok; `tenant-wallet`/`tenant-wallet-ledger`/`wallet-payment-order`/`ai-doc-domain` eski sayfa dosyaları hâlâ duruyor ancak rotaları yönlendirilmiş durumda.

---

## 8. AI Asistanı Ön Ucu (Bu Belgenin Odağı)

### 8.1 Üç Barındırıcı, Tek Bir Tekil Örnek (Singleton)

Asistan "tek bir sayfa" değil, **tek bir durum kümesi + üç giriş noktası** yapısındadır:

```mermaid
flowchart LR
  subgraph HOST["Üç Barındırıcı"]
    H1["layout/index.vue<br/>Assistant/index.vue asenkron bağlanır<br/>(Genel yüzen küre + çekmece)"]
    H2["views/smartdock/agent/index.vue<br/>/agent tam ekran çalışma alanı"]
    H3["views/smartdock/assistant/session/index.vue<br/>Oturum yönetimi sayfası (dinamik menü)"]
  end
  subgraph CORE["Paylaşılan Çekirdek"]
    U["useAssistant.ts<br/>getAssistant(userId) tekil örnek"]
    C["aguiClient.ts<br/>startTurn / attach"]
    S["assistantCtx.ts<br/>Mevcut kullanıcı ve barındırıcıyı enjekte et"]
  end
  H1 --> U
  H2 --> U
  H3 --> U
  U --> C
  H1 --> S
  H2 --> S
  H3 --> S
```

| Barındırıcı | Bağlanma Konumu | Biçim | Amaç |
|---|---|---|---|
| Yüzen Küre + Çekmece | `layout/index.vue:37` asenkron bileşeni | Sağ altta küre, tıklandığında sağdan açılan çekmece | Herhangi bir iş sayfasından hızlıca soru sorma; çekmece içinde sadeleştirilmiş oturum |
| `/agent` | Bağımsız tam ekran rota (iş Layout'u dışında) | Sol oturum listesi + orta mesaj akışı + sağ durum çubuğu | Tam kapsamlı çalışma alanı: model, beceriler, web erişimi, özerklik, plan, TODO |
| Oturum Yönetimi Sayfası | `views/smartdock/assistant/session/index.vue` | İş Layout'u içinde | Operasyon/denetim perspektifinden oturumları ve mesajları inceleme |

> Yol açıklaması: `/ai/assistant-admin`, yönetim tarafına yönelik sabit bir yönlendirme hedefidir (`router/index.ts:25`; çalışma alanı ve bellek sayfası asistan yönetim ekranına geçmek için bunu kullanır), oturum sayfasının URL'si değildir. Bu sabitin hangi sayfaya karşılık geleceği `sys_menu` menü verisiyle belirlenir; Oturum Yönetimi Sayfası da dinamik menü altına bağlıdır ve ön uçta sabit kodlanmamıştır.

`getAssistant(userId)` (`useAssistant.ts:2761`) örnekleri kullanıcı kimliğine (ID) göre önbelleğe alır: aynı kullanıcı üç barındırıcı arasında geçiş yaptığında mesajlar, taslaklar ve HITL durumu aynı örnek üzerinden paylaşılır; hesap değiştirildiğinde yeni bir örnek oluşturulur ve hesaplar arası veri karışmaz.

### 8.2 Bileşen Katmanları

`components/Assistant/` altında 53 adet `.vue` + 67 adet `.ts` modülü bulunur (139 test dosyası hariç; alt dizinler dahil, 2026-12-22 itibarıyla güncel sayı). Sorumluluklarına göre beş katmana ayrılır:

| Katman | Bileşenler | Sorumluluk |
|---|---|---|
| **Barındırıcı Kabuğu** | `index.vue`, `AssistantDrawer.vue`, `AssistantWorkspace.vue`, `FloatingBall.vue`, `HeroWelcome.vue` | Küre / çekmece / çalışma alanı iskeleti, karşılama ekranı |
| **Giriş** | `Composer.vue`, `PlanDock.vue`, `PlanTip.vue`, `ExpertPicker.vue`, `ExpertChip.vue` | Giriş kutusu, model / beceri / web erişimi / düşünme seviyesi, plan seçim bölmesi; "Uzman ▾" seçicisi ve seçili uzman etiketi (yalnızca Ajan Çalışma Alanı giriş kutusunda görünür, seçim durumu `views/smartdock/agent/bridge.ts` içinde tutulur) |
| **Mesaj Akışı** | `MsgFlow.vue`, `TurnBlock.vue`, `StatPanel.vue`, `IconSpan.vue` | Tur listesi, tekil tur (düşünme / araçlar / ana metin / kapanış), sağ durum çubuğu |
| **Kartlar** | `PlanCard.vue`, `PlanFormCard.vue`, `AskUserCard.vue`, `ElicitationCard.vue`, `ConfirmCard.vue`, `FormCard.vue`, `TemplateCard.vue`, `DataCard.vue`, `ChartBlock.vue`, `GateCard.vue` | Plan onayı, yapılandırılmış netleştirme sorusu, bilgi tamamlama, onay, form, şablon, veri kartı, grafik, izin kapısı |
| **Onay ve Bildirimler** | `HitlDock.vue`, `AssistantToasts.vue` | Alt HITL onay bölmesi, genel hafif bildirimler (toast) |

Bileşen dışı modüller (tamamı "mantık/durum", UI değil):

| Modül | Sorumluluk |
|---|---|
| `useAssistant.ts` (2775 satır) | Tekil durum makinesi: tur, mesaj, akış, HITL, plan, TODO, maliyet, bellek, durdurma, akışı sürdürme |
| `assistantCtx.ts` | Barındırıcı bağlamı (mevcut kullanıcı, kiracı, barındırıcı türü) |
| `aguiClient.ts` (528 satır) | AGUI aktarımı: tur gönderme, SSE çerçevelerini ayrıştırma, attach ile akışı sürdürme, yeniden deneme / watchdog |
| `md.ts` | Markdown işleme (kod renklendirme, tablolar ve bağlantı güvenliği dahil) |
| `toolJson.ts` | Araç parametrelerinin ve sonuçlarının katlanabilir JSON gösterimi |
| `draftStore.ts` / `favStore.ts` / `conversationPins.ts` | Taslaklar, favoriler, oturum sabitleme |
| `prefsStore.ts` / `skillState.ts` / `webOnState.ts` / `nameState.ts` | Sekiz tercih ayarı, oturum düzeyinde beceriler / web erişimi, oturum adlandırma |
| `planDock.ts` | Plan bölmesinin genişletme/seçim durumu |
| `toastStore.ts` / `helpModal.ts` / `useTour.ts` | Hafif bildirimler (toast), yardım penceresi, başlangıç rehberi |
| `icons.ts` / `time.ts` / `util.ts` | Simgeler, göreli zaman, çeşitli yardımcılar |

### 8.3 Tek Bir Gönderimin Tam Zinciri

```mermaid
sequenceDiagram
  autonumber
  participant U as Kullanıcı
  participant C as Composer.vue
  participant UA as useAssistant.runTurn
  participant AC as aguiClient.startTurn
  participant B as Backend /agui/run/smartdock-assistant
  participant P as parseSseFrames
  participant D as dispatch
  participant T as Tur durumu
  participant V as TurnBlock/MsgFlow

  U->>C: Metin gir + Gönder tıkla
  C->>UA: runTurn(text, opts)
  UA->>UA: Yerel kullanıcı mesajı + asistan yer tutucu turu oluştur
  UA->>UA: forwardedProps oluştur (düşünme seviyesi/model/beceri/web/özerklik/plan kararı, yeni görevin ilk mesajında seçili expertId dahil)
  UA->>AC: startTurn(threadId, message, props, handlers)
  AC->>B: POST /agui/run/smartdock-assistant<br/>Authorization + clientid + X-Thread-Id
  B-->>AC: text/event-stream çerçeveleri
  loop Her SSE çerçevesi
    AC->>P: parseSseFrames(buffer)
    P->>D: parseEventFrame → {type, payload}
    D->>T: Olay türüne göre tur durumunu güncelle
    T->>V: Reaktif işleme (daktilo dilimleri / araç kartı / plan kartı)
  end
  B-->>AC: RUN_FINISHED (interrupt içerebilir)
  AC->>UA: onFinish / onError
  UA->>T: Kapanış (maliyet, durum, bekleyen HITL öğeleri)
  T->>V: Onay bölmesini / bitiş durumunu göster
```

`runTurn` (`useAssistant.ts:1572`) bileşeninin sorumluluk sınırı net olmalıdır: **HTTP isteklerini oluşturmaktan sorumlu değildir**, yalnızca dört iş yapar:

1. Arayüzün anında geri bildirim vermesi için önce yerel olarak "kullanıcı mesajı + asistan yer tutucusu" kaydını düşer;
2. UI seçimlerini `forwardedProps` yapısına dönüştürür (aşağıdaki tablo);
3. `aguiClient.startTurn` çağrısını yapar ve geri çağrıları (callback) durum makinesine bağlar;
4. Yeniden deneme, durdurma, hata kapanışı ve HITL devam ettirme işlemlerini yönetir.

`forwardedProps` alan listesi:

| Alan | Kaynak | Ne Zaman Gönderilir |
|---|---|---|
| `thinkTier` | Giriş alanındaki "Hızlı / Dengeli / Derin" seçimi | Her zaman gönderilir |
| `autoLevel` | Özerklik seviyesi | Her zaman gönderilir |
| `modelConfigId` | Oturum düzeyinde model sabitleme (pin) | Yalnızca "model seçimine izin verildiğinde" ve kullanıcı bir modeli sabitlediğinde |
| `skillId` | Oturum düzeyinde beceriler | Beceri seçildiğinde |
| `expertId` | Giriş kutusundaki "Uzman ▾" menüsünden seçilen uzman (`ExpertPicker` / `ExpertChip`, seçim durumu `bridge.ts` içindeki `selectedExpert` alanında) | Yalnızca uzman seçilmiş **yeni bir görevin ilk mesajında** gönderilir; oturum kurulduktan sonra tekrar gönderilmez (mevcut bir oturum açıldığında etiket, oturum durumu uç noktasındaki `expertId` alanına göre geri yüklenir); uzman değiştirmek için yeni görev başlatılmalıdır |
| `webSearchEnabled` | Eski web erişimini devre dışı bırakma alanı | Mevcut ön uç artık göndermez (varsayılan olarak etkin kabul edilir; yalnızca eski istemciler açıkça `false` gönderebilir) |
| `askAutoContinue` | "Netleştirme sorusundan sonra otomatik devam et" | Her zaman gönderilir |
| `planDecision` / `planId` | Plan kartındaki üç düğme | Kullanıcı plan kartında bir seçim yaptıktan sonra |

> İlke hatırlatması: `thinkTier` görsel bir tercih değil **ürün davranışıdır**; ön uç yalnızca enum değerini iletir ve anlamını değiştirmez. Model seçici "seçim kapalı" durumdayken yalnızca tıklanamaz olarak görünmelidir; gri metinli bir durum bloğuna indirgenmemelidir.

### 8.4 AGUI Olay Tüketim Tablosu

Ön uç protokolün yalnızca bir alt kümesini tüketir ancak bu alt küme tüm görünür davranışları kapsar:

| Olay | İşleme | Hedef Durum | Görselleştirme |
|---|---|---|---|
| `TEXT_MESSAGE_START` | Yeni bir metin bölümü açar | `turn.blocks[]` içine text block ekler | Ana metin kapsayıcısı |
| `TEXT_MESSAGE_CONTENT` | Delta ekler | block.text += delta; daktilo tamponu | Karakter karakter belirme |
| `TEXT_MESSAGE_END` | Bölümü kapatır | block.done = true | İmleç kaybolur |
| `REASONING_MESSAGE_START/CONTENT/END` | Yukarıdakiyle aynı, düşünme bölümüne gider | `turn.reasoning` | Katlanabilir "Düşünüyor" bloğu |
| `TOOL_CALL_START` | Araç kartı oluşturur | `turn.tools[id]` | Araç adı + çalışıyor durumu |
| `TOOL_CALL_ARGS` | Parametre JSON'unu biriktirir | `tools[id].args` | Katlanabilir parametreler |
| `TOOL_CALL_END` | Parametre alımını tamamlar | `tools[id].argsDone` | Parametre alanı sabitlenir |
| `TOOL_CALL_RESULT` | Sonucu doldurur | `tools[id].result` | Katlanabilir sonuç / özet |
| `RUN_FINISHED` | Turu kapatır | `turn.status`, `turn.hitl` | Tamamlandı durumu / onay bölmesi |
| `RUN_ERROR` | Hata | `turn.status = 'error'`, hata metni | Hata çubuğu + yeniden dene |
| `CUSTOM` | `name` değerine göre dağıtır (bkz. 8.5) | İlgili alanlar | İlgili kartlar |

**Uygulanmamış / tüketilmeyen olaylar** (koddan doğrulanmıştır, dokümantasyon eksiği değildir):

- `STEP_STARTED` / `STEP_FINISHED`: Ön uçta karşılık gelen bir görselleştirme yoktur;
- `STATE_SNAPSHOT` / `STATE_DELTA` / `MESSAGES_SNAPSHOT`: Tüketilmez; oturum geçmişi kendi `Conversation` uç noktasına dayanır;
- `ACTIVITY_*`, `*_CHUNK`: Tüketilmez.

Bu nedenle "belirli bir olaya tepki verilmemesi" sorununu incelerken önce arka ucun olayı göndermediğinden şüphelenmek yerine olayın `aguiClient.dispatch` dalları arasında yer alıp almadığını doğrulayın.

### 8.5 11 Adet CUSTOM Çerçevesi → Arayüz

| Çerçeve Adı | Tetikleyici | Ön Uç Karşılığı |
|---|---|---|
| `plan` | Model `submit_plan` çağrısı yapar | `PlanCard` (Yürüt / Düzenle / İptal) |
| `tool_denied` | Araç izin kapısı reddi | `GateCard` + bildirim |
| `ask_user` | Model `ask_user` çağrısı yapar | `AskUserCard` (tekli seçim / çoklu seçim / serbest giriş) |
| `model_degrade` | Birincil model hatası nedeniyle yedek modele düşme | `AssistantToasts` bildirimi |
| `todo` | Model `todo_write` çağrısı yapar | `StatPanel` içindeki TODO bölümü |
| `elicitation` | Ek yapılandırılmış bilgi gereksinimi | `ElicitationCard` |
| `cost_meta` | Tur sonu maliyet üstverisi | `StatPanel` maliyet alanı |
| `memory_turn` | Bu turda uzun süreli belleğe yazma / eşleşme | Bellek işareti |
| `auto_done` | Otomatik devam çalışması tamamlandı | Tamamlanma bildirimi |
| `dcs-heartbeat` | Uzun görev canlı tutma (keep-alive) | Yalnızca "son etkinlik zamanını" günceller, ana metne bir şey çizmez |
| `dcs-resume-truncated` | Akışı sürdürürken yeniden oynatma halkası taşması | Şerit bildirim: "Geçmişin bir kısmı yeniden oynatılamadı" |

### 8.6 HITL (İnsan Onayı) Tam Akışı

```mermaid
sequenceDiagram
  autonumber
  participant M as Model
  participant B as Backend çalışma zamanı
  participant F as Ön uç useAssistant
  participant D as HitlDock
  participant U as Kullanıcı

  M->>B: Bir ASK sınıfı araç çağır
  B->>B: Yakala → askıya al → interrupt üret
  B-->>F: RUN_FINISHED (interrupt listesi ile)
  F->>F: turn.hitl = { pendingIds, items }
  F->>D: Onay bekleyen öğeleri çiz (araç adı / parametreler / risk)
  U->>D: "İzin Ver" veya "Reddet" tıkla (parametreler düzenlenebilir)
  D->>F: resolveHitl(decision)
  F->>B: Yeni POST /agui/run/smartdock-assistant<br/>resume bu turdaki tüm interrupt id değerlerini kapsar
  B->>M: Karara göre aracı yürüt/atla ve devam et
  M-->>F: Sonraki olaylar / RUN_FINISHED
```

Temel gerçekler:

- **Onaylama/reddetme bağımsız bir REST uç noktası değildir**; bunun yerine "bir sonraki `/agui/run` turunda `resume` gönderilir". Arka uçtaki `AssistantHitlController` üzerinde yalnızca `GET /pending` bulunur, approve/abort uç noktaları yoktur.
- `resume`, **mevcut turdaki tüm** interrupt id değerlerini kapsamalıdır: yalnızca biri sürdürülürse diğerleri askıda kalır ve bir sonraki turda yeniden onay istenir.
- Sayfa yenilendiğinde `turn.hitl` kaybolur ancak arka uçtaki pending durumu devam eder: ön uç açılışta `GET /assistant/hitl/pending` verisini çekerek onay bölmesini yeniden açar.
- Onay kartında değiştirilen parametreler (`editedArgs`), ön uçta araç parametrelerini yerel olarak değiştirmek yerine `resolveHitl` ile birlikte geri gönderilir.

### 8.7 Plan / TODO / Netleştirme Sorusu / Maliyet / Bellek

| Yetenek | Ön Uç Davranışı | Dikkat Edilecekler |
|---|---|---|
| Plan kartı | Model `plan` çerçevesi üretir → üç düğmeli `PlanCard`; seçim `planDock` içine yazılır | "Yürüt" seçildiğinde sonraki turda `planDecision=approve` gönderilir; "Düzenle" seçildiğinde geri bildirim kullanıcı mesajı olarak iletilir |
| TODO | `todo` çerçevesi `StatPanel` içindeki listeyi bütünüyle değiştirir | Artımlı birleştirme (merge) değil tam liste değişimidir; boş dizi = listeyi temizle |
| Yapılandırılmış netleştirme sorusu | `ask_user` çerçevesi → `AskUserCard`; yanıtlar HITL resume akışına girmeden **bağımsız bir uç noktaya** gönderilir | Zaman aşımı veya kapatma "yanıtlanmadı" olarak işlenir ve model tarafı buna karşılık gelen araç sonucunu alır |
| Maliyet | `cost_meta` çerçevesi → durum çubuğu bu turun ve toplam maliyeti gösterir | Yalnızca gösterim amaçlıdır, faturalandırma kararlarına katılmaz |
| Uzun süreli bellek | `memory_turn` çerçevesi → bellek işareti; açma/kapama anahtarı ayarlar sayfasındadır | Kiracıda bellek açık değilse arka uç `save_memory` kaydını yapmaz ve ön uç bu çerçeveyi hiç almaz |
| Otomatik devam | `askAutoContinue` tercihi + `auto_done` çerçevesi | Kapatıldığında netleştirme soruları ve planlar manuel tıklama gerektirir, kendiliğinden devam etmez |

### 8.8 Akışı Sürdürme, Yeniden Deneme, Watchdog ve Durdurma

| Mekanizma | Uygulama | Ölçüt |
|---|---|---|
| **İlk tur yeniden deneme** | `startTurn` içinde üstel geri çekilme (exponential backoff), en fazla 5 kez | Yalnızca "hiç çerçeve alınmadan kopma" durumunda yeniden gönderir; çerçeve alındıktan sonra koparsa **yeniden göndermez** (yeniden gönderim arka uçta 409 çift RUNNING çakışmasına yol açar) |
| **Takılma watchdog'u** | 600 sn boyunca yeni çerçeve gelmezse takılı kabul eder | Tetiklendiğinde hata durumuna kapanır ve kullanıcının yeniden denemesine veya akışı sürdürmesine olanak tanır |
| **Akışı sürdürme (attach)** | `POST /assistant/conversation/attach?threadId=…` | Arka uç `AssistantRunStreamHub` 4096 çerçevelik yeniden oynatma halkası; önce geçmişi oynatır sonra canlı akışa devam eder; taşma durumunda `dcs-resume-truncated` ekler |
| **Yenileme sonrası kurtarma** | `localStorage` içindeki `assistant:thread:<tenantId>:<userId>:<scope>` + attach | Sayfa yenilendiğinde önce threadId ile akışı sürdürmeyi dener, başarısız olursa normal oturum yüklemesine geri döner |
| **Durdurma** | `POST /assistant/conversation/stop` | Durdurulduğunda mevcut turun durumu kapatılır; halihazırda üretilmiş içerik korunur |
| **409 çift çalışma** | Ön uç "Bu oturumda şu anda yanıt üretiliyor" mesajını gösterir | Otomatik olarak runId değiştirip yeniden göndermez; yeni runId ile yeniden deneme arka uç kısıtıdır (çalışma kilidine çarpar) |

### 8.9 Giriş Alanı Denetimleri → Üst Akış Parametreleri

| Denetim | Depolama | Üst Akış Alanı | Notlar |
|---|---|---|---|
| Düşünme seviyesi (Hızlı / Dengeli / Derin) | `assistant:thinkLevel:<tenantId>:<userId>:<scope>` | `thinkTier` | Üçlü öğe eksiksiz olmalıdır: brain simgesi + metin + chevron |
| Model seçimi | `assistant:modelPin:<tenantId>:<userId>:<scope>:<threadId>` | `modelConfigId` | Yalnızca `choiceOn && pin` olduğunda gönderilir |
| Beceriler | `assistant:skill:<tenantId>:<userId>:<scope>:<threadId>` | `skillId` | Oturum düzeyinde |
| Web erişimi | `assistant:webOn:v2:<tenantId>:<userId>:<scope>:<threadId>` | `webSearchEnabled` | `'0'` açıkça devre dışı bırakıldığını belirtir; v2 olmayan eski anahtarlar yoksayılır |
| Özerklik | `assistant:autoLevel:<tenantId>:<userId>:<scope>` | `autoLevel` | Araç onay seviyesini etkiler |
| Netleştirme sorusu sonrası otomatik devam | `smartdock-agent-prefs:v1:<tenantId>:<userId>:<scope>` | `askAutoContinue` | Varsayılan olarak açık |
| Plan kararı | `planDock.ts` | `planDecision` / `planId` | Yalnızca plan kartı mevcut olduğunda gönderilir |
| Ekler | — | Önce OSS'ye yüklenir, ardından ek kaydedilir | Yükleme işlemi Axios örneği yerine `fetch` + `FormData` üzerinden yapılır |

---

## 9. Yerleşim ve Kabuk Katmanı

```mermaid
flowchart TB
  L["layout/index.vue"]
  L --> SB["Sidebar/<br/>Logo + Menü + Daraltma"]
  L --> NB["Navbar/<br/>İçerik haritası + Bildirimler + Kullanıcı menüsü"]
  L --> AM["AppMain/<br/>router-view + keep-alive"]
  L --> ST["Settings/<br/>Tema / Görünüm / Yerleşim"]
  L --> DA["Assistant/index.vue<br/>Yüzen küre + Çekmece"]
  L --> CP["CommandPalette<br/>Ctrl+K komut paleti"]
  SB --> MISSION["views/smartdock/**"]
  AM --> MISSION
```

| Yetenek | Uygulama | Not |
|---|---|---|
| Kenar çubuğu daraltma | `appStore.toggleSideBar` + `sidebarStatus` | Mobilde otomatik kapanır |
| Mobil görünüm | 992px kırılma noktası, `device` ile `mobile` geçişi | Kenar çubuğu çekmeceye dönüşür |
| keep-alive | `tagsViewStore.addView` rotaları `cachedViews` içine ekler | Sekme çubuğu UI'ı yorum satırına alınmıştır ancak önbellekleme mekanizması hâlâ kullanımdadır |
| Bildirimler | `layout/index.vue` `onMounted` içinde `initSSE('/resource/sse')` | Bildirim SSE akışı, asistan AGUI protokolünden bağımsızdır |
| WebSocket | `utils/websocket.ts` | Çevrimiçi durumu / sistem mesajları |
| Komut paleti | `CommandPalette`, Ctrl+K | Genel kısayol |
| Tema | `settings.dark` + `settings.skin` | Bkz. Bölüm 10 |

---

## 10. Stiller ve Tasarım Token'ları

| Dosya | İşlev |
|---|---|
| `assets/styles/dcs-tokens.scss` | **Tekil token tanımı**: 6 yazı boyutu kademesi (12/13/14/15/20/26); 4 köşe yuvarlaklığı kademesi (2/4/8/12); 999px kapsül; boşluk/renk/gölge değişkenleri |
| `assets/styles/theme-framed.scss` | T1/T7 iki görünüm × açık/koyu mod, `--app-*` değişkenlerini üretir (eski yönetim paneli, giriş sayfası ve eski oturum sayfası) |
| `assets/styles/theme-palettes.scss` | Ajan Çalışma Alanı için sabit ZCode açık/koyu token'ları, yalnızca `html[data-palette='zcode']` altında geçerlidir |
| `assets/styles/dcs-ui-kit.scss` | İş bileşenleri için ortak sınıflar (kartlar, araç çubukları, boş durumlar) |
| `assets/styles/dcs-responsive.scss` | Kırılma noktaları ve mobil kuralları |
| `assets/styles/tokens.test.ts` | **Kontrol kapısı**: `src/**/*.vue` içindeki `<style>` ve `*.scss` değerlerini tarar; kademe dışı sabit px değeri görürse başarısız olur ve `dosya:satır` raporlar |
| `assets/styles/tokens-baseline.json` | Mevcut muafiyet listesi, **yalnızca azaltılabilir, ekleme yapılamaz**; artakalan satırlar ikinci test senaryosu tarafından yakalanır |

Uyulması zorunlu üç kural:

1. **Yazı boyutu ve köşe yuvarlaklığı için yalnızca `var(--dcs-*)` kullanın**, `13px` gibi sabit değerler yazmayın; yeni kodlar baseline dosyasına satır ekleyemez.
2. **SVG stilleri için `:style` CSS nesnesi kullanın**, SVG nitelik (attribute) stilleri yazmayın (kesin proje kuralı).
3. Stil değişikliklerinde görsel kabul doğrulaması zorunludur: önce `getComputedStyle` ile gerçek değerleri doğrulayın, ardından ekran görüntüsü alıp doğrudan inceleyin; en az 2 farklı veri ölçeğinde regresyon kontrolü yapın.

Tema uygulama zinciri: önce `main.ts` içindeki `applyInitialSkin()` görünümü belirler → `App.vue` setup aşamasında `applyThemeMode(settings.dark)` senkronize edilir → alt bileşenler `useChartTokens()` içinde `:root` değişkenlerini okur. Sıralama bozulursa grafikler temayı takip etmez.

---

## 11. Derleme, Proxy ve Ortam

| Öğe | Değer |
|---|---|
| Derleme aracı | Vite 7 |
| Geliştirme portu | **5188**, `--host --strictPort`, port doluysa başka porta geçmeden doğrudan hata verir |
| Proxy | `/dev-api` → `http://localhost:8090` (arka uç sabit 8090) |
| Takma ad (Alias) | `@` → `src` |
| Node | ≥ 20.19 |
| Üretim derlemesi | `npm run build:prod` = `typecheck-warn.mjs` (fail-closed) + Vite üretim derlemesi; Node yığını (heap) 6144MB (tam mermaid derlemesi ölçümlerde 4096MB ile OOM hatası verir) |
| Tip kontrolü | `npm run type-check` = `vue-tsc --noEmit` |
| Birim testleri | `npm test` = `vitest run` |
| Paket bölme (Chunking) | Elle yazılmış `manualChunks` yoktur; rota tembel yüklemesine (lazy loading) + Vite varsayılan stratejisine dayanır |

`package.json` betikleri (doğrulandı):

```
dev        vite serve --mode development
build:prod node --max-old-space-size=6144 scripts/typecheck-warn.mjs && node --max-old-space-size=6144 node_modules/vite/bin/vite.js build --mode production
build:dev  node --max-old-space-size=6144 node_modules/vite/bin/vite.js build --mode development
preview    vite preview
test       vitest run
test:watch vitest
type-check vue-tsc --noEmit
```

`typecheck-warn.mjs` adımı "tip hatalarını önce uyarı olarak verip derlemeyi engellememe" amacıyla konumlandırılmıştır; gerçek tip kontrol kapısı için `type-check` ayrıca çalıştırılmalıdır—teslimat sırasında her ikisi de kontrol edilmeli, `build:prod` adımının geçmesi tip kontrolünün de geçtiği anlamına gelmemelidir.

---

## 12. Mevcut Test Durumu

| Öğe | Mevcut Durum |
|---|---|
| Test çatısı | Vitest, `environment: 'node'` |
| Test dosyaları | 122 adet (`src/**/*.test.ts` / `*.spec.ts`) |
| Senaryo bildirimleri | 1126 adet `it/test` (bildirilen sayı; fiili çalışan sayı ilgili `npm test` koşumuna bağlıdır) |
| Kapsam odağı | Saf fonksiyonlar ve durum mantığı: `aguiClient` çerçeve ayrıştırma, `useAssistant` durum geçişleri, `toolJson`, `md`, `planDock`, `prefsStore`, token kontrol kapısı |
| **Kapsanmayanlar** | jsdom bileşen bağlama (mount) testi yoktur; Playwright/Cypress E2E testi yoktur; etkileşim regresyonu manuel / canlı doğrulamaya dayanır |

Bu şu anlama gelir: bileşen şablonları, stiller veya olay bağlamaları değiştirildiğinde `npm test` testlerinin tamamen yeşil geçmesi arayüzün doğru olduğunu garanti etmez. Teslimattan önce mutlaka `vite build` çalıştırılmalı + canlı tarayıcı üzerinden inceleme (çift perspektifli) yapılmalıdır.

---

## 13. Bilinen Sınırlar ve Doğrulanmamış Öğeler

### 13.1 Kaynak Koddan Doğrulananlar (Koddan Görünür)

| Öğe | Açıklama |
|---|---|
| `api/smartdock/audit-log` bağlantı yapılmamış görünüyor | Dizin mevcut ancak aynı adlı bir arka uç Controller veya sayfa import ifadesi bulunamadı |
| `views/smartdock/support` bağımsız bir sayfaya sahip değil | Yalnızca paylaşılan `SupportPageHead.vue` mevcut |
| Eski cüzdan sayfaları hâlâ mevcut | `tenant-wallet`, `tenant-wallet-ledger` ve `wallet-payment-order` dosyaları korunuyor; rotalar `account-billing` hedefine yönlendirilmiş durumda |
| Statik rotadaki `permissions` tüketilmiyor | `permission.ts` yalnızca giriş/rol/dinamik rotaları işler, `route.permissions` kontrolü yapmaz |
| `v-hasPermi` reaktif değil | `mounted` aşamasında DOM öğesini siler; yetki değişikliklerinde otomatik olarak geri yüklenmez |
| Tüketilenden fazla AGUI sabiti var | `AGUI_EVENT` tam protokolü tanımlar, `dispatch` ise yalnızca Bölüm 8.4'teki grubu uygular |
| Sekme UI kısmı yorum satırına alınmış | `tags-view` bileşeni etkinleştirilmemiş, ancak `tagsViewStore` hâlâ keep-alive için kullanılıyor |
| Asistan agentId değeri sabit kodlanmış | Ön uçta `/agui/run/smartdock-assistant` sabitlenmiştir; varsayılan agent değişikliği hem ön uç hem arka uçta güncelleme gerektirir |

### 13.2 Henüz Doğrulanmayanlar (Çalışma Zamanı veya Ortam Gerektirir)

| Öğe | Eksik Olan |
|---|---|
| Görünüm değiştirme girişinin `v-if="false"` tarafından gizlenip gizlenmediği | Yalnızca stil ve tema zinciri koddan okundu; ayarlar panelinin görünürlük koşulları sayfa sayfa doğrulanmadı |
| Mobilde tüm sayfalarda yatay taşma olmaması | Yalnızca kritik sayfalar örnekleme yoluyla kontrol edildi; tam kapsamlı 390px taraması yapılmadı |
| `audit-log` öğesinin gerçekten hiç kullanılmayıp kullanılmadığı | Tüm depo genelinde import grafiği çıkarılmadı; yalnızca dizin/Controller/sayfa olmak üzere üç katmanlı arama yapıldı |
| Bildirim SSE bağlantı kopması ve yeniden bağlanmasının gerçek davranışı | Kodda 5 deneme / 5s görünüyor; zayıf ağ koşullarında test edilmedi |
| Asistanın üç barındırıcıdaki (host) durumunun tamamen tutarlı olup olmadığı | Singleton mekanizması koddan okundu; "çekmecede yarısına kadar gönder → çalışma alanında devam et" canlı testi yapılmadı |

### 13.3 Açıkça İncelenmemiş Yüksek Riskli Alanlar

- `permission.ts` ile arka uç `sys_menu` arasında **satır satır mutabakat** (menü verileri çalışma zamanı verisidir, depoda yer almaz);
- Üretim derlemesi çıktı boyutu ve ilk ekran performansı (`vite build --mode production` analizi çalıştırılmadı);
- Tarayıcı uyumluluğu (çoklu tarayıcı matrisi yapılmadı);
- Ön uç tam kapsamlı XSS denetimi (`md.ts` bağlantı güvenliği için yalnızca işleme giriş noktası okundu, atlatma testi yapılmadı).

---

## Ek A: Ön Uç Kaynak Kodu Dizini

| Konu | Dosya:Satır |
|---|---|
| Uygulama girişi | `src/main.ts` |
| Kök bileşen / tema | `src/App.vue` |
| Rota tablosu | `src/router/index.ts` |
| Genel yönlendirme koruyucusu (guard) | `src/permission.ts:22` |
| İstek sarmalayıcısı | `src/utils/request.ts` |
| Kimlik doğrulama deposu (auth store) | `src/utils/auth.ts` |
| Kiracı aynası (tenant mirror) | `src/composables/tenantMirror.ts` |
| Dinamik menü dönüşümü | `src/store/modules/permission.ts` |
| Yetki yönergesi (directive) | `src/directive/permission/index.ts` |
| Bildirim SSE | `src/utils/sse.ts` |
| AGUI istemcisi | `src/api/smartdock/assistant/aguiClient.ts` (`startTurn:403`, `attach:471`, `parseSseFrames:50`, `dispatch:88`) |
| Asistan durum makinesi | `src/components/Assistant/useAssistant.ts` (`runTurn:1572`, `resolveHitl:1970`, `onCustom:939`, `getAssistant:2761`) |
| Giriş alanı | `src/components/Assistant/Composer.vue` |
| Mesaj akışı | `src/components/Assistant/MsgFlow.vue`, `TurnBlock.vue` |
| Plan kartı | `src/components/Assistant/PlanCard.vue` |
| Onay yuvası | `src/components/Assistant/HitlDock.vue` |
| Token tanımları | `src/assets/styles/dcs-tokens.scss` |
| Token denetim kapısı | `src/assets/styles/tokens.test.ts` |
| Derleme yapılandırması | `vite.config.ts` |

## Ek B: Eski Belgelerle Farklar (Düzeltmeler)

| Eski İfade | Gerçek Durum | Dayanak |
|---|---|---|
| "AGUI SSE, `utils/sse.ts` üzerinden çalışır" | `api/smartdock/assistant/aguiClient.ts` üzerindeki `fetch + ReadableStream` kullanılır; `utils/sse.ts` ise bildirim EventSource bileşenidir | İki dosyanın uygulaması ve çağrı noktaları |
| "Ön uçta yalnızca `/agent` olmak üzere tek bir asistan girişi var" | Üç barındırıcı (host): genel yüzen balon/çekmece, `/agent` ve oturum yönetimi sayfası (`views/smartdock/assistant/session/index.vue`) | `layout/index.vue:37` + iki `AssistantWorkspace` barındırıcısı |
| "HITL için approve/abort uç noktaları var" | Yalnızca `GET /pending` vardır; karar, bir sonraki `/agui/run` turunun `resume` değeri üzerinden iletilir | `AssistantHitlController` + `resolveHitl` |
| "Plan kartı salt görüntüleme amaçlıdır" | Üç düğme `planDecision`/`planId` değerlerini arka uca geri gönderir | `PlanCard.vue` + `runTurn` içindeki forwardedProps |
| "Sekmeler hâlâ kullanımda" | `tags-view` UI kısmı yorum satırına alınmıştır; store yalnızca keep-alive için kullanılır | `layout/index.vue` şablonu |

---

> **Belge Konumlandırması**: Bu bir kullanım kılavuzu değil, ön uç **kod haritasıdır**. "Bir düğmenin neden yetkisi yok" sorusu için Bölüm 4'e; "bir yanıtın ekranda nasıl işlendiği" için Bölüm 8'e; "bir sayfanın hangi arka ucu çağırdığı" için Bölüm 7'ye bakın.
> `docs/architecture.md` ile ilişkisi: O belge **modül düzeyinde genel bakış ve dizin**, bu belge ise ön ucun **katman katman ayrıştırmasıdır**; iki belge çeliştiğinde bu belgedeki `file:line` kanıtları esas alınmalı ve genel bakış buna göre güncellenmelidir.
