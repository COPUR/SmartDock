[中文](AGENTS.md) | [English](AGENTS.en.md) | **Türkçe**

# AGENTS.md

Bu dosya, bu depodaki kodlarla çalışırken yapay zeka kodlama ajanlarına rehberlik sağlar. Dahili ana depodaki aynı adlı dosyadan (salt okunur; ana depo konumu yalnızca `.workshop/` dahili belgelerinde kayıtlıdır ve kesinlikle git'e yazılmaz) örnek alınarak tasarlanmış ve smart-dock açık kaynak sürümünün mevcut durumuna göre uyarlanmıştır.

## Proje Genel Bakışı

SmartDock ön ucu — arka uç `../backend` (Spring Boot 3.5 + Java 21) ile birlikte çalışan Vue 3 + Vite + Element Plus + TypeScript yönetim paneli.

Teknoloji yığını: Vue 3 (Composition API + `<script setup>`), Vite, Element Plus, Pinia, TypeScript, UnoCSS, Axios, ECharts.

Node >= 20.19.0 gereklidir.

## Derleme ve Çalıştırma

- **Geliştirme sunucusu**: `npx vite --port 5188 --host` ile **doğrudan başlatın** — ⚠️ npm run dev betiğini kullanmayın (bu makinede donma geçmişi vardır); **ön uç portu standart olarak 5188'dir** (5189 kullanımı yoktur), 80 portu diğer pencerelere bırakılır
- **Üretim derlemesi**: `npm run build:prod` (teslimattan önce mutlaka başarılı olmalıdır)
- **Lint**: `npm run lint:eslint` / `lint:eslint:fix`; **Biçimlendirme**: `npm run prettier`
- **Birim testleri**: `npm run test` (Vitest, `vitest.config.ts`) — mevcut testler asistan API istemcisi (`api/**/assistant/aguiClient.test.ts`) ve AI asistanı bileşeni (`components/*Assistant*/*.test.ts`) üzerinde yoğunlaşmıştır; yeni saf fonksiyon mantığı eklerken öncelikle Vitest testi ekleyin
- **Bileşen çözümleme koruyucusu**: `SHOTS_PASS=<demo-hesap-parolasi> npm run check:components` — giriş yaptıktan sonra tüm rotaları dolaşır ve konsolda "Failed to resolve component" görülürse başarısız sayar (pozitif kontrol içerir; hem ön ucun hem arka ucun çalışıyor olması gerekir). **Kabuk katmanı (shell) / şablon etiketleri değiştirildiğinde veya toplu yeniden adlandırma yapıldığında mutlaka çalıştırılmalıdır**: bu tür hataları ne `build:prod` ne de birim testleri yakalar, yalnızca sayfada bir bölüm eksik kalır — 9. parti yeniden adlandırmadan sonra kabuktaki `layout/index.vue` içindeki `<smartdock-assistant />`, `Assistant` değişkeniyle eşleşmediği için asistan yüzen butonu 6 gün boyunca sessizce kayboldu. Parametreli detay sayfaları bu taramanın kapsamı dışındadır

## Otomatik İçe Aktarma Davranışı

`unplugin-auto-import` / `unplugin-vue-components` yapılandırılmıştır; aşağıdakiler **açıkça içe aktarmaya gerek kalmadan genel (global) olarak kullanılabilir**:

- Vue / Vue Router / Pinia API'leri (`ref`, `useRouter`, `defineStore`…)
- VueUse (tüm `@vueuse/core`)
- Element Plus bileşenleri ve `ElMessage` / `ElMessageBox` / `ElNotification` / `ElLoading`
- Element Plus simgeleri: `<i-ep-*>` modu

Bildirim dosyaları `src/types/auto-imports.d.ts` ve `src/types/components.d.ts` konumlarında oluşturulur.

## Eşlikçi Arka Uç Projesi

Arka uç `../backend` konumundadır. Ön uç sayfalarını değiştirirken **arka uç sözleşmeleriyle mutlaka karşılaştırılmalıdır**:

| Ön Uç | Arka Uç |
|----------|---------|
| `src/api/**/core/analytics.ts` | `ruoyi-profile-engine/.../analytics/query/AnalyticsController.java` |
| `src/api/**/core/profile.ts` | `ruoyi-profile-engine/.../profile/query/*Controller.java` |
| `src/api/**/core/task.ts` | Veri toplama demo modülü `.../controller/` içindeki görev Controller'ı |
| Form modeli ve kuralları | Arka uç BO alanları + Validation anotasyonları |
| Tablo sütunları / TS arayüzleri | Arka uç VO alanları |
| DictTag işleme (render) | `sys_dict_data` |

**Senkronizasyon kontrol listesi**: yeni sayfa → arka uçta karşılık gelen Controller + menü kaydı; alan yeniden adlandırma → BO/VO ile form/tablo/TS olmak üzere üç noktanın senkronizasyonu; yeni yetki dizgesi → `sys_menu` perms + `v-hasPermi`.

## Mimari

### Yönlendirme (Routing): Arka Uç Güdümlü Dinamik Rotalar

Kenar çubuğu menüleri `GET /system/menu/getRouters` tarafından gönderilir; yetki store'u bileşenleri `import.meta.glob('./../../views/**/*.vue')` ile eşler. `src/router/index.ts` içindeki `constantRoutes` her zaman mevcuttur (giriş/kayıt/401/404/ana sayfa/profil vb.).

### İstek Sarmalayıcısı (`src/utils/request.ts`)

- Bearer token + `clientid` başlığı (header); **doğrudan ham axios kullanımı yasaktır**
- 500 ms içinde aynı URL + veri ile yapılan mükerrer POST gönderimleri engellenir (idempotency doğrulamasında dikkat edin)
- Yanıt `{ code, msg, data }`: 200 dışı değerler `ElMessage` tetikler; 401 yeniden giriş tetikler
- İndirme işlemleri dışa aktarılan `download()` üzerinden yapılır

### Yetki Sistemi

1. Rota düzeyi: `permissions`/`roles` dizileri `auth.hasPermiOr()` üzerinden filtrelenir
2. Öğe düzeyi: `v-hasPermi="['analytics:center:edit']"` — **üç parçalı yetki dizgesi**, joker karakter (wildcard) `*:*:*`; elle yetki kontrolü yazmayın

### Sözlükler

Pinia dict store tarafından önbelleğe alınır; `<DictTag :options>` ile işlenir (render edilir).

## SmartDock Modül Sayfaları Hızlı Başvuru

| Sayfa | Yol | Açıklama |
|------|------|------|
| Profil Genel Bakış / Detay | `profile/{index,detail}.vue` | Varlık listesi / sıralama / detay |
| Profil Stüdyosu | `profile/studio.vue` | Boyut / ağırlık kuralı CRUD işlemleri, anında geçerli olur |
| Puanlama Modeli (RFM) | `profile/rfm.vue` | Model yapılandırması / anlık görüntüler (snapshot) |
| Segmentasyon | `profile/segments.vue` | Kural tabanlı segmentasyon + statik listeler |
| Düşük Puan İncelemesi | `profile/review.vue` | İnceleme kuyruğu |
| Analiz Merkezi | `profile/analytics.vue` | Trafik / sayfalar / huniler / elde tutma (retention) / ziyaret detayları / özel analiz / veri içe aktarma (çok sekmeli büyük sayfa) |
| AI Asistanı | AI asistanı bileşeni + `assistant` sayfası | Sabitlenebilir çekmece (docked drawer) + oturumlar |
| Veri Toplama Demosu | `mission/todo` sayfası | Görev / yapılacaklar için minimal kapalı döngü |
| Değişiklik Günlüğü | `changelog/index.vue` | Veritabanı güdümlü (`dcs_changelog`), aşağıdaki kesin kurallara bakın |

API dosyaları `src/api/**` altındadır (core/assistant/…, alt dizinler `index.ts` ve tipleri içerir).

### Pinia Store'ları

`user` / `permission` / `dict` / `settings` / `app` / `tagsView` / `notice` / asistan oturumu vb. — yeni genel (global) durum eklemeden önce mevcut bir store'a eklenip eklenemeyeceğini kontrol edin.

## Temel Kalıplar

- Sayfalama: `<Pagination>` bileşeni, sorgu parametreleri `PageQuery` (pageNum/pageSize/orderByColumn/isAsc)
- Formlar: `el-form` + `:rules`, arka uç BO kısıtlamalarıyla uyumlu
- Yol takma adı (path alias) `@` → `src/`

## Grafik ve Stil Kesin Kuralları

1. **ECharts gizli sekmelerde 0 boyutunda işlenir**: ilk açılışta görünmeyen tüm sekmelerde `lazy` kullanın; grafik örneklerini sekme etkinleştikten sonra oluşturun veya yeniden boyutlandırın (resize)
2. **SVG stillerinde her zaman `:style` CSS nesnesi kullanın**; SVG sunum niteliklerini (presentation attribute) `:stroke`/`:opacity` gibi Vue nitelikleriyle bağlamak yasaktır (tarayıcı sayısal değerleri hatalı ölçeklendirerek öğenin görünmez olmasına yol açar):

```vue
<!-- ❌ Yasak -->
<line :stroke="color" :opacity="0.65" />
<!-- ✅ Doğru -->
<line :style="{ stroke: color, strokeOpacity: '0.65' }" />
```

3. **Stil/grafik/düzen değişiklikleri mutlaka görsel olarak doğrulanmalıdır**: gerçek computed style değerleri + ekran görüntüsü + gözle kontrol + en az 2 farklı veri ölçeğinde regresyon testi; attribute değeri ≠ işlenen (render edilen) değer
4. Aynı değerlere sahip eğrilerin üst üste binmesi bir stil sorunu değil, veri sorunudur — stili değiştirmeden önce veriyi kontrol edin

## Stil ve Bileşen Referansları (Görsel Çapalar, Bağımlılık Değil)

- **Vercel Geist**: <https://vercel.com/geist/introduction> — "sade teknoloji estetiği" için bileşen görsel çapası: siyah-beyaz-gri tonlar + tek vurgu rengi, 1px ince çizgi ayrımları ve düğme/girdi/tablolarda ölçülü tasarım yaklaşımı. Kabuk ve temel bileşenlerde boşluk, yazı boyutu veya çizgi rengini belirlemekte zorlandığınızda Geist'ı ölçerek kesin değer verin. **Yalnızca görsel referans olarak kullanın, hiçbir Geist bağımlılığı eklemeyin** (bileşen kütüphanemiz yine Element Plus'tır).
- Tam referans listesi (stiline göre sınıflandırılmış shadcn-admin, vue-pure-admin, Soybean, TDesign, Grafana vb.) ve nihai kararlar için `.workshop/plans/20261024-shell-redesign-board.html` dosyasına bakın; yönetim arayüzü dizgi ve yerleşim kurallarında yerel taste-skill (`design-taste-frontend`) `references/app-screens.md` içindeki ölçülmüş medyan değerler esas alınır.

## Değişiklik Günlüğü Kesin Kuralı (Zorunlu Kullanıcı İsteri)

**Her hata düzeltme commit'i için değişiklik günlüğü sayfasına sade bir dille yazılmış bir kayıt (≤3 madde) eklenmeli ve bu kaydın günlük sayfasının en üstünde ("Bu Güncelleme" rozeti dahil) düzgün görüntülendiği doğrulanmalıdır.** İşlem prosedürü (veritabanı güdümlü, 2026-10-23 itibarıyla):

1. Süper yönetici olarak giriş yapın → Sistem Desteği → Değişiklik Günlüğü → "Yeni Sürüm" (veya mevcut partiye ait taslak varsa "Düzenle");
2. Sürüm numarasını `vX.Y.Z` formatına göre belirleyin; madde türünü seçin (Yeni / İyileştirme / Düzeltme) ve kullanıcının hissedebileceği değişikliği anlaşılır, sade bir dille yazın;
3. Gönderilecek kurumlar arasında en azından mevcut kiracıyı (tenant) işaretleyin (yayınlandığında ilgili kurum yöneticilerine bildirim gider), kaydedin ve yayınlayın;
4. Değişiklik günlüğü sayfasını yenileyerek sürümün en üstte ve rozetli olarak göründüğünü, ayrıca ana sayfadaki "Son Güncellemeler" kartına da yansıdığını doğrulayın.

Veriler `dcs_changelog` tablosunda tutulur (taslak → yayınlandı); artık ön uçtaki statik veri dosyaları değiştirilmez. Değişiklik günlüğü kaydı olmayan hata düzeltme commit'leri tamamlanmamış sayılır.

## Çoklu Pencere Paralel Çalışma Disiplini

Diğer pencereler aynı anda kabuk dosyalarını (`index.html` / genel stiller / layout / changelog / AI asistanı bileşenleri / `vite.wave0.config.ts`) değiştiriyor olabilir — **yalnızca kendi değiştirdiğiniz dosyaları git add ile ekleyin, `git add -A` kullanımı yasaktır** ve başkalarının dosyalarına dokunmayın.

## Bilinen E2E Tuzakları (Tarayıcı Doğrulaması Öncesi Mutlaka Okunmalı, Ana Depodaki Saha Deneyimlerinden Eksiksiz Aktarılmıştır)

### Giriş ve Hesaplar

- Giriş sayfasında "Giriş Yap" düğmesine tıklamadan önce **"Kullanıcı Sözleşmesi'ni okudum ve kabul ediyorum" kutucuğu mutlaka işaretlenmelidir**; "Belirli Kurumla Giriş" bir düğme değil, açılır menüdür (dropdown)
- Hesap değiştirmek için giriş sayfası arayüzünü kullanın (localStorage temizle → formu doldur → girişe tıkla); doğrudan setItem ile token yazmak güvenilir değildir
- Hesap değiştirmeden önce `localStorage` değerini temizleyin

### Playwright / Tarayıcı Otomasyonu

- **EP açılır pencereleri (dialog) içindeki düğmelere koordinatla tıklama (page.mouse.click) sıklıkla başarısız olur** — öncelikle standart ref ile browser_find + browser_click kullanın; run_code içinde getByRole tercih edin
- **Animasyonlu sayfalarda / giriş sayfasında locator tıklamaları süresiz zaman aşımına uğrar** (arka plan animasyonları nedeniyle öğe kararlılık kontrolü hiçbir zaman sağlanamaz, `{force:true}` bile işe yaramaz)
- **EP etkileşimlerini tetiklemek için gerçek fare olayları (CDP Input.dispatchMouseEvent / browser_click) gerekir**; JS `el.click()` çoğu EP bileşeninde etkisizdir. Ayrıntılı kurallar: EP checkbox/radio için `input.closest('label').click()` kullanın (JS tıklaması çalışır); **tablo satırı onay kutularında label tıklaması çalışmaz — evaluate ile getBoundingClientRect merkezini alıp koordinat tıklaması yapılmalıdır**; yerel (native) düğmelerde (giriş/onay) evaluate `btn.click()` doğrudan çalışır
- **el-select açılır menü seçenekleri menüyü açmadan okunabilir** — açılır katman (popper) body içinde kalıcıdır, `querySelectorAll('.el-select-dropdown__item')` ile tüm seçenekler doğrudan okunabilir; birden fazla açılır menü olduğunda katmanın hangisine ait olduğunu "benzersiz seçenek metnine" göre ayırt edin; değer seçmek için evaluate `opt.click()` çalışır
- `wait_for` metin eşleşmesi **yalancı pozitif (sahte başarı)** üretebilir — doğrulamalar (assertion) yalnızca öğenin görünmesini beklememeli, somut metin veya sayısal değerleri kontrol etmelidir

### Element Plus Bileşen Davranışları

- **el-dialog `@opened` olayı birkaç saniye gecikebilir** (animasyonu bekler) — başlatma için `watch(modelValue)` kullanın; `v-if` ile bağlandığında başlangıçta visible=true ise `{ immediate: true }` kullanılmalı ve başvurulan fonksiyonlar watch'tan **önce** tanımlanmalıdır (TDZ tuzağı)
- **ElMessageBox onay pencerelerinde işlemin tamamlanması için "Tamam" düğmesine mutlaka tıklanmalıdır** — akış doğrulamasında tıklamayı atlamak iptal anlamına gelir
- **Tablo `reserve-selection` sayfa değiştirmeden sonra selection içinde yalnızca mevcut sayfayı döndürür** — tüm seçili öğeler kümesini kendiniz tutun ve sayfa bazında birleştirin; EP'nin döndürdüğü selection ile tüm seçimi ezmeyin
- **`destroy-on-close` yalnızca pencere DOM'unu yok eder, bileşenin setup durumunu sıfırlamaz** — pencere yeniden açıldığında seçim kümesini ve sayfa numarasını elle sıfırlayın
- ECharts gizli sekmelerde 0 boyutunda işlenir: ilk açılışta görünmeyen tüm sekmelerde `lazy` kullanın (yukarıdaki grafik kesin kurallarıyla aynı)

### Duyarlı (Responsive) Doğrulama Kriterleri

- Kırılma noktası (breakpoint) = **992px** (kabuk duyarlı tasarım kesin kararı); 390×844 mobil doğrulamasında yatay taşma olmamalıdır

## Kod Stili

- `<script setup lang="ts">` + Composition API; API istek/yanıt tiplerini TS arayüzleriyle tanımlayın
- `noImplicitAny: false` (esnek kip) — mevcut esnek stili koruyun, kendi başınıza strict eklemeyin
- ESLint flat config (`eslint.config.ts`) + Prettier
- SFC içinde `</script>` dizgesini göstermek için mutlaka `'</' + 'script>'` şeklinde birleştirin, aksi halde Vue ayrıştırıcısı (parser) hata verir

## Arka Uç Yapısal Yönetişimi ile Sınırlar (2026-11-17)

- Arka ucun dört katmanlı mimarisi arka ucun konusudur, ön uca kopyalanmaz (domain/gateway dizinleri oluşturulmaz)
- Tek etkileşim noktası: Bo/Vo alan ekleme ve silmeleri → `src/api/**` içindeki TS tiplerinin senkronizasyonu; arayüz yolları ve yetki dizgeleri değişmez
- Bu partide (Yapı Partisi 1) ön uçta sıfır değişiklik vardır, ön uç doğrulaması gerekmez
