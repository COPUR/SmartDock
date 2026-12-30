[中文](backend-architecture.md) | [English](backend-architecture.en.md) | **Türkçe**

# SmartDock Backend Mimarisi Detaylı Rehberi: Kod Hiyerarşisi, Temel Sınıflar ve Arayüz Akışları

> **Bu doküman hangi sorunu çözer**: Her klasörün ne işe yaradığını, bir isteğin tarayıcıdan veritabanına kadar hangi bileşenlerden geçtiğini ve Ajanın (Agent) tek bir kullanıcı cümlesinden akışlı (streaming) yanıta kadar tam olarak hangi sınıf ve metotlardan geçtiğini anlamanızı sağlar.
>
> **Temel alınan sürüm**: 2026-12-15 tarihli güncel çalışma ağacı (working tree); platform dönüşümüyle ilgili paketler ve istatistiksel sayılar bu kod durumuna göre doğrulanmıştır. Geçmiş çağrı zincirlerindeki satır numaraları kod evrildikçe kayabilir; **sınıf adları ve metot adları kararlı referans noktalarıdır**.
>
> **Nasıl okunmalı**: İlk okumada "modül — katman — istek" bütünsel resmini oluşturmak için önce 0, 2 ve 3. bölümlere bakın; belirli bir iş alanını (domain) incelemek için doğrudan 4. bölüme geçin; yalnızca Agent yapısını anlamak istiyorsanız 5. bölüme (bu dokümanın en yoğun bölümü) atlayın; sorun giderme için 5.14 ve 9. bölümlere bakın.
>
> **Web sürümü**: Aynı içeriğin geliştirici el kitabı formatı (26 akış şeması + kontrol listeleri + sorun giderme ağaçları) için bkz. [backend-dev-manual.html](backend-dev-manual.tr.html).
>
> **Eski dokümanlarla ilişkisi**: `docs/architecture.md` modül düzeyinde genel bakış, `docs/agent-engine.md` ise Agent özel dosyasıdır; bu doküman ise **kod düzeyinde derinlemesine inceleme sürümüdür**. Üçü arasında çelişki olduğunda bu doküman ve güncel kod esas alınır; eski dokümanlardaki güncelliğini yitirmiş 6 iddia Ek C'de listelenmiştir.

---

## 0. Bir Dakikada Genel Bakış

Önce şu üç cümleyi aklınızda tutun:

1. **Bu bir mikroservis değil, monolitik bir uygulamadır.** Tek bir `ruoyi-admin` süreci, 9 iş modülünü ve 24 ortak bileşeni aynı JVM içine yükler; modüller birbirini HTTP üzerinden değil, Maven bağımlılıkları ve Spring Bean çağrıları üzerinden çağırır.
2. **İş kodları "alanlara (domain)" göre ayrılır, her alanın içi ise "dört katman" halinde dizilir.** Profilleme, analitik, veri toplama demosu, risk kontrolü, faturalandırma, dosya güvenliği, sistem yönetimi ve AI asistanı birer modülde yer alır; her alanın içi sabit olarak `controller → service → domain → infrastructure/mapper` yapısındadır ve yeni kodlar yalnızca `com.smartdock.<alan>.<katman>` içine yazılır.
3. **Agent giriş noktası bu depoda değil, çatı (framework) JAR dosyasındadır.** `/agui/run/{agentId}` HTTP uç noktası AgentScope'un `agentscope-agui-spring-boot-starter` sınıfı tarafından sağlanır; bu depo üç şeyden sorumludur: **kapı bekçiliği** (`AssistantRuntimeContextResolver` oturum açma/yetki/kota/veritabanına kayıt işlemlerini yapar), **montaj** (`AssistantAgentFactory` model, araç ve ara katmanları birleştirerek bir `ReActAgent` oluşturur) ve **çerçeveleme (frame üretimi)** (`AssistantEventEnricher` motor olaylarını önyüzün tanıdığı AGUI olaylarına ve özel kartlara çevirir).

Panoramik görünüm (sonraki her bölüm bunun bir parçasını açacaktır):

```mermaid
flowchart TB
  subgraph L1["Erişim Katmanı"]
    FE["Ön Yüz Vue 3<br/>Sayfalar / AGUI İstemcisi"]
  end
  subgraph L2["ruoyi-admin Tekil Süreci (varsayılan 8090)"]
    direction TB
    SEC["Filter Zinciri + Sa-Token<br/>Oturum / Yetki / Kiracı"]
    subgraph L3["İş Alanları"]
      MISSION["ruoyi-mission<br/>Veri Toplama Demosu"]
      PROFILE["ruoyi-profile-engine<br/>Profilleme + Analitik"]
      ASSIST["ruoyi-assistant<br/>AI Asistanı"]
      BILL["ruoyi-ai-billing<br/>Modeller ve Faturalandırma"]
      RISK["ruoyi-risk<br/>Risk Kontrolü"]
      FILE["ruoyi-file-security<br/>Dosya Güvenliği"]
      SYS["ruoyi-system<br/>Kullanıcı / Rol / Menü / Kiracı"]
    end
    COMMON["ruoyi-common/*<br/>24 Paylaşılan Modül"]
  end
  subgraph L4["Veri ve Dış Servisler"]
    PG[("PostgreSQL 17<br/>İş Tabloları + agentscope schema")]
    REDIS[("Redis / Redisson<br/>Önbellek / Kilitler / Oturumlar")]
    OSS["Nesne Depolama MinIO"]
    LLM["Model Sağlayıcıları<br/>OpenAI Uyumlu API"]
  end
  FE -->|HTTP / SSE| SEC
  SEC --> L3
  L3 --> COMMON
  L3 --> PG
  L3 --> REDIS
  FILE --> OSS
  ASSIST --> LLM
  BILL --> PG
```

---

## 1. Terimler Sözlüğü (Önce Göz Atın, İleride Tekrar Açıklanmayacaktır)

| Terim | Sade Açıklaması |
|---|---|
| **Modül (module)** | Derlendiğinde tek bir JAR üreten Maven alt projesi. Örneğin `ruoyi-assistant`, "AI Asistanı" JAR dosyasıdır. |
| **Paket (package)** | Java klasör ad alanı (namespace), örneğin `com.smartdock.assistant.controller`. |
| **Controller** | Ön büro resepsiyonisti: yalnızca üç iş yapar—parametreleri alır, yetkiyi doğrular ve sonucu standart zarf formatına sarıp döndürür. İş mantığı içermez. |
| **Service** | İş yöneticisi: tek bir kullanım senaryosunu (use case) orkestre eder; örneğin "görev yayınlama" işleminde durum güncelleme, olay yazma ve bildirim gönderme adımlarını sırasıyla çağırır. |
| **Mapper** | Depo sorumlusu: yalnızca veritabanı tablolarıyla konuşmaktan ve SQL yazmaktan sorumludur. |
| **BO / VO / DTO / Query** | Dörtlü veri seti: `*Bo` giriş parametresi, `*Vo` çıkış verisi, `*DTO` modüller arası veri taşıyıcısı, `*Query` ise sorgu koşuludur. |
| **Gateway (Ağ Geçidi / Port)** | Bir "priz" arayüzü: domain katmanı "hangi yeteneğe ihtiyacım var" sorusunu tanımlar, infrastructure katmanı ise gerçeklemeyi sağlar. Amaç, iş katmanının veritabanına veya dış servislere doğrudan bağımlı olmasını önlemektir. |
| **SPI** | "Genişletme prizi standardı": bu depo arayüzü tanımlar, diğer modüller standarda uyarak sisteme takılır. AI asistanının iş araçları birer SPI'dır. |
| **Dekoratör (Decorator)** | Matruşka bebek: orijinal nesneyi değiştirmeden katman katman davranış ekler. Model dekoratörü, "asıl isteği göndermeden hemen önce ve sonra birer iş yapmak" demektir. |
| **Ara Katman (Middleware)** | Boru hattı kontrol noktası: Agent attığı her adımda (akıl yürütme/eylem) buradan geçer; işlemleri yakalayabilir (intercept), yeniden yazabilir veya baypas edebilir. |
| **SSE** | Server-Sent Events: sunucunun tarayıcıya tek yönlü ve sürekli veri ittiği kanal. Sohbet akışlı (streaming) yanıtlarında kullanılır. |
| **AGUI** | Bir "Agent ↔ Önyüz" olay protokolü: `RUN_STARTED`, `TEXT_MESSAGE_CONTENT`, `TOOL_CALL_*` vb. Önyüz, olay türüne göre çizim (render) yapar. |
| **HITL** | Human-In-The-Loop: devam edebilmek için bir insanın "Onayla / İptal" düğmesine tıklamasını gerektiren adım. |
| **R&lt;T&gt;** | Backend standart yanıt zarfı: `{ code, msg, data }`. |
| **TableDataInfo** | Sayfalı yanıt zarfı: `{ total, rows }`. |
| **Kiracı (tenant)** | Bir müşteri kurumu. İş tablolarının neredeyse tamamında `tenant_id` bulunur ve MyBatis eklentisi izolasyon koşulunu otomatik ekler. |
| **İdempotent (idempotent)** | Aynı isteğin birden fazla kez ulaşması durumunda yalnızca bir kez işlenmesi. Olay defteri bunu `(tenant, source, event_uid)` tekil anahtarıyla (unique key) sağlar. |
| **Anlık Görüntü Zinciri (Snapshot Chain)** | Her puanlamada bir "fotoğraf" çekilip saklanır ve `prev_snapshot_id` ile zincirlenir; puanın zaman içinde nasıl değiştiğini geriye dönük izlemeyi sağlar. |
| **Olay Defteri (Event Ledger)** | `profile_event` tablosu; append-only (yalnızca ekleme yapılır, değiştirilmez) çalışır, tüm profilleme ve analitik verileri bundan türetilir. |
| **Bileşim Kökü (composition root)** | `ruoyi-admin` içindeki `web/adapter` paketi: A modülü B modülünün yeteneğini kullanmak istiyor ancak B'ye doğrudan bağımlı olmak istemiyorsa köprü bileşim kökünde kurulur. |

---

## 2. Genel Kod Hiyerarşisi

### 2.1 Derleme Hiyerarşisi: Dörtlü Kümeleme

Kök `backend/pom.xml` yalnızca 4 bileşeni bir araya getirir:

```text
ruoyi-vue-plus (kök pom, packaging=pom)
├── ruoyi-admin          ← Tek çalıştırılabilir web servisi (başlangıç sınıfı org.dromara.DromaraApplication)
├── ruoyi-common         ← 24 paylaşılan modül (pom kümelemesi)
├── ruoyi-extend         ← 2 bağımsız servis (İzleme sunucusu, SnailJob zamanlayıcı sunucusu)
└── ruoyi-modules        ← 9 iş modülü (pom kümelemesi)
```

`ruoyi-admin` başlangıç (startup) sınıfı:

- Yol: `backend/ruoyi-admin/src/main/java/org/dromara/DromaraApplication.java`
- Temel anotasyonlar: `@SpringBootApplication(scanBasePackages = {"org.dromara", "com.smartdock"})`
- İki tarama kökünün (scan root) bulunması tarihsel nedenlere dayanır: `org.dromara.*` RuoYi temelini ve ana asistan hattını, `com.smartdock.*` ise yeni alan (domain) kodlarını barındırır. **Yeni kodlar yalnızca `com.smartdock.<alan>.<katman>` içine eklenmelidir; `org.dromara` altına artık yeni iş sınıfı eklemeyin** (ayrıntılar için `backend/AGENTS.md` içindeki paket hijyeni kapısına bakın).

### 2.2 İş Modüllerine Genel Bakış (Kod Ölçeği Dahil)

| Modül | main Java | Controller | Tek Cümlelik Sorumluluk | Temel Bağımlılıklar |
|---|---:|---:|---|---|
| `ruoyi-admin` | 37 | 5 | Başlangıç sınıfı, oturum açma ve kimlik doğrulama, modüller arası adaptörler (`web/adapter`), başlangıç Runner'ları, ilk açılışta owner oluşturma (`shared.bootstrap`) | Aşağıdaki tüm iş modüllerine bağımlıdır |
| `ruoyi-system` | 248 | 25 | Kullanıcı/rol/menü/departman/sözlük/parametre/kiracı/OSS/bildirim/izleme; platform dönüşümü ortak bileşenleri (`shared.module` / `shared.deployment` / `shared.security`) ve eklenti pazaryeri (`market`) | Yalnızca common modülüne bağımlıdır |
| `ruoyi-mission` | 43 | 7 | Yerleşik veri toplama demosu: görev → doldurma → gönderme → inceleme → bildirim | profile-engine, assistant-spi |
| `ruoyi-profile-engine` | 189 | 18 | Profil motoru + davranış analitiği merkezi (iki paket grubu: `com.smartdock.profile` / `com.smartdock.analytics`) | assistant-spi |
| `ruoyi-assistant` | 335 | 28 | AI Asistanı: AGUI, oturum, bellek, yetenekler (skills), MCP, HITL, otomasyon, faturalandırma dekoratörleri; pazaryeri işleyicileri (`assistant.market`) | mission, system, ai-billing, assistant-spi |
| `ruoyi-assistant-spi` | 5 | 0 | İş aracı SPI sözleşmesi (saf JDK + Lombok, sıfır iş bağımlılığı) | Yok |
| `ruoyi-ai-billing` | 134 | 12 | AI model yapılandırması, fiyatlandırma, kullanım, cüzdan, puan/kredi, hizmet bedeli, mutabakat | system |
| `ruoyi-risk` | 67 | 8 | Risk kontrolü: risk olayları, puanlama, müdahale/aksiyon, doğrulama kodu (CAPTCHA), hassas kelimeler, otomatik içerik denetimi | system |
| `ruoyi-file-security` | 35 | 1 | Dosya güvenlik taraması (fileguard) + manuel dosya incelemesi (file-review) | risk, system |
| `ruoyi-job` | 11 | 0 | SnailJob yürütücü örnekleri (fatura DAG vb.), iş tablosu yoktur | common-job |

> Ölçüm notu: main Java dosya sayıları `src/main/java/**/*.java` baz alınarak, Controller sayıları `*Controller.java` baz alınarak 2026-12-15 tarihinde hesaplanmıştır. `ruoyi-extend` altındaki izleme sunucusu ve SnailJob sunucusu bağımsız süreçlerdir ve iş modülü sayılmaz.

### 2.3 Modül Bağımlılık Grafiği (Kim Kimi Çağırabilir)

```mermaid
flowchart TB
  ADMIN["ruoyi-admin<br/>Başlatma + Bileşim Kökü"]
  MISSION["ruoyi-mission<br/>Veri Toplama Demosu"]
  PROFILE["ruoyi-profile-engine<br/>Profilleme + Analitik"]
  ASSIST["ruoyi-assistant<br/>AI Asistanı"]
  SPI["ruoyi-assistant-spi<br/>İş Aracı Soketi"]
  BILL["ruoyi-ai-billing<br/>Modeller ve Faturalandırma"]
  RISK["ruoyi-risk<br/>Risk Kontrolü"]
  FILE["ruoyi-file-security<br/>Dosya Güvenliği"]
  SYS["ruoyi-system<br/>Sistem Yönetimi"]
  JOB["ruoyi-job<br/>SnailJob Örneği"]
  COMMON["ruoyi-common/*<br/>24 Paylaşılan Modül"]

  ADMIN --> MISSION
  ADMIN --> PROFILE
  ADMIN --> ASSIST
  ADMIN --> BILL
  ADMIN --> RISK
  ADMIN --> FILE
  ADMIN --> SYS
  ADMIN --> JOB
  MISSION --> PROFILE
  MISSION --> SPI
  PROFILE --> SPI
  ASSIST --> MISSION
  ASSIST --> BILL
  ASSIST --> SYS
  ASSIST --> SPI
  BILL --> SYS
  RISK --> SYS
  FILE --> RISK
  FILE --> SYS
  MISSION -.-> COMMON
  PROFILE -.-> COMMON
  ASSIST -.-> COMMON
  BILL -.-> COMMON
  RISK -.-> COMMON
  FILE -.-> COMMON
  SYS -.-> COMMON
```

**Üç Demir Bağımlılık Kuralı**:

1. **`ruoyi-common/*` hiçbir zaman bir iş modülüne ters yönde bağımlı olmaz.** Ortak bileşenler yalnızca altyapı yetenekleri sağlar (MyBatis, Redis, Sa-Token, OSS…), iş alanlarının varlığından haberdar değildir.
2. **İş modülleri birbirini mümkün olduğunca doğrudan import etmez.** Modüller arası çağrı gerektiğinde "Port + Bileşim Kökü Adaptörü" kullanılır: tüketici taraf arayüzü tanımlar (`FileReviewGate`, `RiskBehaviorSink`, `MissionReviewProbe`), gerçekleme ise `ruoyi-admin/src/main/java/org/dromara/web/adapter/` içinde yer alır. Böylece bağımlılık yönü bileşim kökünde toplanır ve iş modülleri tek yönlü kalır.
3. **`ruoyi-mission` çekirdek değil, bir demodur.** Profil motoruna (veri toplama eylemlerini profil olaylarına çevirmek için) ve `assistant-spi` modülüne (toplama araçlarını AI Asistanına takmak için) bağımlıdır; ancak profil motoru ters yönde mission modülüne bağımlı değildir.

### 2.4 Paket Hiyerarşisi: Önce Alan (Domain-First) + Dört Katman

Yeni kodların paket adları için geçerli tek bir biçim vardır:

```text
com.smartdock.<alan>.<katman>
  alan:   profile / analytics / mission / risk / aibilling / filesecurity / assistant / shared
  katman: controller / service / mapper / domain/bo / domain/vo / domain/model
          / domain/gateway / infrastructure / query / protocol / engine / tools / support / config
```

Katmanların her birine ne konur (tek cümlelik özet):

| Katman | Ne Konur | Ne Konulmaz |
|---|---|---|
| `controller` | Yetki anotasyonları, parametre doğrulama, service çağrısı, `R<T>` döndürme | İş kuralları/kararları, doğrudan Mapper çağırma |
| `service` | Kullanım senaryosu orkestrasyonu, işlem (transaction) sınırları, tablolar arası akışlar | HTTP detayları, SQL |
| `domain` | Varlıklar (`model`), giriş/çıkış modelleri (`bo/vo`), katmanlar arası arayüzler (`gateway`) | Spring anotasyonu yığını, infrastructure katmanına doğrudan bağımlılık |
| `infrastructure` | Gateway gerçeklemeleri, dış servis istemcileri, model/faturalandırma gerçeklemeleri | İş kullanım senaryosu orkestrasyonu |
| `mapper` | MyBatis-Plus Mapper arayüzleri + XML | İş kuralları |

Platform dönüşümünde (2026-12-14) eklenen yeni paketler de ayrı bir Maven modülü açılmadan bu biçime uygun yerleştirilmiştir:

```text
com.smartdock.shared.module      → ruoyi-system    İş modülü kapıları, anahtarlar, denetim ve geri yükleme noktaları
com.smartdock.shared.deployment  → ruoyi-system    Dağıtım biçimleri (solo / shared / org) ve sahip (owner)
com.smartdock.shared.security    → ruoyi-system    Zorunlu şifre değişikliği bayrağı ve sert kapı
com.smartdock.market             → ruoyi-system    Uzantı pazaryeri kataloğu / kurulum / kaynak yönetimi
com.smartdock.shared.bootstrap   → ruoyi-admin     İlk açılışta sahip oluşturma (/auth/bootstrap)
com.smartdock.assistant.market   → ruoyi-assistant İki pazaryeri işleyicisi: beceri paketleri / bağlayıcılar
```

> Her paketin sorumlulukları ve temel sınıfları için [Mimari Açıklaması](architecture.tr.md) §5.1 bölümüne bakın.

**`legacy` şu anda nedir**: `com.smartdock.assistant.legacy` ağacının tamamı 9. Dalga'da (2026-11-21) temizlenmiştir ve bu dizin artık mevcut değildir; kural geçerliliğini korumaktadır: yeni özellikler yalnızca `com.smartdock.assistant.<katman>` içine yazılır, tekrar legacy dizini oluşturmayın. Güncel durumda `assistant` kök dizini altında 335 adet main Java dosyası bulunmaktadır (2026-12-15 sayımı).

### 2.5 Komutlar ve Giriş Noktaları Hızlı Başvuru Tablosu

| Konu | Nereye Bakılmalı |
|---|---|
| Başlangıç sınıfı | `ruoyi-admin/.../org/dromara/DromaraApplication.java` |
| Genel istisna (exception) yönetimi | `ruoyi-common/ruoyi-common-web/.../handler/GlobalExceptionHandler.java` |
| Oturum / yetki yakalama (interceptor) | `ruoyi-common/ruoyi-common-security/.../config/SecurityConfig.java` |
| Kiracı (tenant) eklentisi | `ruoyi-common/ruoyi-common-tenant/.../config/TenantConfig.java` |
| MyBatis eklenti sırası | `ruoyi-common/ruoyi-common-mybatis/.../config/MybatisPlusConfig.java` |
| Modüller arası adaptörler | `ruoyi-admin/.../org/dromara/web/adapter/` |
| Agent fabrikası | `ruoyi-assistant/.../assistant/engine/core/AssistantAgentFactory.java` |
| AGUI kimlik kapı bekçisi | `ruoyi-assistant/.../assistant/engine/core/AssistantRuntimeContextResolver.java` |
| AGUI olay çerçeveleme (frame üretimi) | `ruoyi-assistant/.../assistant/engine/core/AssistantEventEnricher.java` |

---

## 3. Standart Bir HTTP İsteğinin Yaşam Döngüsü

Önce "Agent içermeyen" standart bir iş isteğine bakalım. Bu zinciri anladığınızda, Agent zinciri yalnızca birkaç ek kapıdan ibarettir.

```mermaid
sequenceDiagram
  autonumber
  participant B as Tarayıcı
  participant P as Vite Proxy /dev-api
  participant F as Servlet Filter Zinciri
  participant S as Sa-Token Kesicisi
  participant C as Controller
  participant V as Service
  participant M as MyBatis-Plus
  participant DB as PostgreSQL / Redis

  B->>P: HTTP + Authorization: Bearer xxx
  P->>F: 8090 portuna ilet
  F->>F: TraceId → XSS → Tekrar okunabilir gövde
  F->>S: Spring MVC'ye giriş
  S->>S: Oturum durumu + clientId tutarlılığı + @SaCheckPermission
  S->>C: İzin ver
  C->>C: BO parametre doğrulaması (@Validated)
  C->>V: Service kullanım senaryosunu çağır
  V->>M: Mapper / LambdaQuery
  M->>M: Kiracı eklentisi → Veri kapsamı → Sayfalama → İyimser kilit
  M->>DB: SQL
  DB-->>M: Satırlar
  M-->>V: Varlık (Entity)
  V-->>C: VO / İş sonucu
  C-->>B: R<T> veya TableDataInfo
```

### 3.1 Yedi Kesişen (Cross-Cutting) Kontrol Noktası ve Görevleri

| Sıra | Kontrol Noktası | Temel Sınıflar | Neyi Yönetir | Sorun Çıkarsa Ne Olur |
|---:|---|---|---|---|
| 1 | TraceId | `TraceIdFilter` (`ruoyi-common-web`) | Her istek için `traceId` üretir, MDC ve yanıt başlıklarına yazar | Günlükler (loglar) tek bir istek etrafında ilişkilendirilemez |
| 2 | XSS | `XssFilter` | İstek parametrelerini `xss.enabled` yapılandırmasına göre filtreler | Zengin metinler yanlışlıkla temizlenebilir; `excludeUrls` tanımlanmalıdır |
| 3 | Tekrar okunabilir gövde (body) | `RepeatableFilter` | `@RequestBody` içeriğinin birden fazla kez okunabilmesini sağlar | Şifreleme/denetim senaryolarında istek gövdesi okunamaz |
| 4 | Oturum ve yetki | `SecurityConfig` + `SaInterceptor` | Oturum durumunu, `clientId` tutarlılığını ve `@SaCheckPermission` yetkisini doğrular | 401/403 döner; asenkron dispatch doğrudan geçirilir (Agent SSE için zorunlu) |
| 5 | Kiracı (tenant) | `TenantLineInnerInterceptor` | SQL sorgularına otomatik olarak `tenant_id` koşulunu ekler | Elle yazılan SQL "sütun bulunamadı" hatası verebilir; `@InterceptorIgnore` gerekir |
| 6 | Veri yetkisi | `PlusDataPermissionInterceptor` | Görülebilecek verileri rol/departman bazında sınırlar | Yetkisiz veri okuma |
| 7 | Sayfalama / iyimser kilitleme | `PaginationInnerInterceptor` / `OptimisticLockerInnerInterceptor` | Maksimum 500 sayfa boyutu sınırı ve sürüm numarası ile CAS sağlar | Tam tablo taraması, eşzamanlı yazmada veri ezilmesi |

**Kiracı eklentisi neden ilk sıradadır**: MyBatis-Plus eklentileri sırayla çalıştırılır; sonraki veri yetkisi ve sayfalama eklentilerinin "halihazırda izole edilmiş bir tablo" üzerinde çalışabilmesi için kiracı koşulunun en başta enjekte edilmesi gerekir. Bu sıra `MybatisPlusConfig` içinde sabitlenmiştir, gelişigüzel değiştirmeyin.

### 3.2 Controller'ın "Üç Kapı Bekçiliği Görevi"

`TaskController` örneği üzerinden:

```java
@SaCheckPermission("smartdock:task:publish")
@PostMapping("/publish/{taskId}")
public R<Void> publish(@PathVariable Long taskId) {
    taskService.publish(taskId, LoginHelper.getUserId());
    return R.ok();
}
```

1. **Yetki**: `@SaCheckPermission` üç parçalı biçimde (`alan:kaynak:eylem`) olmalıdır; iki parçalı biçim süper yönetici `*:*:*` deseniyle eşleşmez.
2. **Parametre**: BO üzerindeki `@NotNull`/`@Size` vb. doğrulamalar; hatalar `GlobalExceptionHandler` tarafından standart olarak 400 yanıtına dönüştürülür.
3. **Dönüş**: `R.ok(data)` veya `TableDataInfo`; önyüz yakalayıcıları (interceptors) yanıtı zarf yapısına göre açar.

**Controller'ın yapmasının yasak olduğu şeyler**: Doğrudan Mapper enjekte etmek, işlem (transaction) tanımlamak, başka modüllerin Service sınıflarını doğrudan çağırmak. ArchUnit'in `LayeringTest` testi "Controller'ın doğrudan Mapper'a bağımlı olmasını veya başka modülün Service sınıfını ödünç almasını" yakalar.

### 3.3 Service'in "Üç Görevi"

1. **Orkestrasyon**: Kullanım senaryosu sırasına göre birden fazla Mapper veya alan servisini çağırmak.
2. **İşlem (Transaction)**: `@Transactional(rollbackFor = Exception.class)` kullanımı; tablolar arası yazma işlemleri tek bir transaction içinde olmalıdır.
3. **Olay yayınlama**: İş eylemlerini profil olaylarına (`ProfileEventPublisher`) veya Spring olaylarına (bildirim/denetim) çevirmek; ancak transaction sınırlarına dikkat edilmelidir—`afterCommit` içindeki veritabanı yazma işlemlerinde `REQUIRES_NEW` kullanılmalıdır, aksi takdirde dıştaki transaction ile birlikte geri alınır (rollback).

---

## 4. İş Alanlarının Tek Tek İncelenmesi

Bu bölüm her iş alanını şu sırayla ele alır: **bu alan ne işe yarar → kod nerede → hangi uç noktalar var → temel sınıf ve metotlar → bir ana akış → kritik noktalar**.

> Arayüz sayım yöntemi: Tüm depoda `ruoyi-modules` altında toplam 108 Controller ve 674 metot düzeyinde `@*Mapping` bulunur (assistant içindeki 37 Controller ve 204 uç nokta dahil; 2026-12-22 itibarıyla `src/main` altındaki `*Controller.java` sınıflarının metot düzeyi eşleme anotasyonlarının güncel sayımıdır). Bu bölüm 674 metodun tamamını tek tek kopyalamak yerine "Controller + ana akış" bazında bir harita sunar; belirli bir uç noktayı bulmak için tablodaki Controller sınıf adını tüm projede aratmanız yeterlidir.

### 4.1 Profil Motoru (profile)

**Tek cümleyle**: İş sistemlerinin ürettiği "olayları" yalnızca ekleme yapılan (append-only) bir deftere kaydeder; ardından bu defterden kullanıcının kim olduğunu, kaç puan değerinde olduğunu, hangi segmente girdiğini ve manuel inceleme gerekip gerekmediğini hesaplar.

**Kod konumu**: `backend/ruoyi-modules/ruoyi-profile-engine/src/main/java/com/smartdock/profile/`

#### 4.1.1 Veri Modeli (Önce Dört Temel Tabloyu Tanıyın)

| Tablo | Görevi | Temel Alanlar |
|---|---|---|
| `profile_event` | Olay defteri, append-only | Tekil `(tenant_id, source, event_uid)`; `event_name`, `subject_id`, `session_id`, `occurred_at`, `props` JSONB |
| `profile_subject` | Özne (kullanıcı / anonim cihaz) | `subject_type`, `subject_id`, ilk görülme / son görülme zamanı |
| `profile_score_dimension` / `profile_score_rule` | Puanlama boyutları ve ağırlık kuralları | Boyut etkinleştirme anahtarı, kural JSON |
| `profile_score_snapshot` | Her puanlamanın "fotoğrafı" | `total_score`, `grade`, `prev_snapshot_id` (zincir bağlantısı) |

#### 4.1.2 Arayüz Haritası

| Alt Alan | Controller | Temel Yol | Metot Sayısı | Yetki Kümesi |
|---|---|---|---:|---|
| Sorgulama / Genel Bakış | `ProfileQueryController` | `/profile` | 8 | `profile:score:query` vb. |
| Yönetim / Veri Yükleme | `ProfileAdminController` | `/profile` | 4 | `profile:event:publish`, `profile:recalc:run` |
| Silme Hakkı | `ProfileDeletionController` | `/profile/deletion` | 3 | `profile:deletion:*` |
| Dışa Aktarma Günlükleri | `ProfileExportController` | `/profile/export` | 1 | `profile:export:query` |
| Kaynak Yapılandırması | `ProfileSourceConfigController` | `/profile/source-config` | 1 | `profile:engine:query` |
| Kimlik Grafiği | `ProfileIdentityController` | `/profile/identity` | 2 | `profile:identity:*` |
| Entegrasyon Protokolü | `ProfileProtocolController` | `/profile/protocol` | 5 | `profile:protocol:*` |
| Şema (Schema) | `ProfileSchemaController` | `/profile/schema` | 3 | `profile:schema:*` |
| Puanlama Modeli | `ProfileScoreModelController` | `/profile/model` | 17 | `profile:model:*` |
| Ağırlık Kuralları | `ProfileRuleController` | `/profile/rule` | 12 | `profile:rule:edit` |
| Boyut Yönetişimi | `ProfileDimensionController` | `/profile/dimension` | 8 | `profile:dimension:edit` |
| Senaryo Şablonları | `ProfileScenarioController` | `/profile/scenario` | 5 | `profile:scenario:edit` |
| Segmentasyon / Erişim | `ProfileSegmentController` | `/profile/segment` | 16 | `profile:segment:*`, `profile:reach:*` |
| Düşük Puan İncelemesi | `ProfileReviewController` | `/profile/review` | 7 | `profile:review:*` |
| PII Alanları | `ProfilePiiFieldController` | `/profile/pii` | 3 | `profile:pii:*` |

#### 4.1.3 Ana Akış: Bir Olay Nasıl Puana Dönüşür

```mermaid
flowchart LR
  A["İş Eylemi<br/>(görev yayınla / gönderim / giriş / risk)"] --> B["ProfileEventPublisher<br/>publish / publishQuiet"]
  B --> C["prepare: kiracı / uzunluk / schema doğrulaması<br/>+ kimlik birleştirme resolveAndLink"]
  C --> D["İşlem onayı sonrası (afterCommit)"]
  D --> E["ProfileEventMapper.insertIgnore<br/>profile_event (idempotent)"]
  E --> F["upsert profile_subject<br/>+ analytics_visitor_first_seen"]
  D --> G["ProfileRecalcTrigger<br/>@Async geciktirme (debounce)"]
  D --> H["AnalyticsRollupTrigger<br/>@Async 2 sn geciktirme"]
  G --> I["ProfileScoreEngine.recalcSubject"]
  I --> J["profile_score_snapshot<br/>prev_snapshot_id zinciri"]
  I --> K["ProfileReviewService<br/>Düşük puan incelemesi"]
  H --> L["AnalyticsService.rebuildRecent"]
  L --> M["AnalyticsSessionizer<br/>Oturum yeniden kurma"]
  M --> N["analytics_session"]
  L --> O["analytics_daily"]
```

**Temel Sınıflar ve Temel Metotlar**:

| Sınıf | Yol | Temel Metotlar | Tam Olarak Ne Yapar |
|---|---|---|---|
| `ProfileEventServiceImpl` | `profile/event/ProfileEventServiceImpl.java` | `publish` / `publishQuiet` | Standart yayınlama "puanlama + toplulaştırma" tetiklerken, quiet yalnızca toplulaştırmayı tetikler (mission gibi yüksek frekanslı eylemler tekrar puanlama yapmaz) |
| Yukarıdakiyle aynı | Yukarıdakiyle aynı | `publishBatchDetailed` | Kayıtları tek tek izole şekilde yazar ve CSV geriye dönük veri yüklemelerinde hassas mutabakat için written/duplicated/failures döndürür |
| Yukarıdakiyle aynı | Yukarıdakiyle aynı | `writePrepared` | `REQUIRES_NEW` içinde `insertIgnore` ile olayı yazar, ardından bağımsız kısa bir transaction ile özneyi / ilk görülme zamanını upsert eder |
| `ProfileScoreEngine` | `profile/engine/ProfileScoreEngine.java` | `recalcSubject(source, subjectType, subjectId)` | Etkin boyutları + güncel kuralları alır, boyut bazında puan hesaplar, ağırlıklı normalizasyon uygular ve anlık görüntü yazar; boyut yoksa "yer tutucu 50 puan" kaydedip `unconfigured` olarak işaretler |
| `ProfileRecalcService` | `profile/engine/ProfileRecalcService.java` | `startAndRun` / `resume` | Toplu yeniden hesaplama; `profile_recalc_batch` ile partiyi kaydeder ve `last_subject_id` üzerinden kaldığı yerden devam eder |
| `ProfileScoreModelService` | `profile/engine/ProfileScoreModelService.java` | `run` / `evaluateSubjectIfActive` | Tam kapsamlı model çalıştırma + olay sonrası artımlı hesaplama; yayınlama / geri alma / sürüm karşılaştırma |
| `ProfileSegmentService` | `profile/engine/ProfileSegmentService.java` | `evaluate` / `writeRun` | Kural tabanlı segment değerlendirmesi; run + üye anlık görüntüsü + istatistikleri yazar, yalnızca son 30 gerçek çalıştırmayı (run) saklar |
| `ProfileReviewService` | `profile/engine/ProfileReviewService.java` | `evaluateAfterRecalc` / `finish` | Eşiğin altındakileri kuyruğa alır; puan yükseldiğinde vakayı otomatik kapatır; manuel onay/red işlemlerinde eşzamanlılık çakışmalarını önlemek için koşullu UPDATE kullanır |
| `ProfileIdentityService` | `profile/identity/ProfileIdentityService.java` | `resolveAndLink` / `unmerge` | Anonim ↔ oturum açmış özneleri birleştirir; paylaşılan tarayıcıda hesap değiştirildiğinde yalnızca bağlantıyı yeniden yönlendirir, diğer kullanıcının kimliğini taşımaz |

**Kritik Noktalar**:

- **İdempotentlik**: `(tenant, source, event_uid)` tekil anahtarı + `insertIgnore`. Tekrarlı gönderimler hata fırlatmadan false döndürür.
- **Transaction içi çağrılar**: `publish` metodunun bir transaction içinde true döndürmesi yalnızca "kabul edildi" anlamına gelir, gerçek defter kaydı `afterCommit` aşamasında yapılır; kesin mutabakat için `publishBatchDetailed` kullanılmalıdır.
- **Anlık görüntü zinciri**: `prev_snapshot_id` ile birbirine bağlanır; eşzamanlı çalışmada "zincirin ağaca dönüşmesini" önlemek için `advisoryXactLock("score:...")` kullanılır.
- **PII**: `profile_pii_field` genel (global) bir alan sözlüğüdür (**tenant_id yoktur**); bu bilinçli bir tasarımdır: alan tanımları kiracılar arasında paylaşılır.

### 4.2 Analitik Merkezi (analytics)

**Tek cümleyle**: Yeni hiçbir izleme noktası (tracking) eklemeden doğrudan `profile_event` defterini yeniden kullanır; olaylardan "oturumları (session)" yeniden inşa eder ve ardından günlük özet, trend, huni (funnel), elde tutma (retention) ve yol (path) metriklerini hesaplar.

**Kod konumu**: `backend/ruoyi-modules/ruoyi-profile-engine/src/main/java/com/smartdock/analytics/`

#### 4.2.1 Arayüz Haritası

| Controller | Temel Yol | Metot Sayısı | Neyi Yönetir |
|---|---|---:|---|
| `AnalyticsController` | `/analytics` | 25 | Genel bakış, trend, kırılım, huni, elde tutma, oturumlar, yollar, özel raporlar, CSV içe aktarma, yeniden oluşturma, gerçek zamanlı |
| `AnalyticsHealthController` | `/analytics/health` | 1 | Aktif kaynak sağlık kontrolü |
| `AnalyticsReplayController` | `/analytics/replay` | 5 | Yeniden oynatma (replay) görevleri: start/resume/pause/list/get |

#### 4.2.2 Oturum Hesaplama Kuralları (Sistemde Yanlış Hesaplanması En Kolay Nokta)

| Senaryo | Kural |
|---|---|
| Açık (explicit) `sessionId` varsa | Doğrudan oturum anahtarı `s:{sessionId}` üretmek için kullanılır; her sessionId bir oturumdur |
| Açık sessionId yoksa | 30 dakikalık hareketsizlikte bölünür; örtük anahtar `v:{visitor}:{dakikaKovası}` **ilk olaya sabitlenir** (her olayda kova değiştirmez) |
| Yeni ziyaretçi | İlgili `source` altındaki ilk oturum |
| Hemen çıkma (bounce) | Tek sayfalık oturum; arama davranışı varsa hemen çıkma sayılmaz; `page_leave` "devam etme" sayılmaz |
| Gecikmeli olaylar | Geç ulaşan olayların oturum kaybına yol açmaması için yeniden oluşturma penceresi sola doğru en fazla 7 gün genişletilir |

#### 4.2.3 Ana Akış: Olay → Oturum → Günlük Özet

```mermaid
flowchart TB
  A["Yeni profile_event"] --> B["AnalyticsRollupTrigger.onEvent<br/>@Async + JVM 2 sn geciktirme"]
  B --> C["AnalyticsService.rebuildRecent<br/>Redisson yeniden kurma kilidi + okuma filigranı"]
  C --> D["AnalyticsSessionizer.rebuild<br/>Eski pencere oturumlarını sil → olayları çek → kur"]
  D --> E{"sessionId var mı?"}
  E -- Evet --> F["s:{sessionId}"]
  E -- Hayır --> G["30 dk hareketsizlik bölünmesi<br/>Örtük anahtar ilk olaya sabitlenir"]
  F --> H["analytics_session"]
  G --> H
  H --> I["AnalyticsService.rollup<br/>deleteRange + upsert"]
  I --> J["analytics_daily"]
  J --> K["Trendler / Huniler / Tutma / Yollar / Özel"]
  L["Her gün 00:20<br/>AnalyticsDailyBackfillJob"] --> I
```

**Temel Sınıflar**:

| Sınıf | Temel Metotlar | Tam Olarak Ne Yapar |
|---|---|---|
| `AnalyticsService` | `rebuildRecent` | Son iki günün oturumlarını ve günlük özetlerini yeniden oluşturur; dağıtık kilit eşzamanlı çalışmayı önler; varsayılan pencere D-2'den yarına kadardır |
| `AnalyticsService` | `backfillDaily` | Her gün D-1..D-3 aralığını yeniden hesaplar; idempotenttir, manuel veri tamamlama da aynı giriş noktasını kullanır |
| `AnalyticsSessionizer` | `rebuild` / `build` | Saf fonksiyonel oturum yeniden inşası; önce penceredeki eski oturumları siler, ardından kurallara göre bölüp 500'erli partiler halinde ekler |
| `AnalyticsRollupTrigger` | `onEvent` | 2 saniyelik debounce; birleştirme penceresindeki birden fazla olay yalnızca bir kez tetiklenir; doğruluk `rebuildRecent` içindeki kilitle güvence altına alınır |
| `AnalyticsReplayRunner` | `execute` | `@Async` gün gün ilerleyen yeniden oynatma, gün düzeyinde kontrol noktası |
| `AnalyticsReportValidator` | `validate` | Özel raporlar için güvenlik/yapı doğrulaması (enjeksiyon ve kapsam aşımı önleme) |

**Önemli Noktalar**:

- **Analitik Merkezi olay tablosu tutmaz**: Doğrudan `profile_event` üzerinden sorgulama yapar, böylece "tek kaynak tutarlılığı" sağlanır. Harici web sitesi veri toplama girişi 2026-10-23 tarihinde kaldırılmıştır; sisteme veri yalnızca iki yoldan girer: iş sistemleri `ProfileEventPublisher` üzerinden, çevrimdışı veriler ise CSV ile geriye dönük kayıt tamamlama yoluyla.
- **Debounce doğruluk demek değildir**: JVM içindeki 2 saniyelik debounce yalnızca hesaplama tasarrufu sağlar; eşzamanlılığı gerçekten önleyen şey Redisson kilidi + watermark mekanizmasıdır. Çoklu örnekli dağıtımlarda JVM içi işaretleyicilere güvenmeyin.

### 4.3 Veri Toplama Demosu (mission)

**Tek cümleyle**: Platformun demo yeteneği ve AI araçlarının iş taşıyıcısı olarak "görev → doldurma → gönderim → inceleme → bildirim" minimal kapalı döngüsünü korur.

**Kod konumu**: `backend/ruoyi-modules/ruoyi-mission/src/main/java/com/smartdock/`

#### 4.3.1 Uç Nokta Haritası

| Controller | Temel Yol | Metot Sayısı | Neyi Yönetir |
|---|---|---:|---|
| `TaskController` | `/task` | 8 | Görev sayfalama, görevlerim, detay, oluşturma/güncelleme/yayınlama/kapatma |
| `SubmissionController` | `/submission` | 2 | Gönderim, gönderimlerim |
| `AuditController` | `/audit` | 3 | İnceleme bekleyenler listesi, inceleme kararı, denetim izi |
| `FeedbackController` | `/mission/feedback` | 7 | Ürün geri bildirimi |
| `NoticeController` | `/notice` | 2 | Bildirimlerim, okundu olarak işaretleme |
| `ChangelogController` | `/changelog` | 5 | Değişiklik günlüğü (genel tablo) |
| `StatsController` | `/mission/stats` | 1 | Yayınlayan/üye çift perspektifli genel bakış |

#### 4.3.2 Durum Makinesi ve Değişmezler

```mermaid
flowchart LR
  subgraph S1["Görev"]
    D["DRAFT (Taslak)"] -->|publish| C["COLLECTING (Toplanıyor)"]
    C -->|"close (süren gönderimler incelendi)"| X["CLOSED (Kapalı)"]
  end
  subgraph S2["Gönderim"]
    P["PENDING_AUDIT (İnceleme Bekliyor)"] -->|approve| A["APPROVED (Onaylandı)"]
    P -->|reject| R["REJECTED (İade Edildi)"]
    R -->|"yeniden gönder (yeni sürüm)"| P
  end
```

| Değişmez | Açıklama |
|---|---|
| Yalnızca `COLLECTING` aşamasındaki üyeler gönderim yapabilir | Görev kapatıldıktan sonra gönderim uç noktası isteği reddeder |
| Aynı (task, user) için halihazırda `PENDING_AUDIT`/`APPROVED` varsa tekrar gönderim yapılamaz | İade sonrası yeniden gönderim yeni bir sürüm oluşturur, eski sürümler salt okunur olarak saklanır |
| İncelemede CAS kullanımı | Çift incelemeyi önlemek için `WHERE status='PENDING_AUDIT'` koşullu güncellemesi |
| İdempotent bildirimler | `dedup_key` + kısmi benzersiz indeks (yalnızca koşulu sağlayan satırlarda geçerli olan benzersizlik kısıtı) `uk_notice_dedup` |
| Yalnızca eklemeli denetim | `audit` append-only çalışır, `trail` gönderim bazında birleştirerek yeniden oynatır |

#### 4.3.3 Ana Akış: Yayınlama → Gönderim → İnceleme

```mermaid
sequenceDiagram
  autonumber
  participant P as Yayınlayıcı
  participant T as TaskService
  participant S as SubmissionService
  participant A as AuditService
  participant E as ProfileEventPublisher
  participant N as NoticeService
  P->>T: publish(taskId)
  T->>T: Alan / üye / inceleyici doğrulaması + CAS durum geçişi
  T->>E: task.published (publishQuiet)
  T->>N: Her üyeye bildirim gönder
  P->>S: submit(taskId, data)
  S->>S: Görev durumu / üye kontrolü + alan doğrulaması + yeni sürüm satırı
  S->>E: data.submitted (responseHours ile)
  S->>N: İnceleyiciye bildirim gönder
  P->>A: decide(submissionId, PASS/REJECT)
  A->>A: Sahiplik kontrolü + CAS inceleme durumu
  A->>E: data.audit_passed / data.audit_rejected
  A->>N: Gönderene bildirim gönder
```

**Temel Sınıflar**:

| Sınıf | Temel Metotlar | Tam Olarak Ne Yapar |
|---|---|---|
| `TaskService` | `publish` / `close` | Doğrulama → CAS durum geçişi → profil olayına dönüştürme → üyelere bildirim |
| `SubmissionService` | `submit` | Görev/üye/alan doğrulaması → `insertJsonb` yeni sürüm → olay yayınlama → inceleyiciye bildirim |
| `AuditService` | `decide` | Aidiyet doğrulaması → `auditStatus` CAS → `audit` yazma → olay yayınlama → gönderene bildirim |
| `NoticeService` | `notify` | Kullanıcı bazlı iletim, `dedup_key` ile idempotent |
| `ToolProvider` | `tools` / `execute` | "Görev sorgula / yapılacaklarımı sorgula / gönderimleri sorgula / görev oluştur" yeteneklerini AI asistana bağlar |

### 4.4 Risk Kontrolü (risk)

**Tek cümleyle**: Risk olaylarını toplar → risk puanını hesaplar (L0–L4) → dondurulması gerekeni dondurur, doğrulama kodu (CAPTCHA) çıkarılması gerekene doğrulama kodu çıkarır, manuel inceleme gerekeni inceleme kuyruğuna alır.

**Kod konumu**: `backend/ruoyi-modules/ruoyi-risk/src/main/java/com/smartdock/risk/`

#### 4.4.1 Uç Nokta Haritası

| Controller | Temel Yol | Metot Sayısı | Neyi Yönetir |
|---|---|---:|---|
| `RiskDashboardController` | `/risk` | 3 | Pano, risk puanım, belirli kullanıcının risk puanı |
| `RiskEventController` | `/risk` | 2 | Olay listesi/detayı |
| `RiskActionController` | `/risk` | 11 | Müdahale aksiyonları listesi/kaldırma/inceleme, yüksek riskli profil incelemesi |
| `RiskRuleController` | `/risk` | 5 | Kural CRUD ve etkinleştirme/devre dışı bırakma |
| `RiskWhitelistController` | `/risk` | 4 | Beyaz liste |
| `RiskContentConfigController` | `/risk/content-config` | 2 | Otomatik içerik denetimi anahtarı |
| `SensitiveWordController` | `/sensitive-word` | 8 | Hassas kelime sözlüğü |
| `RiskCaptchaController` | `/captcha` | 4 | Doğrulama kodu (CAPTCHA) need/generate/verify/verify-otp |

#### 4.4.2 Ana Akış

```mermaid
flowchart LR
  A["İş Eylemi<br/>giriş / gönderim / dosya reddi"] --> B["RiskEventCollector.record<br/>@Async"]
  B --> C{"Beyaz liste / idempotans anahtarı eşleşti mi?"}
  C -- Evet --> X["Atla"]
  C -- Hayır --> D["risk_event"]
  D --> E["RiskScoreService.assess<br/>Olay puanı ile genel puanın daha katısı"]
  E --> F{"L0–L4"}
  F -- L3/L4 --> G["RiskActionService<br/>Geçici dondurma vb. aksiyonlar"]
  F -- L1–L4 --> H["CaptchaService<br/>CAPTCHA zorluk düzeyi"]
  D --> I["RiskBehaviorSink<br/>→ Profil RISK olayı"]
  J["İçerik Denetimi<br/>ContentModerationService"] --> B
```

**Temel Sınıflar**:

| Sınıf | Temel Metotlar | Tam Olarak Ne Yapar |
|---|---|---|
| `RiskEventCollector` | `record` | `@Async` toplama; beyaz liste/idempotensi/kural ağırlıkları; `risk_event` kaydı; aynı zamanda `RISK` profil davranışını yazar |
| `RiskScoreService` | `assess(userId, ip)` | Olay tipi kural puanı ile genel kümülatif puanı karşılaştırır, `HybridRiskPolicy` daha katı olanı seçer ve L0–L4 üretir |
| `RiskActionService` | `syncAssessment` | Yalnızca L3/L4 için aksiyon alır; önce eski ACTIVE kaydının süresini doldurur, ardından `userId:actionType` benzersiz anahtarıyla idempotent ekleme yapar |
| `CaptchaService` | `generate` / `verify` | L1–L4 zorluk seviyesi; sınamayı Redis'te tutar; L4'te OTP ekler; başarılı olunca tek kullanımlık pass verir |
| `ContentModerationService` | `moderateDetail` | Gönderilen metnin otomatik denetimi; eşleşmede `TASK_CONTENT_RISK` kaydeder; kademeli geçiş anahtarı engellenip engellenmeyeceğini belirler |
| `FileReviewServiceImpl` | `reject` | Dosya incelemesi reddedildikten sonra `FILE_REJECTED` risk olayını tamamlayıcı olarak kaydeder |

**Önemli Noktalar**:

- **İki "profil incelemesi" aynı şey değildir**: `profile_review_queue`, profil motorunun "düşük puan incelemesi"dir; `profile_review` ise risk kontrol tarafının "yüksek riskli profil manuel incelemesi"dir. İsimleri benzese de tabloları ve giriş noktaları farklıdır.
- **Beyaz liste kurallardan önceliklidir**: IP/kullanıcı beyaz listesi eşleştiğinde doğrudan atlanır; böylece şirket içi personelin yanlışlıkla engellenmesi önlenir.

### 4.5 Faturalandırma (ai-billing)

**Tek cümleyle**: Model yapılandırmalarını, fiyatları, kullanımı, cüzdanı, kredileri, hizmet bedellerini ve mutabakatı yönetir; AI her model çağırdığında buraya bir usage kaydı düşülür ve bakiye (veya kredi) tahsil edilir.

**Kod konumu**: `backend/ruoyi-modules/ruoyi-ai-billing/src/main/java/com/smartdock/`

#### 4.5.1 Uç Nokta Haritası

| Controller | Temel Yol | Metot Sayısı | Neyi Yönetir |
|---|---|---:|---|
| `AiConfigController` | `/ai-config` | 29 | Model / sağlayıcı / anahtar / canlılık kontrolü / varsayılan yuva |
| `AiModelPriceController` | `/ai-model-price` | 7 | Model fiyatları |
| `AiPriceController` | `/ai-price` | 2 | Geçerli fiyatlar |
| `AiUsageController` | `/ai-usage` | 5 | Kullanım sorgulama/özet |
| `AiCreditController` | `/ai-credit` | 12 | Kredi paketleri / abonelik / ek paket / hareketler |
| `TenantWalletController` | `/tenant-wallet` | 8 | Cüzdan / bakiye yükleme / kesinti / eşik değerler |
| `TenantWalletLedgerController` | `/tenant-wallet-ledger` | 1 | Cüzdan hareketleri |
| `WalletPaymentOrderController` | `/wallet-payment-order` | 3 | Bakiye yükleme siparişleri |
| `ServiceChargeRuleController` | `/service-charge-rule` | 5 | Hizmet bedeli kuralları |
| `AiDocDomainController` | `/ai-doc-domain` | 5 | Doküman alan adı beyaz listesi |
| `AiFaviconController` | `/ai/favicon` | 1 | Favicon vekili (anonim + IP hız sınırlama) |

#### 4.5.2 Ana Akış: Tek Bir Model Çağrısı Nasıl Ücretlendirilir

```mermaid
sequenceDiagram
  autonumber
  participant M as Model Çağrısı (BillingModelDecorator)
  participant S as AiBillingService
  participant W as TenantWalletService
  participant C as Kredi Servisi
  participant DB as Defter Tabloları

  M->>M: Ön bakiye kapısı / kredi kapısı
  M->>M: Model akışını geçir, usage topla
  M->>S: recordTransactional(...) veya recordTransactionalUnified(...)
  S->>S: İdempotans anahtarı sorgusu + findEffectivePrice + fiyat hesaplama
  alt Yalnızca cüzdan (ön ödemeli katman yok)
    S->>W: deductForAiUsageJoinTx
    W->>DB: tenant_wallet + tenant_wallet_ledger
  else Ön ödemeli öncelikli (iki katman birlikte)
    S->>C: deductTwoLayer
    C->>DB: ai_credit_ledger (+ açık için tenant_wallet_ledger yedeği, yalnızca anahtar açıkken)
  end
  S->>DB: ai_usage (tek kullanım kaydı)
```

**Temel Sınıflar**:

| Sınıf | Temel Metotlar | Tam Olarak Ne Yapar |
|---|---|---|
| `AiBillingService` | `recordTransactional` | İdempotensi sorgusu → geçerli fiyatı alma → ücret hesaplama → aynı işlemde cüzdandan düşme → `ai_usage` ekleme |
| Yukarıdakiyle aynı | `recordTransactionalUnified` / `recordTransactionalUnifiedDetail` | Ön ödemeli katman önceliklidir: aynı işlemde kredi düşer; açık kalan tutar, bakiye yedekleme anahtarı açıksa cüzdandan düşülür (anlık görüntü `walletFallback:true`), aksi halde `fallback_off` / `insufficient` olarak işaretlenir; ön ödemeli katman yoksa doğrudan cüzdan kullanılır |
| `TenantWalletService` | `deductForAiUsageJoinTx` | Koşullu UPDATE ("yalnızca bakiye yeterliyse düş") ve hareket kaydı yazma; yetersiz bakiyede yalnızca iz bırakır, akışı engellemez |
| `AiCreditServiceImpl` | `preGate` / `deduct` | Abonelik / haftalık havuz / ek paket sıkıştırmalı kesintisi (iki üst sınır ölçütünden daha sıkı olanı esas alır, yalnızca her iki taraf da yeterliyse düşer); idempotent hareket kaydı |
| `AiBillingCalculator` | `calculate` | Saf hesaplama: token/çağrı bazlı ücretlendirme, hizmet bedeli, para birimi, fatura anlık görüntüsü |
| `WalletReconcileJob` | `reconcile` | Her gece 02:30'da mutabakat (bakiye ile net hareket tutarı karşılaştırması, hareket zinciri, boş biz_id, asistan faturalandırması, iki katmanlı kapsama, request_id hijyeni); yalnızca uyarı üretir, hesaplara dokunmaz |

**Önemli Noktalar**:

- **İdempotensi anahtarı tüm senaryolarda tam idempotent değildir**: `BillingModelDecorator` anahtarı `ai-assistant:{tenant}:{configId}:{instanceId}:{seq}` şeklindedir ve `instanceId` içerir; yalnızca "aynı abonelik içinde doFinally'nin tekrar tetiklenmesini" önler. Abonelikler arası veya agent yeniden oluşturulduktan sonraki yeniden oynatmalar yeni bir anahtar üretir ve çift kayda yol açabilir. Kod yorumları da bunun bilinen bir kısıt olduğunu kabul eder (`BillingModelDecorator.java:38-41`). Eski dokümanlardaki "idempotensi anahtarı mükerrer kaydı önler" ifadesi tüm senaryoları kapsıyor gibi anlaşılabildiğinden burada düzeltilmiştir.
- **Yetersiz bakiye yanıtı engellemez**: Cüzdan kesintisi başarısız olduğunda yalnızca `walletDeducted:false` işaretlenir ve sohbet devam eder; böylece "bakiye bitti diye sohbetin aniden kesilmesi" önlenir, ancak mutabakat için borç izi bırakılır.

### 4.6 Dosya Güvenliği (file-security)

**Tek cümleyle**: Dosya yüklenmeden önce güvenlik taraması (makro / uzantı gizleme / hassas içerik) yapar, yüklendikten sonra yapılandırmaya göre "muaf / atla / manuel kuyruğa al" kararını verir; onaylanana kadar başkaları dosyayı göremez.

**Kod konumu**: `backend/ruoyi-modules/ruoyi-file-security/src/main/java/com/smartdock/`

#### 4.6.1 Uç Nokta Haritası

| Controller | Temel Yol | Metot Sayısı | Neyi Yönetir |
|---|---|---:|---|
| `FileReviewController` | `/fileReview` | 9 | İnceleme listesi / onaylama / reddetme / yapılandırma / guard istatistikleri ve günlükleri |

#### 4.6.2 Ana Akış: Yükleme → Karar → İnceleme

```mermaid
flowchart TB
  U["Dosya Yükle"] --> G{"FileGuardChecker<br/>Uzantı → Sihirli baytlar → Makro / PDF JS / SVG XSS"}
  G -- Reddet --> R["Hata fırlat, dosya OSS'ye yazılmaz"]
  G -->|"Geç / İnceleme Bekliyor"| O["OSS'ye yükle + sys_oss ekle"]
  O --> E["OssFileUploadedEvent (aynı işlem)"]
  E --> Q{"Değerlendirme Sırası"}
  Q --> Q1["Guard isabeti → PENDING"]
  Q --> Q2["Geri bildirim / asistan kategorisi → EXEMPT (iz kayıtlı)"]
  Q --> Q3["Anahtar kapalı / yönetici / kategori devre dışı → SKIPPED"]
  Q --> Q4["Diğerleri → PENDING"]
  Q4 --> V["Manuel İnceleme"]
  V -- Onayla --> A["CAS approved; avatar geri yazılır"]
  V -- Reddet --> J["CAS rejected + bildirim + risk olayı"]
```

**Temel Sınıflar**:

| Sınıf | Temel Metotlar | Tam Olarak Ne Yapar |
|---|---|---|
| `OssUploadedEventListener` | `onUploaded` | Yükleme ile aynı işlemde; "guard → geri bildirim/asistan muafiyeti → anahtar → yönetici → kategori → PENDING" sırasıyla inceleme kaydı oluşturur |
| `FileReviewServiceImpl` | `approve` / `reject` | Kayıt bazında CAS; onaylandığında avatarı geri yazar; reddedildiğinde bildirim + risk olayı gönderir |
| `FileReviewGateImpl` | `isVisibleToCurrentUser` | Önizleme/indirme/listeleme/silme izin matrisi; silme işlemi inceleme kaydını kademeli olarak kapatır |
| `FileGuardCheckerImpl` | `checkUpload` | Uzantı beyaz listesi → sihirli sayı (magic number) → makro / PDF JS / SVG XSS derin taraması |
| `FileReviewConfigServiceImpl` | `save` | Kiracı düzeyinde anahtarlar, kategoriler, guard modu, beyaz listedeki uzantılar |

**Önemli Noktalar**:

- **Karar sırası değiştirilemez**: Guard eşleşmesi yapılandırma, yönetici veya kategoriye bakmaksızın doğrudan incelemeye girmelidir; geri bildirim/asistan kategorileri PENDING değil, muaftır (EXEMPT).
- **Okuma tarafında da engelleme yapılmalıdır**: İş "inceleme bitti" demekle bitmez; `preview/download/listByIds` çağrılarının tamamı `FileReviewGate` üzerinden geçmelidir, aksi takdirde ossId değerini elde eden biri denetimi aşabilir.

### 4.7 Sistem Yönetimi (system)

**Tek cümleyle**: RuoYi temeli: kullanıcılar, roller, menüler, departmanlar, sözlükler, parametreler, kiracılar, OSS, bildirimler ve izleme. Aynı zamanda "dinamik menüler" ile "kiracı başlatma" süreçlerinin kaynağıdır.

**Kod konumu**: `backend/ruoyi-modules/ruoyi-system/src/main/java/org/dromara/system/`

#### 4.7.1 Uç Nokta Haritası (21 Controller)

| Alt Alan | Controller | Temel Yol |
|---|---|---|
| Kullanıcı / Rol / Menü / Departman / Pozisyon | `SysUserController` / `SysRoleController` / `SysMenuController` / `SysDeptController` / `SysPostController` | `/system/user`, `/system/role`, `/system/menu`, `/system/dept`, `/system/post` |
| Sözlük / Parametre / Bildirim / İstemci | `SysDictTypeController` / `SysDictDataController` / `SysConfigController` / `SysNoticeController` / `SysClientController` | `/system/dict/*`, `/system/config`, `/system/notice`, `/system/client` |
| Kiracı / Paket | `SysTenantController` / `SysTenantPackageController` | `/system/tenant`, `/system/tenant/package` |
| OSS | `SysOssController` / `SysOssConfigController` | `/resource/oss`, `/resource/oss/config` |
| Sosyal / Kişisel Merkez | `SysSocialController` / `SysProfileController` | `/system/social`, `/system/user/profile` |
| Duyuru Portalı | `SysNoticePortalController` | `/announcement` |
| İzleme | `CacheController` / `SysLogininforController` / `SysOperLogController` / `SysUserOnlineController` | `/monitor/*` |

#### 4.7.2 Temel Akışlar: Dinamik Menüler ve Kiracı Başlatma

**Dinamik Menüler** (ön yüz yönlendirmelerinin kaynağı):

```text
sys_menu tablosu
  → SysMenuServiceImpl.selectMenuTreeByUserId(userId)
     Süper yönetici: tüm menüler; Normal kullanıcı: roller + kiracı paketine bağlı menüler
  → buildMenus() ile RouterVo dönüşümü (path/component/meta/hidden/children)
  → GET /system/menu/getRouters
  → Ön yüz permissionStore.generateRoutes() + router.addRoute()
```

**Kiracı Başlatma**:

```text
SysTenantServiceImpl.insertByBo
  → Kiracı oluştur + paket / menüler / roller / sözlükleri başlat
  → TenantCoreProvisioners.runAll(tenantId)
      → ModuleTenantProvisioningHandler (order=0) 5 modül anahtarı satırını ekler (varsayılan hepsi kapalı)
      → AssistantCoreProvisioner varsayılan asistan yapılandırma satırını ekler
      → BillingCoreProvisioner / FileReviewConfigProvisioner varsayılan faturalandırma / dosya inceleme satırlarını ekler
      (Risk modülünün RiskTenantProvisioningHandler bileşeni kendi provisioning kancasını kullanmaya devam eder ve kuralları isteğe bağlı ekler)
```

**Temel Sınıflar**:

| Sınıf | Temel Metotlar | Tam Olarak Ne Yapar |
|---|---|---|
| `SysOssServiceImpl` | `upload` | Önce `FileGuardChecker` çalıştırır, sonra yükler; `sys_oss` ekler + `OssFileUploadedEvent` yayınlar; istisna durumunda telafi olarak nesneyi siler |
| `SysUserServiceImpl` | `insertUser` / `updateUserAvatar` | Kullanıcı ile rol/pozisyon ilişkilendirmesi; tek sütunlu avatar güncellemesi (dosya incelemesi onaylandıktan sonra geri yazılır) |
| `SysTenantServiceImpl` | `insertByBo` | Kiracı oluşturma + paket/menü/rol/sözlük + alan başlatma kancaları |
| `SysMenuServiceImpl` | `selectMenuTreeByUserId` / `buildMenus` | Menü ağacı + RouterVo dönüşümü |
| `SysPermissionServiceImpl` | `getMenuPermission` | Sa-Token yetkilendirme kontrolü için rol yetkileri + menü yetkilerini birleştirir |

#### 4.7.3 Platform Dönüşümü Paylaşılan Bileşenleri ve Uzantı Pazaryeri (2026-12-14)

Platform dönüşümüne ait kodlar için ayrı bir Maven modülü açılmamış; alanlarına göre `ruoyi-system`, `ruoyi-admin` ve `ruoyi-assistant` içine yerleştirilmiştir:

| Paket | Giriş / Anahtar Sınıflar | Açıklama |
|---|---|---|
| `shared.module` | `ModuleController` / `ModuleGateInterceptor` / `ModuleSwitchService` | `/smartdock/module/list`, `/switch`, `/preset`, `/restore-last`; durum `sys_module` içinde, denetim `sys_module_audit` içinde tutulur |
| `shared.deployment` | `DeploymentController` / `DeploymentService` | `/smartdock/deployment`, `PUT /mode`; genel tek satırlı `sys_deployment` (`mode` + `owner_user_id`) |
| `shared.security` | `PwdChangeRequiredInterceptor` / `PwdChangeFlagService` | Zorunlu şifre değiştirme sert geçidi; izin listesi `PwdChangeRequiredPaths` içindedir, bayrak her istekte doğrudan veritabanından okunur |
| `market` | `ExtensionMarketController` / `ExtensionMarketService` / `ExtensionManifestValidator` | `/smartdock/market/*`; katalog `sys_extension`, kaynaklar `sys_extension_source`, kurulumlar `sys_extension_install` içindedir |
| `shared.bootstrap` (admin) | `BootstrapController` / `BootstrapService` | `/auth/bootstrap` ve `/auth/bootstrap/status`; yalnızca varsayılan kiracıda etkin bir süper yönetici yoksa owner oluşturur |
| `assistant.market` | `SkillPackExtensionHandler` / `ConnectorExtensionHandler` | Yetenek paketlerinin / bağlayıcıların yetenek kütüphanesine ve MCP servis tablosuna kurulumunun yan etkileri |

> HTTP uç noktalarının modül aidiyeti, başlangıçta `ModuleEndpointRegistry` tarafından tek tek kaydedilir: iş paketleri paket adına göre eşleştirilirken, `com.smartdock.controller.*` gibi katman öncelikli eski paketler açıkça `@ModuleEndpoint` ile işaretlenmelidir; aidiyet belirlenemezse servis başlatılamaz.

### 4.8 Zamanlanmış Görevler (job)

**Tek cümleyle**: `ruoyi-job` yalnızca SnailJob yürütücü örneklerini (fatura DAG vb.) barındırır ve iş tablosu içermez; gerçek zamanlanmış iş görevleri ilgili iş modüllerinin `@Scheduled` paketlerine dağılmıştır.

#### 4.8.1 Gerçekte Çalışan Zamanlanmış Görevler (assistant Hariç)

| Sınıf.Metot | Zaman | Ne Yapar |
|---|---|---|
| `AnalyticsDailyBackfillJob.backfillRecentDays` | Her gün 00:20 | D-1..D-3 günlük özetlerini geriye dönük doldurur |
| `ProfileOpsJob.refreshSegments` | Her saat :05 | Dinamik segmentleri güncel tutar |
| `ProfileOpsJob.scanReviewSla` | Her gün 09:10 | İnceleme SLA aşımı hatırlatmaları |
| `ProfileOpsJob.scanHealth` | Her saat :15 | Motor sağlık taraması |
| `ProfileRetentionJob.cleanup` | Her gün 03:30 | Olay arşivleme/temizleme, yeniden oluşturma günlüklerinin 30 günlük temizliği |
| `WalletAlertScheduler.scanLowBalance` | Her gün 09:00 | Düşük bakiye uyarısı |
| `CreditAlertScheduler.scanCreditState` | Her gün 09:10 | Kredi süresi dolumu / haftalık havuz / ek paket uyarısı |
| `WalletReconcileJob.reconcile` | Her gün 02:30 | Cüzdan mutabakatı (yalnızca uyarı) |
| `ModelHealthScheduler.patrol` | Her gün 04:00 | Kullanımdaki modellerin canlılık kontrolü |
| `AiProviderAccessServiceImpl.scheduledBalanceRefresh` | Her gün 04:30 | Sağlayıcı anahtarı bakiye yenileme |

#### 4.8.2 SnailJob

`ruoyi-job` içindeki `AlipayBillTask` / `WechatBillTask` / `SummaryBillTask` birer DAG örneğidir; `Test*Job` ise parçalama / yayın / MapReduce örneğidir. **Bunlar iş görevi değildir**; demo kodlarını üretim mantığı sanmayın.

### 4.9 İş Alanları Arasındaki "Gizli Bağlantılar"

Kodu okumadan bu ilişkileri gözden kaçırmak çok kolaydır:

| Gizli Bağlantı | Nasıl Bağlanır |
|---|---|
| Veri Toplama → Profil | `TaskService/SubmissionService/AuditService`, `ProfileEventPublisher.publishQuiet` çağrısı yapar |
| Veri Toplama → Bildirim | `NoticeService`; dosya reddi ve cüzdan uyarıları admin içindeki adapter üzerinden köprülenir |
| Risk Kontrolü → Profil | `RiskBehaviorSinkAdapter`, risk davranışlarını `source=risk` profil olayları olarak yazar |
| Dosya → Risk Kontrolü | Dosya reddi sonrasında `RiskEventCollector.record(FILE_REJECTED)` |
| Dosya → Bildirim | `FileReviewNoticeEvent` → `FileReviewNoticeAdapter` → `NoticeService` |
| Faturalandırma → Bildirim | `WalletAlertEvent` → `WalletAlertNoticeAdapter` → `NoticeService` |
| Profil → Veri Toplama | Segment erişimi `ProfileReachChannel` uygulaması, mission modülündeki `InAppReachChannel` ile sağlanır (uygulama içi bildirim) |
| Asistan → İş Modülleri | `BizToolProvider` SPI: mission/profile/analytics olmak üzere üç sağlayıcı |

---

## 5. Akıllı Ajan Çalışma Zamanı (Bu Yazının Odak Noktası)

> Bu bölüm şu sorulara yanıt verir: "Giriş kutusundan bir mesaj gönderdiğim andan yanıtın ekranda kelime kelime belirmesine kadar araya tam olarak kimler giriyor?" ve "Her bir temel sınıf ve temel metot tam olarak ne iş yapıyor?"

### 5.1 Önce Ayıralım: Hangileri Çerçeveye, Hangileri Bu Depoya Ait?

Kodu ilk kez okuyan pek çok kişi `/agui/run` için Controller sınıfını bulamaz; çünkü **bu depoda değildir**.

| Yetenek | Aidiyet | Tam Konum |
|---|---|---|
| `POST /agui/run/{agentId}` uç noktası | **Çerçeve jar'ı** | `io.agentscope:agentscope-agui-spring-boot-starter:2.1.0-beta2` içindeki `io.agentscope.spring.boot.agui.mvc.AguiRestController` |
| SSE iletimi, SseEmitter, zaman aşımı | **Çerçeve jar'ı** | `AguiMvcController` |
| AGUI protokol orkestrasyonu (context/agent/adapter çözümleme) | **Çerçeve jar'ı** | `AguiRequestProcessor` |
| Agent kayıt defteri, thread oturum önbelleği | **Çerçeve jar'ı** | `AguiAgentRegistry` / `ThreadSessionManager` / `DefaultAgentResolver` |
| ReAct akıl yürütme döngüsü, araç çağırma protokolü | **Çerçeve jar'ı** | `ReActAgent` ve AgentScope core |
| Kimlik/yetki/kota/veritabanı kaydı geçit bekçisi | **Bu depo** | `AssistantRuntimeContextResolver` |
| Agent nasıl monte edilir (model/araç/ara katman) | **Bu depo** | `AssistantAgentFactory` |
| Yetenekler, MCP, iş araçları, HITL, planlama, sıkıştırma, faturalandırma | **Bu depo** | `com.smartdock.assistant.*` |
| Motor olaylarını ön yüzün tanıdığı çerçevelere (frame) dönüştürme | **Bu depo** | `AssistantEventEnricher` |

Bu depodaki `application.yml` içinde yalnızca ilgili üç anahtar yapılandırılmıştır:

```yaml
agentscope:
  agui:
    server-side-memory: true      # Sunucu tarafı oturum önbelleğini etkinleştir
    default-agent-id: smartdock-assistant
```

Yol öneki yapılandırılmadığından gerçek uç nokta doğrudan `/agui/run/{agentId}` olur.

### 5.2 Uçtan Uca Tam Akış Panoraması

```mermaid
flowchart TB
  U["Ön yüz aguiClient<br/>POST /agui/run/smartdock-assistant"] --> F1["AguiAuthStatusFilter<br/>Oturumsuz → gerçek 401"]
  F1 --> F2["AssistantResumeUnlockFilter<br/>Asılı onay kartı → resume=cancelled enjekte et"]
  F2 --> C1["Çerçeve AguiRestController<br/>(starter jar içinde)"]
  C1 --> C2["Çerçeve AguiMvcController<br/>SseEmitter + worker iş parçacığı oluştur"]
  C2 --> C3["Çerçeve AguiRequestProcessor<br/>threadId / runId / agentId ayrıştır"]
  C3 --> R["AssistantRuntimeContextResolver<br/>Oturum / yetki / boyut / anahtar / kota / bütçe / kabul / kayıt"]
  R --> H["AssistantIdentityHolder<br/>Aynı iş parçacığı kimlik köprüsü"]
  R --> A["agentId çözümleme<br/>path > header > forwardedProps > varsayılan"]
  A --> S["ThreadSessionManager<br/>(user, thread) önbelleği"]
  S -- Iskalama --> F["AssistantAgentFactory.createFromLogin"]
  F --> AG["ReActAgent"]
  AG --> D["Model Dekoratör Zinciri<br/>Billing → PII → Memory → Date → Skill → Thinking"]
  AG --> T["Araçlar + Yetki Bağlamı<br/>21 Platform + SPI + MCP"]
  AG --> MW["Ara Katman Zinciri<br/>PlanGate / SkillGate / SkillUsage / Heartbeat / Eviction / Compaction"]
  AG --> ST["agentscope schema<br/>JdbcAgentStateStore"]
  AG --> EN["AssistantEventEnricher<br/>Standart olaylar + CUSTOM çerçeveleri + kalıcılık"]
  EN --> HUB["AssistantRunStreamHub<br/>Yeniden oynatma merkezi"]
  HUB --> SSE["SSE çerçeveleri → Ön yüz"]
```

**Şemayı okuma sırası**: Önce sol üstten sağ alta uzanan ana omurgayı takip edin (istek girişi → geçit bekçisi → agent seçimi → agent çalıştırma → çerçeve üretimi), ardından her düğümün yanındaki bu depoya ait sınıflara dönüp bakın. Aşağıda akışı bu sırayla adım adım inceliyoruz.

### 5.3 Giriş Noktası: Üç Filtre + İki Çerçeve Katmanı

Bir istek `/agui/*` uç noktasına geldiğinde, çerçeve Controller katmanına ulaşmadan önce bu depoya/çerçeveye ait üç filtreden geçer:

| Sıra | Sınıf | Yol | Ne Yapar |
|---:|---|---|---|
| 1 | `AguiAuthStatusFilter` | `engine/core/AguiAuthStatusFilter.java:29` | Yalnızca `/agui/*` isteklerini yakalar; `StpUtil.checkLogin()` başarısız olduğunda (JSON zarfı içinde 401 değil) **gerçek HTTP 401** döndürür |
| 2 | `AssistantResumeUnlockFilter` | `engine/core/AssistantResumeUnlockFilter.java:62` | İstek gövdesinde `resume` yoksa, thread üzerinde bekleyen bir onay kartı varsa ve isteği yapan kişi kartın sahibiyse → otomatik olarak `resume=cancelled` enjekte eder, eski kartı geçersiz kılar ve "eski kartın thread'i zehirlemesini" önler |
| 3 | Sa-Token `SaInterceptor` | `ruoyi-common-security/.../SecurityConfig.java` | Oturum durumunu + `clientId` kontrol eder; **asenkron dispatch isteklerini doğrudan geçirir** (aksi halde SSE ikincil dağıtımlarında tekrar kimlik doğrulaması yapılır ve hatalar büyür) |

Çerçeve tarafı:

| Sınıf | Ne Yapar | Önemli Nokta |
|---|---|---|
| `AguiRestController#runWithAgentId` | JSON gövdesini `RunAgentInput` olarak ayrıştırır ve `AguiMvcController` sınıfına devreder | Anotasyonu `@PostMapping("${agentscope.agui.path-prefix:/agui}/run/{agentId}", produces = TEXT_EVENT_STREAM_VALUE)` şeklindedir |
| `AguiMvcController#handleInternal` | `SseEmitter` oluşturur (varsayılan 600000ms) ve işlemi `Executors.newCachedThreadPool()` havuzuna gönderir | **Hem resolver hem de factory bu worker thread içinde senkron çalışır**; ilerideki `AssistantIdentityHolder` ThreadLocal kullanımının geçerli olabilmesinin ön koşulu budur |
| `AguiRequestProcessor#process` | Önce `resolveRuntimeContext`, ardından `resolveAgentId`, sonra `resolveAgent` ve son olarak `adapter.run` çalıştırır | `threadId`/`runId` istek gövdesinden alınır; agentId öncelik sırası sabittir |

**agentId Öncelik Sırası** (`AguiRequestProcessor.resolveAgentId`):

```text
URL path variable  >  X-Agent-Id header  >  forwardedProps.agentId  >  agentscope.agui.default-agent-id  >  "default"
```

Dolayısıyla `/agui/run/smartdock-assistant` her zaman `smartdock-assistant` seçer; yalnızca `/agui/run` path içermediğinde header / props / varsayılan değerlere bakılır.

### 5.4 Geçit Bekçisi: Adım Adım AssistantRuntimeContextResolver Geçitleri

Bu sınıf, bu depoda Agent hattı üzerindeki **en ağır sınıftır**. Çerçevenin `AguiRuntimeContextResolver` arayüzünü uygular ve her istekte bir kez çalışır.

Dosya: `backend/ruoyi-modules/ruoyi-assistant/src/main/java/com/smartdock/assistant/engine/core/AssistantRuntimeContextResolver.java`

#### 5.4.1 On Kontrol Geçidi (Sırası Değiştirilemez)

| # | Geçit | Metot | Neyi Kontrol Eder | Başarısızlık Dönüşü |
|---:|---|---|---|---|
| 1 | Giriş | `resolve` başlangıcı | Bearer token → `LoginHelper.getLoginUser(token)` | 401 |
| 2 | Asistan yetkisi | Giriş doğrulamasının hemen ardından | `LoginHelper.isSuperAdmin` veya yetki kümesi `*:*:*` / `smartdock:assistant:use` içeriyor | 403 "Rol etkinleştirilmemiş" |
| 3 | Kiracı çözümleme | `resolveTenantId` | Süper yönetici dinamik kiracısı (Redis anahtarı) öncelikli, aksi halde giriş anlık görüntüsü kiracısı | Anlık görüntüye geri döner, engellemez |
| 4 | Girdi boyutu | `inputGuard.validate` | Son user mesajı > 16000 karakter | 400 |
| 5 | Kiracı anahtarı | `configService.assertOpen` | Kiracıda asistanın etkin olup olmadığı | 403; PG hatasında 503 |
| 6 | Kullanıcı devre dışı | `quotaService.assertEnabled` | Kullanıcının bireysel olarak askıya alınıp alınmadığı | 429 |
| 7 | Günlük tur limiti | `dailyQuota.tryTurn` | Kiracı varsayılanına göre (kişisel kota geçersiz kılmaları yalnızca kayıt/gösterim için tutulur; sadece açık "sınırsız" işareti geçerlidir, kiracı acil durdurması yine önceliklidir); kredi modunda atlanır (acil durdurma hariç) | 429/503 |
| 8 | Günlük bütçe | `dailyQuota.checkBudget` | Yalnızca cüzdan kullanımında zorunlu kontrol; abonelik varken yalnızca bakiyeden karşılama anahtarı açıksa kontrol edilir (karşılama mekanizması cüzdanı kullanır) | 429 |
| 9 | Kabul kapısı | `admissionGate.admit` | Redis kayan pencere: kiracı/tüm site çift aktiflik sınırı | 429/503 |
| 10 | Kalıcılık | `persistUserSide` | thread ilk bağlama + run kaydı + user mesajının veritabanına yazılması | Farklı sahip 403; PG arızasında düşük modda devam eder (uzman veya proje çalışma alanı klasörü içeren istekler düşük moda geçmez, 503 döner) |

**Tablo dışında isteği reddedebilen iki nokta daha vardır**: 4. kapıdan sonraki "alt oturum salt okunur" kontrolü (`SubagentReadOnlyGuard.assertNotSubagentThread` — alt ajanın thread'i kök oturum olarak kullanılamaz, 403) ve 7. kapıdan sonra kredi bazlı ücretlendirmedeki "kişisel kredi" kontrolü (`quotaService.assertPersonalCredits`, 429). Bunlar tabloda ayrı birer satır kaplamaz; sorun giderirken gözden kaçırmayın.

**7. kapı neden kredi modunu ayrı ele alır**: Kredi aboneliği olan kiracılarda maliyet kapısı artık "tur sayısı" değil, paket kredisidir; ancak yönetici tur üst sınırını 0 olarak ayarladığında (acil durdurma) isteklerin yine de engellenmesi gerekir. Bu yüzden koşul basitçe atlanmak yerine `!creditsMode || roundLimit <= 0` şeklinde yazılmıştır.

**Hata telafisi**: 7. kapıdan sonraki herhangi bir kapı başarısız olursa, `catch` içinde `refundTurn` az önce düşülen turu iade eder (kredi modunda zaten düşülmediği için iade yapılmaz). Bu ayrıntı, "reddedilen isteklerin kota tüketmemesini" sağlar.

**8. kapı neden bakiyeden karşılama anahtarına bakar**: Kredi abonelikleri başlangıçta "cüzdandan hareket olmaz, bütçe SUM değeri hiç artmaz" varsayımıyla günlük bütçe kontrolünü tamamen atlıyordu; iki katmanlı defter yapısından sonra karşılama anahtarı açıkken eksik tutar cüzdandan düşüldüğü için bu varsayım geçerliliğini yitirir. Bu nedenle koşul `dailyBudgetApplies(limits) = !creditsMode || walletFallback` olarak değiştirilmiştir (`AssistantUserQuotaService` statik metodu; ana zincir, takip sorusu sidecar'ı, otomatik çalıştırma, tur sonrası otomatik hafıza kaydı (`AssistantMemoryAutoService`) ve otomatik hafıza düzenleme (`AssistantMemoryConsolidationService`) olmak üzere beş noktada ortak kullanılır).

#### 5.4.2 On Kapıdan Sonraki "Yan Etkiler"

Kapılardan geçtikten sonra resolver altı iş daha yapar:

1. **Kimlik köprüsü**: `AssistantIdentityHolder.set(user, threadId, runId, workspaceScope)`. Daha sonra çerçeve aynı worker iş parçacığında `agentFactory::createFromLogin` çağrısını yapar ve fabrika kimliği bu ThreadLocal'dan alır; çünkü reaktif iş parçacıklarında Sa-Token bağlamı yoktur.
2. **Oturum düzeyinde Holder yazımı**: düşünme seviyesi `AssistantThinkingTierHolder`, model seçimi `AssistantModelChoiceHolder`, web erişimi `AssistantWebSearchHolder`, soruda otomatik devam etme `AssistantAskPrefHolder`, özerklik `AssistantAutonomyHolder` ve beceriler `AssistantSkillHolder`. Bu değerler **istek bazında** `forwardedProps` üzerinden okunur ve bir sonraki istekte tamamen farklı olabilir. Tek istisna uzmana bağlı oturumlardır: uzman anlık görüntüsünde düşünme seviyesi varsa anlık görüntü esas alınır (`applyExpertThinkTier`) ve istekle gönderilen seviye bunu ezemez (bkz. 5.17).
3. **Uzman bağlama** (Uzman Modu Faz 1; gerçekte 10. kapı `persistUserSide` içinde, kimlik köprüsünden önce gerçekleşir, burada konuya göre birlikte listelenmiştir): İlk mesaj `forwardedProps.expertId` taşıdığında katı biçimde çözümlenir (`ExpertIdParser`; gönderilmiş ancak çözümlenemiyorsa normal oturum gibi çalıştırılmaz, doğrudan 400 döner), ardından kullanıcı mesajıyla birlikte `RunLedgerService.persistUserRound(…, expertId)` içine girer ve aynı işlem içinde oturum satırının `expert_id` alanına yazılır; sonraki her turda uzman oturum satırına göre kurgulanır (bkz. 5.17).
4. **Plan kartı kararını işleme**: `planDecision=confirm/cancel/adjust` → `planSignal.decide`. Eğer confirm kartı alamazsa (eski kart / ikinci tıklama), run koşullu olarak sonlandırılır, tur iade edilir ve 409 "Bu plan kartı zaten işlendi, lütfen yenileyip tekrar deneyin" hatası fırlatılır.
5. **Manuel beceri kullanım istatistiği**: Kullanıcının kapsülden beceri seçmesi de "kullanım" sayılır, `skillUsageService.record`; HITL devam ettirme isteği `resume` taşıdığında mükerrer kayıt yapılmaz.
6. **Önbellek geçersiz kılma kararı**: Model seçimi, özel seçim kapsamı, özerklik veya kiracı kurgu parmak izinden herhangi biri değiştiğinde (eski arayüzde açık web erişimi kapatma da buna dahildir) → `ThreadSessionManager.removeSession("t:<kiracı>:<kullanıcı>", threadId)`, bir sonraki istekte agent yeniden oluşturulur; yetki yüzeyi değiştiğinde ek olarak `markRuleInstallPending` işaretlenir ve fabrikanın yeni kuralları eski oturum state'ine geri yüklemesi sağlanır.

#### 5.4.3 Kolayca Gözden Kaçabilecek Bir Kiracı Kapsamı Farkı

Resolver'ın döndürdüğü `RuntimeContext.userId` değeri `"t:" + tenantId + ":" + userId` şeklindedir ve buradaki `tenantId` **dinamik kiracıdır**; fabrika ise model ve araçları oluştururken `LoginUser.getTenantId()` değerini (giriş anlık görüntüsü kiracısı) kullanır. Süper yönetici kiracı değiştirdiğinde bu ikisi farklı olabilir. Kod yorumlarında bu tercih açıkça belirtilmiştir; Bölüm 9 bunu "çalışma zamanında doğrulanması gereken" bir risk noktası olarak listeler.

### 5.5 Agent Seçimi: Kayıt Defteri + İş Parçacığı Oturum Önbelleği

```mermaid
flowchart LR
  P["AguiRequestProcessor"] --> D["DefaultAgentResolver"]
  D -->|server-side-memory=true| T["ThreadSessionManager"]
  T -->|İsabet| A["Mevcut ReActAgent örneğini yeniden kullan"]
  T -->|Iskalama| R["AguiAgentRegistry.getAgent('smartdock-assistant')"]
  R --> F["AssistantAgentFactory.createFromLogin()"]
  F --> A
```

| Sınıf | Yol | Temel Metotlar | Tam Olarak Ne Yapar |
|---|---|---|---|
| `AssistantAgentConfiguration` | `engine/config/AssistantAgentConfiguration.java:31` | `assistantAgentRegistryCustomizer()` | Çerçeveye tembel fabrika kaydeder: `registerFactory("smartdock-assistant", agentFactory::createFromLogin)` |
| `AguiAgentRegistry` (çerçeve) | starter jar | `registerFactory` / `getAgent` | Factory varsa her seferinde `get()` ile yeni örnek oluşturur; aksi halde singleton'a geri döner |
| `DefaultAgentResolver` (çerçeve) | starter jar | `resolveAgent(agentId, threadId, userId)` | `server-side-memory=true` durumunda iş parçacığı oturum önbelleğini kullanır, aksi halde doğrudan kayıt defterini sorgular |
| `ThreadSessionManager` (çerçeve) | starter jar | `getOrCreateAgent` / `removeSession` | Anahtar olarak `(normalizeUser(userId), threadId)` kullanır; yalnızca ilk seferde veya agentId değiştiğinde oluşturur, aksi halde yeniden kullanır |
| `AssistantIdentityHolder` | `engine/core/AssistantIdentityHolder.java:30` | `set` / `consumeEntry` | ThreadLocal üzerinden tek kullanımlık aktarım; aynı iş parçacığı + 30 saniye geçerlilik süresi doğrular; alınamazsa 401 ile fail-closed davranır |

**Önemli düzeltme**: Eski belgelerde "her yeni oturumda yeni örnek oluşturulur" deniyordu; daha doğru ifade şudur: "**her yeni `(runtimeUserId, threadId)` ilk kez görüldüğünde yeni örnek oluşturulur, sonrasında yeniden kullanılır**." Aynı oturumda art arda mesaj göndermek agent'ı yeniden oluşturmaz; yalnızca önbellek `removeSession` ile geçersiz kılındığında (model/web erişimi/yetki yüzeyi değişimi) veya süreç yeniden başlatıldığında yeniden oluşturulur.

### 5.6 Kurgulama: AssistantAgentFactory'nin 14 Adımı

Dosya: `backend/ruoyi-modules/ruoyi-assistant/src/main/java/com/smartdock/assistant/engine/core/AssistantAgentFactory.java`

İki giriş noktası vardır:

- `createFromLogin()` (L410): Çerçeve supplier'ı tarafından çağrılır; kimliği `AssistantIdentityHolder` üzerinden alır, alamazsa 401 döner.
- `create(LoginUser, threadId)` (L154): Kimlik açıkça parametre olarak geçirilir; otomasyon ve benzeri senaryolarda kullanılır.

Özel `create(...)` (L158) metodunun ana akışı:

| Adım | Ne Yapar | Satır No |
|---:|---|---|
| 1 | `modelFactory.resolveConfigWithUserChoice(tenantId, threadId)`: kullanıcı oturum seçimi → asistan varsayılan yuvası → son kullanılan → arayüz varsayılanı | L161 |
| 2 | Resolver'ın bir sonraki seferde geçersiz kılmayı değerlendirebilmesi için model seçimi/kapsam/web erişimi/özerklik "oluşturma anı referansını" geri yazar | L163-178 |
| 3 | Üç ayrı sorguda yarı yeni yarı eski veri okunmasını önlemek için `assistantConfigService.effective(tenantId)` ile memory/toolGate/compaction tek seferde okunur | L182-186 |
| 4 | `ToolIdentity.from(user)` kimlik anlık görüntüsü (rol kademesi, kiracı, kullanıcı) | L197 |
| 5 | Model dekoratör zincirini içten dışa doğru inşa eder (bkz. 5.7) | L198-227 |
| 6 | `new Toolkit()`, `PermissionContextState.Builder`, oturum çalışma alanı `s/<kiracı>/<kullanıcı>/<thread>` | L228-234 |
| 7 | `autoAllow` yüklemi + `AuditScope` + `AssistantActionLedgerHook` (yazma işlemi denetimi) | L239-244 |
| 8 | `ToolRegistry.registerAll(...)`: 21 platform aracını kaydeder ve **aynı döngüde** ALLOW/ASK kurallarını üretir | L245-260 |
| 9 | `ProviderToolRegistry.registerProviders(...)`: mission/profile/analytics olmak üzere üç SPI sağlayıcısını kaydeder | L265-266 |
| 10 | `McpPilotService.attachEnabled(...)`: etkin MCP araçlarını bağlar; tekil hata yalnızca warn basar, diğerlerini etkilemez | L271-277 |
| 11 | Salt okunur mod kırpması: yalnızca `view_skill` / `load_skill_through_path` / `read_file` + salt okunur SPI + işaretli salt okunur MCP araçlarını bırakır | L283-302 |
| 12 | `AssistantSkillGateMiddleware`: beceri görünürlüğü yetkili filtrelemesi | L308-315 |
| 13 | `ReActAgent.builder()`: sysPrompt, model, stateStore, toolkit, skillWorkDir, permissionContext, 6 ara katman, pending kurtarma | L316-380 |
| 14 | Yetki yüzeyi değişmişse, `replacePermissionContext` yeni kuralları eski oturumun kalıcı state'ine geri yükler | L389-400 |

**13. adımdaki sysPrompt kırpması**: `PromptAssets.filterCheatsheet` + `filterDiscipline`, hızlı başvuru kartında bulunup "gerçekte başarıyla kaydedilmiş araç adları" arasında yer almayan araçları kırpar. Nedeni oldukça somuttur: AgentScope kayıtlı olmayan araçlar için varsayılan olarak ASK uygular; model isteme bakarak var olmayan bir aracı halüsinasyonla çağırırsa ekranda ölü bir kart açılır. Bu nedenle istem ile kayıt yüzeyi aynı kaynaktan beslenmelidir.

**Uzmana bağlı oturumlar nasıl kurgulanır (Uzman Modu Faz 1, 2026-12-21)**: `create(...)` başlar başlamaz önce `resolveExpertSnapshot` çalıştırır — oturum satırındaki `assistant_conversation.expert_id` üzerinden uzmanı alır, `AssistantExpertService.verifySnapshot` yayınlanmış anlık görüntünün sha256 değerini doğrular; doğrulama başarısız olursa canlı satıra geri dönmeden iş istisnası fırlatır. Oturuma uzman bağlı değilse model ve araçlar yukarıdaki 14 adımı tek satır değişmeden izler (yalnızca istemin sonuna oturum klasöründeki `AGENTS.md` bölümü eklenir; aşağıdaki "İstem" maddesine bakın). Anlık görüntü mevcut olduğunda üç noktada akış değişir:

- **Model**: Anlık görüntüde `modelConfigId` yazılmışsa onu kullanır (`modelFactory.resolveConfigById`); yazılmamışsa 1. adımdaki seçim zincirini izler.
- **Araçlar**: 8–11. adımlarda kaydedilen nihai küme ek olarak `ExpertAssemblyPolicy.allowedToolNames` süzgecinden geçer; yalnızca kesişim alınır, sadece azaltma yapılır, ekleme yapılmaz. `readonly` (formdaki "Yalnızca salt okunur") = platform salt okunur koruma listesi `PLATFORM_READ_ONLY_TOOLS` (`view_skill` / `load_skill_through_path` / `read_file` / `grep_files` / `glob_files`) artı iş tarafındaki salt okunur araçlar; `custom` = formda işaretlenen beyaz liste; diğer değerlerde kırpma yapılmaz. 11. adımdaki kiracı salt okunur modu da aynı sabitten beslenir — tüm sitede "salt okunur" kavramının tek bir anlamı vardır.
- **İstem**: `rootSystemPrompt` = temel istem + uzman personası + oturum klasörü kök dizinindeki `AGENTS.md` (salt okunur, en fazla 4KB, sembolik bağlantıları izlemez, `SubagentPrompts.readConventions`). Bu son bölüm **tüm** kök oturumlar için geçerlidir (otomatik okunur); klasörde bu dosya yoksa istem eski sürümle kelimesi kelimesine aynıdır.

### 5.7 Model Dekoratör Zinciri: Altı Katmanlı İç İçe Yapı

```mermaid
flowchart LR
  B["BillingModelDecorator<br/>En dış katman: faturalandırma / bakiye kapısı"] --> P["AssistantPiiModelDecorator<br/>PII maskeleme"]
  P --> M["MemoryInjectModelDecorator<br/>Uzun süreli hafıza (kiracı anahtarı)"]
  M --> D["DateInjectModelDecorator<br/>Bugünün tarihi"]
  D --> S["SkillInjectModelDecorator<br/>Mevcut tur beceri gövdesi"]
  S --> T["ThinkingTierModelDecorator<br/>Düşünme kademesi"]
  T --> O["OpenAIChatModel<br/>Gerçek HTTP isteği"]
```

**Bu diyagram nasıl okunur**: Sol taraf en dış katmandır (istek sınırına en yakın), sağ taraf ise en iç katmandır (modele en yakın). Bir model çağrısı `Billing.stream()` noktasından girer, katman katman `delegate.stream()` üzerinden ilerler ve `OpenAIChatModel` noktasında gerçekten ağa çıkar; dönüşte de yine katman katman dışarı çıkar.

| Sıra (İçten Dışa) | Dekoratör | Tek Cümlelik Görevi | Anahtar / Notlar |
|---:|---|---|---|
| 1 | `ThinkingTierModelDecorator` | `fast/balanced/deep` değerini sağlayıcının yerel `reasoning_effort` veya `thinking.type` parametresine çevirir | `balanced` durumunda enjekte edilmez, sunucu varsayılanı kullanılır |
| 2 | `SkillInjectModelDecorator` | Kullanıcının seçtiği beceri gövdesini system mesajı olarak ekler, yalnızca mevcut turda geçerlidir | Her model çağrısında Holder anlık okunur; seçim kaldırıldığında eklenmez; `visibleTo` kapısından geçer |
| 3 | `DateInjectModelDecorator` | Mesajların sonuna "Bugün YYYY-MM-DD <Gün>" bilgisini ekler | Her turda dinamik bölge; önbellek önekine dokunmaz |
| 4 | `MemoryInjectModelDecorator` | Mevcut turun son kullanıcı sorusuna göre uzun süreli hafızayı sorgular ve system mesajı ekler | Yalnızca kiracıda `memoryEnabled=1` durumunda kurgulanır |
| 5 | `AssistantPiiModelDecorator` | Ağa çıkmadan önce ad/telefon/kimlik belgesi/e-posta verilerini maskeler | Ücretlendirmenin iç katmanındadır; ücretlendirme maskelenmiş metin üzerinden tahmin edilir |
| 6 | `BillingModelDecorator` | Ön bakiye/kredi kapısı; usage toplama; `doFinally` ile hesaba işleme; maliyet biriktirme; Key havuzu raporlaması | En dış katman; başlık/takip sorusu sidecar'ları aynı zinciri paylaşır |

**Ters hatırlanması kolay üç nokta**:

1. **PII, ücretlendirmenin iç katmanındadır**: Modele fiilen gönderilen içerik zaten maskelenmiştir; ücretlendirme dış katmandadır, öncelikle modelin döndürdüğü usage değerini kullanır, eksikse ağa çıkan karakter sayısına göre tahmin yapar.
2. **Beceri, hafızanın iç katmanındadır**: Mesaj sonuna ekleme sırası `[orijinal mesajlar…, hafıza bloğu, tarih bloğu, beceri bloğu]` şeklindedir — önce hafıza eklenir (daha içte), ardından tarih, en son beceri (daha dışta). Dolayısıyla "beceri bölümü en sondadır."
3. **Sidecar'lar da ücretlendirilir**: Başlık üretimi ve takip sorusu üretimi aynı `BillingModelDecorator` yapısını yeniden kullanır; küçük tüketimler de aynı şekilde cüzdan/kredi üzerinden işlenir.

### 5.8 Araç Sistemi: Üç Kaynak Katmanı, Tek Yetki Modeli

#### 5.8.1 Üç Araç Katmanı

```mermaid
flowchart TB
  T["Toolkit<br/>Oturum araç çantası"] --> P["21 Platform Aracı<br/>ToolRegistry.SPECS"]
  T --> S["İş SPI Araçları<br/>ProviderToolRegistry"]
  T --> M["Harici MCP Araçları<br/>McpPilotService"]
  P --> R["PermissionContext<br/>ALLOW / ASK kuralları"]
  S --> R
  M --> R
  R --> E["ReActAgent yürütmesi"]
```

| Katman | Sağlayan | Sayı | Örnekler |
|---|---|---:|---|
| Platform yerleşik | `ToolRegistry.SPECS` | 21 kayıtlı öğe (liste `ToolRegistryGuardTest` ile sabitlenmiştir) | Dosya okuma üçlüsü `read_file` / `grep_files` / `glob_files`; oturum dosyası üçlüsü `write_file` / `edit_file` / `list_files`; belge `doc_toolbox` / `convert_document`; betik çalıştırma `execute` / `job_output`; ayrıca `web_search`, `read_attachment`, `submit_plan`, `ask_user`, `todo_write`, `save_memory`, `view_skill`, `report_blocked_capability`, `search_skill_library`, `dispatch_subagent`, `wait_subagents`. Bunlardan `save_memory` kiracının hafızayı açmış olmasını, `convert_document` belge dönüştürmenin açık olmasını, `execute` / `job_output` çalışma ortamı sağlık kontrolünün üç adımının da yeşil geçmesini, `web_search` kiracının kullanılabilir bir arama key'i yapılandırmış ve oturumda devre dışı bırakmamış olmasını gerektirir; `ask_user` ise yalnızca etkileşimli oturumlarda kaydedilir, aksi halde kaydedilmez |
| İş SPI'ı | `BizToolProvider` uygulayıcıları | 3 sağlayıcı | mission: görev sorgulama / yapılacaklarımı sorgulama / teslimleri sorgulama / görev oluşturma; profile: profil sorgulama / kitle hedefleme / segment özeti / düşük puan incelemesi; analytics: genel bakış / trend / huni / elde tutma / yol / özel |
| Harici MCP | `McpPilotService` ile bağlanır | Dinamik | Yöneticinin yapılandırdığı MCP server araçları; `mcp:<server>` kapısına ve rol kademesine tabidir |

Ayrıca `load_skill_through_path`, **çerçeve beceri ara katmanı** tarafından kaydedilir ve `ToolRegistry.SPECS` içinde yer almaz; bu depo onun için yalnızca bir ALLOW kuralı ekler (`AssistantAgentFactory.java:313-315`).

#### 5.8.2 Üç Yetki Kademesi

| Kademe | Anlamı | Karar Veren |
|---|---|---|
| Rol kademesi | `member` / `admin`; araç `minRole` tanımlar, geçit yalnızca yükseltir, düşürmez | `ToolIdentity.roleLevel` + `ToolRegistry.effectiveMinRole` |
| Kiracı kapısı | `tool_gate` JSON: `off` / `member` / `admin`; `off` doğrudan kayıt dışı bırakır | `AssistantConfigService.effective().toolGate()` |
| Tekil araç davranışı | `ALLOW` doğrudan çalıştırır / `ASK` HITL onayı açar | `PermissionRule` + `PermissionContextState` |

**Tek doğruluk kaynağı**: `ToolRegistry.registerAll`, "araç kaydetme" ile "yetki kuralı yazma" işlemlerini aynı döngüye koyar (L155-180); böylece "araç kaydedildi ama kuralı yok" veya "kural yazıldı ama araç kayıtlı değil" durumları önlenir. `effectiveMinRoleSingle` (L222), araçlar ve beceriler tarafından ortak kullanılan kademe formülüdür: `off=-1`; `member/admin` ile yerleşik eşik arasında `max` alınır; geçersiz değerler yok sayılır.

#### 5.8.3 SPI Sözleşmesi (İş Modülleri Araçları Nasıl Ekler)

`ruoyi-assistant-spi` yalnızca 5 dosyadan oluşur:

```java
public interface BizToolProvider {
    String namespace();                       // Ad alanı, örn. "mission"
    List<BizToolSpec> tools();                // Araç listesi
    BizToolResult execute(BizToolCall call);  // Yürütme
    default void revoke(...) { }              // İsteğe bağlı: geri alma
}
```

`BizToolSpec`; araç adını, görünen adı, açıklamayı, parametreleri, salt okunur olup olmadığını, asgari rolü, gerekli yetki dizgesini ve onay kartı başlığını tanımlar. Yazma sınıfı araçlar varsayılan olarak `ASK` (onay kartı açar), salt okunur araçlar ise varsayılan olarak `ALLOW` değerini alır.

`ProviderToolRegistry.eligibleSpecs` filtreleme zinciri (L165'ten itibaren):

1. Boş ad atlanır;
2. Platform yerleşik aracıyla ad çakışması → **yerleşik önceliklidir**, SPI geri çekilir;
3. Provider'lar arası tekrar → ilk gelen alır;
4. `minRole` yetersiz → atlanır;
5. Yetki dizgesi eşleşmiyor → atlanır.

`BizToolAgentAdapter`, SPI araçlarını AgentScope'un `ToolBase` yapısına köprüler: salt okunur araçlara açıkça geçiş izni verilir; yazma sınıfı araçlar boş bağlam iletir → ASK akışına girer; çalıştırma öncesi ve sonrasında denetim kaydı yazmak için `AssistantActionLedgerHook` çağrılır; yavaş araçlar her 2 saniyede bir `tool_progress` gönderir.

### 5.9 Beceri Sistemi: Üç Katmanlı Depo + Tek Kapı

#### 5.9.1 Üç Katmanlı Depo

```mermaid
flowchart LR
  A["classpath /skills<br/>(yerleşik)"] --> M["Birleştirilmiş Görünüm<br/>Aynı adda üst katman ezer"]
  B["config/skills/{name}/SKILL.md<br/>(dağıtım geçersiz kılması)"] --> M
  C["Veritabanı assistant_skill<br/>(kiracı çevrimiçi katmanı, en yüksek öncelik)"] --> M
  M --> G{"Görünürlük Kapısı<br/>Devre dışı maskesi → minRole → skill:{name} matrisi"}
  G -- Görünür --> V["Model beceri kataloğu / tur içi enjeksiyon / view_skill"]
  G -- Gizli --> X["Çıkarılır"]
```

| Katman | Kaynak | Öncelik | Devreye Girme Şekli |
|---|---|---:|---|
| classpath | `resources/skills/<ad>/SKILL.md` | En düşük | Paketle birlikte yayınlanır |
| Dağıtım dizini | `config/skills/<ad>/SKILL.md` | Orta | Dosya değişikliğinden sonra yeniden başlatma |
| Veritabanı | `assistant_skill` | En yüksek | Yetenek Merkezi'nde kayıttan sonra Redis yayınıyla anında geçersiz kılma + 30 saniyelik yedek mekanizma |

Tek bir beceri gövdesi en fazla **20000 karakter** olabilir; bu sınır aşılırsa kaydetme doğrudan reddedilir. Yerleşik 30 beceri bulunur: 10 yerleşik iş becerisi (`create-mission`, `create-template`, `data-analysis`, `data-reading`, `draft-notice`, `feedback-summary`, `meeting-minutes`, `ppt-outline`, `urge-wording`, `weekly-report`) + 4 belge becerisi (`docx`, `pdf`, `pptx`, `xlsx`) + 16 genel beceri (`brainstorming`, `writing-plans`, `executing-plans`, `systematic-debugging`, `verification-before-completion`, `requesting-code-review`, `receiving-code-review`, `writing-skills`, `grill-me`, `grilling`, `grill-with-docs`, `codebase-design`, `first-principles`, `thinking-pre-mortem`, `thinking-second-order`, `thinking-socratic`). Uzman paketleri bildirimsel olarak içe aktarılır; paket içindeki betikler / hooks hiçbir zaman çalıştırılmaz.

#### 5.9.2 Görünürlük Formülü

`AssistantSkillGateMiddleware.filterVisible` (L55) → `filterVisibleImpl` (L74):

```text
görünür = devre dışı maskesinde değil
      ve roleLevel >= max(beceri frontmatter minRole, araç kapısı skill:<name> kademesi)
```

- `disabledIds` ile eşleşen beceriler **tüm roller** için tamamen maskelenir; süper yönetici bile göremez.
- `skill:<name>` satırlarının semantiği araç satırlarıyla eşyapılıdır: `off` çıkarır; `member`/`admin` yalnızca yükseltir, düşürmez.
- Karar yolu **tamamen bellek içidir, veritabanı sorgulamaz**: nesne oluşturulurken anlık görüntü alınır; resmi temel sınıf `filterVisible` istisnalarını "tamamına izin ver" şeklinde ele aldığından, buradaki istisnalar temel sınıfa fırlatılmamalı ve yerel olarak yakalanmalıdır.

#### 5.9.3 Beceri Gövdesinin Bağlama Girdiği Üç Yol

| Yol | Tetikleyen | Sınıf |
|---|---|---|
| Modelin kendisi alması | Model `load_skill_through_path` çağırır | Çerçeve `DynamicSkillMiddleware` |
| Kullanıcının ilgili turda seçmesi | Composer'da beceri seçimi → `forwardedProps.skillId` | `SkillInjectModelDecorator` |
| Araç yedeği | Model `view_skill` çağırır | `SkillTools` |

Her üç yol da aynı `visibleTo` (L116) kapısından geçer. Beceri kullanım istatistikleri `AssistantSkillUsageMiddleware.onActing` tarafından kaydedilir: yalnızca `TOOL_CALL_RESULT` başarılı olduğunda +1 yazılır; manuel kapsül seçimi resolver tarafından bir kez kaydedilir ve iki taraf arasında tekilleştirme yapılır.

### 5.10 Oturum, Durum ve Run Yaşam Döngüsü

#### 5.10.1 İki Ayrı "Durum" Kümesi

| Durum | Nerede Tutulur | Kim Kullanır | Açıklama |
|---|---|---|---|
| Agent çalışma durumu (mesaj geçmişi, araç durumu, yetki bağlamı) | PostgreSQL `agentscope` şeması | AgentScope çerçevesi | `agentscope_sessions` / `agentscope_snapshots` / `agentscope_store` |
| İş oturumu (oturum listesi, mesajlar, run, geri bildirim, favoriler, hafıza) | `assistant_*` tabloları | Bu depo | Ön yüz sorguları, yönetim sayfası, denetim, ücretlendirme |

**`agentscope` şeması nasıl izole edilir**: `AssistantStateStoreConfig`, DataSource'u `SearchPathDataSource` ile sarmalar: her bağlantı ödünç alındığında önce `SET search_path TO agentscope, public` çalıştırılır, iade edilmeden önce varsayılana geri döndürülür. İş bağlantı havuzunun bundan hiç haberi olmaz. Tablolar migration ile önceden oluşturulur; kod tarafında tablo oluşturulmaz.

#### 5.10.2 Run Yaşam Döngüsü

```mermaid
stateDiagram-v2
  [*] --> RUNNING: resolver run kaydı açar + user mesajını yazar
  RUNNING --> COMPLETED: normal bitiş (koşullu UPDATE)
  RUNNING --> FAILED: model/araç hatası (neden kodu run_issue tablosuna yazılır)
  RUNNING --> INTERRUPTED: kullanıcı durdurdu / bağlantı koptu / takılı kalıp toplandı
  note right of RUNNING: İnsan onayı (HITL) beklenirken RUNNING kalır, yalnızca toplanmadan muaftır
  note right of INTERRUPTED: Takılı kalma = toplayıcı tarafından kesildi (60 sn sıfır olay / 10 dk durgunluk)
```

> Gerçekte yalnızca dört durum vardır: `RUNNING / COMPLETED / FAILED / INTERRUPTED` (`assistant_run.status`, enum değil String). İnsan onayı beklemek bir WAITING durumu değildir — run hala RUNNING durumundadır, yalnızca temizleme muafiyeti uygulanır; "takılı kalma" da ayrı bir durum değildir — temizleyici duraksamış run'ları doğrudan INTERRUPTED durumuna geçirir.

Temel sınıflar:

| Sınıf | Temel Metot | Ne Yapar |
|---|---|---|
| `service/RunLedgerService` | `ensureConversation` | thread ilk bağlama; farklı sahip 403; arşivlenmiş 403 |
| Yukarıdakiyle aynı | `registerRun` | Aynı runId için farklı sahip/kiracı 403; yeni oluşturulup oluşturulmadığını döndürür; tekrar oynatma 409 |
| Yukarıdakiyle aynı | `persistUserRound` | **Tek bir işlemde** thread gönderim kilidi + ensure + register + çift RUNNING kontrolü + user mesajı kaydını tamamlar; anlık PG kopmalarından kaynaklanan boş kabuk oturumları ve eşzamanlı çift akışı önler |
| Yukarıdakiyle aynı | `finishRun` | runId bazında nihai durumu koşullu olarak günceller |
| `query/ConversationQueryService` | `conversationByThread` | thread bazında oturum sorgular |
| `service/MessageWriteService` | `appendUserMessage` / `appendAssistantMessage` | Mesajların veritabanına yazılması; assistant tarafı PII maskelemesinden geçer |
| `service/PurgeService` | `purgeUser` | Yedi tabloluk kullanıcı verisi temizleme işlemi; çerçeve tabloları ve telafi kuyruğu işlem dışındadır |

> Parti 7C (2026-11-20), önceki 698 satırlık `legacy/service/AssistantConversationService` sınıfını tamamen sildi ve yukarıdaki sorumlulukları dört yeni kök servise böldü; o sırada legacy içinde bırakılan `AssistantRunRecorder`, Parti 9 itibarıyla tüm ağacın sıfırlanması kapsamında `engine/persist/AssistantRunRecorder.java` konumuna taşındı.
| `AssistantRunRecorder` | `onEvents` (L385) | Metin/araç/düşünme parçalarını tamponlayıp `assistant_message` içine yazar; RUN_FINISHED öncesinde nihai durumu senkron yazar |
| Yukarıdakiyle aynı | `finalizeBuildFailure` (L794) | Oturum oluşturma başarısız olduğunda 60 saniyelik zombi RUNNING durumunu önlemek için senkron FAILED yazar + turu iade eder |

#### 5.10.3 Çoklu Örnek Semantiği

| Mekanizma | Sınıf | Görevi |
|---|---|---|
| Yapışkan yönlendirme | `AssistantStickyHeaderFilter` | `X-Thread-Id` değerine göre aynı oturumu aynı örneğe sabitler |
| Run sahipliği | `assistant_run.owner_instance` | stop/HITL işlemin başka bir canlı örnekte olduğunu tespit ederse → 409 döner, yenileyerek ilgili örneğe dönülmesini ister |
| Süreç içi önbellek | `ThreadSessionManager` / `AssistantPendingInterruptCache` / `AssistantRunStreamHub` | Tek örnek belleği; süreç yeniden başlatıldığında kaybolur, DB + kurtarma Job'ı ile güvenceye alınır |
| Kurtarma Job'ı | `AssistantRetentionJob` | Askıda kalan run'ları sonlandırır, bayat ASKING durumlarını kurtarır, süresi dolmuş asılı kartları temizler |

### 5.11 Kartlar ve Sinyaller: HITL / Plan / Karşı Soru / TODO / Ek / Sıkıştırma / Kalp Atışı

Bu bölüm, "ön yüz o kartları neden görebiliyor?" sorusunun yanıtıdır.

| Yetenek | Tetikleyici | Çekirdek Sınıf | Ön Ucun Aldığı Çerçeve/Olay |
|---|---|---|---|
| HITL onayı | Araç izni `ASK` | Framework interrupt + `AssistantPendingInterruptCache` | `RUN_FINISHED`, `interrupt` ile birlikte; CUSTOM değil |
| Plan kartı | Model `submit_plan` çağırır | `PlanTools` → `AssistantPlanSignal` | `plan` CUSTOM çerçevesi |
| Plan engelleme | Plan onay bekliyor | `AssistantPlanGateMiddleware` | `tool_denied` CUSTOM çerçevesi |
| Yapılandırılmış netleştirme sorusu | Model `ask_user` çağırır | `AskUserTools` → `AssistantAskUserBridge` | `ask_user` CUSTOM çerçevesi |
| TODO | Model `todo_write` çağırır | `TodoTools` → `AssistantTodoSignal` | `todo` CUSTOM çerçevesi |
| Ek | Ön uç yüklemesinden sonra kaydedilir | `AssistantAttachmentService` | Araç sonucu, ayrı çerçeve üretilmez |
| Sıkıştırma | Bağlam tetikleme eşiğini aşar | `AssistantCompactionMiddleware` | Ayrı çerçeve üretilmez; system ayırıcısı + `assistant_compaction` yazar |
| Kalp atışı | Her 20 saniyede bir | `HeartbeatMiddleware` | `dcs-heartbeat` CUSTOM çerçevesi |
| Maliyet | Tur sonu | `AssistantCostLedger` | `cost_meta` CUSTOM çerçevesi |
| Bellek | Tur sonu | `AssistantMemoryTurnLedger` | `memory_turn` CUSTOM çerçevesi |
| Otomatik tamamlama | Tur sonu | `AssistantEventEnricher` | `auto_done` CUSTOM çerçevesi |
| Akış sürdürme kırpması | attach taşması | `AssistantRunStreamHub` | `dcs-resume-truncated` CUSTOM çerçevesi |

#### 5.11.1 Gerçek HITL Akışı

```mermaid
sequenceDiagram
  autonumber
  participant M as Model
  participant E as AgentScope Motoru
  participant R as AssistantRunRecorder
  participant C as PendingInterruptCache
  participant F as Ön Yüz
  participant U as Kullanıcı
  participant A as /agui/run (sonraki)
  M->>E: Yazma aracını çağır (yetki ASK)
  E-->>R: RUN_FINISHED + interrupt yükü
  R->>C: Asılı kartı thread bazında sakla
  E-->>F: SSE bitiş olayı (interrupt)
  F->>F: HitlDock onay kartını çizer
  U->>F: Onayla / İptal tıkla
  F->>A: Yeni run, resume dizisi tüm interruptId'leri kapsar
  A->>E: Orijinal thread'i sürdür ve devam et
```

Önemli noktalar:

- `AssistantHitlController` **yalnızca `GET /pending` sunar** ve cihaz değişimi/yenileme sonrasında kartları önbellekten yeniden oluşturmaktan sorumludur; onaylama/durdurma işleminden **sorumlu değildir**. Onaylama/durdurma, bir sonraki `/agui/run` içindeki `resume` alanı üzerinden yürütülür (framework HITL kanalı).
- resume, `interruptId` öğelerinin **tamamını kapsamalıdır**, aksi takdirde framework `must-cover` bunu reddeder; ön uç, gösterilmeyen kartları da `cancelled` olarak işaretler.
- Ön uç resume göndermemişse ancak thread üzerinde askıda kart varsa, `AssistantResumeUnlockFilter` eski kartları geçersiz kılmak için `resume=cancelled` enjekte eder.

#### 5.11.2 Plan Kartı: Neden "Onay Olmadan Yazılamaz"

`AssistantPlanGateMiddleware` iki şey yapar:

1. `onReasoning`: Plan onay beklerken araç listesinden **tüm yazma araçlarını çıkarır** (model schema tanımlarını hiç görmez);
2. `onActing`: Aynı grupta `submit_plan` + diğer yazma çağrıları görünürse yazma çağrılarını reddeder ve `tool_denied` yayınlar.

Kullanıcı "Doğrudan Çalıştır / Planı Değiştir / İptal" seçeneğine tıkladığında, ön uç `planDecision` + `planId` değerlerini bir sonraki isteğin `forwardedProps` alanına ekler ve resolver `planSignal.decide` çağrısıyla kapıyı temizler. 30 dakikalık TTL yedek güvence sağlar.

#### 5.11.3 Sıkıştırma: Tetikleme Eşiği Nasıl Hesaplanır

`AssistantCompactionPolicy.deriveTriggerTokens` (L61):

```text
tetiklemeEşiği = max(4000, bağlamPenceresi − min(azamiÇıktı, 21000) − 13000)
```

Örnek: 128K pencere / maksimum çıktı ≥ 21K → `128000 − 21000 − 13000 = 94000`; 200K → 166000.

Önce **mikro sıkıştırma** çalışır: tetikleme eşiğinin %90'ı ile "tetikleme eşiği − 2000" değerlerinden küçük olanı alınır; eski araç sonuçları yer tutucularla temizlenir (son 5 grup korunur; `read_attachment`/`save_memory`/`view_skill`/`read_file` muaftır). Temizleme sonrasında hala yeterli olmazsa tam özetlemeye geçilir ve kuyruk penceresinde son 1 turun orijinal metni korunur (`keepMessages=2`).

**Devre kesici**: Art arda 3 başarısızlık veya 3 adım içinde art arda 3 hızlı yeniden dolum → bu agent örneği artık otomatik sıkıştırma yapmaz. Bunun bedeli, oturumdaki sonraki uzun konuşmaların sağlayıcı pencere sınırına çarpıp hata verebilmesidir; bu, "tekrar tekrar para yakmayı önlemek" için yapılan bir ödünleşimdir. Eski belgelerde yer alan "varsayılan 60000 token, 1/10 koruma (alt sınır 2000)" ifadesi daha önceki bir kurala aittir ve güncelliğini yitirmiştir.

### 5.12 AGUI Olay Protokolü: 28 Standart Tür + 11 Özel Çerçeve

#### 5.12.1 Standart Olaylar (AgentScope 2.1.0-beta2, Toplam 28 Tür)

| Grup | Olaylar |
|---|---|
| Run (3) | `RUN_STARTED`, `RUN_FINISHED`, `RUN_ERROR` |
| Text (4) | `TEXT_MESSAGE_START`, `TEXT_MESSAGE_CONTENT`, `TEXT_MESSAGE_END`, `TEXT_MESSAGE_CHUNK` |
| Tool (5) | `TOOL_CALL_START`, `TOOL_CALL_ARGS`, `TOOL_CALL_END`, `TOOL_CALL_RESULT`, `TOOL_CALL_CHUNK` |
| State / Activity (5) | `STATE_SNAPSHOT`, `STATE_DELTA`, `MESSAGES_SNAPSHOT`, `ACTIVITY_SNAPSHOT`, `ACTIVITY_DELTA` |
| Reasoning (7) | `REASONING_START`, `REASONING_MESSAGE_START`, `REASONING_MESSAGE_CONTENT`, `REASONING_MESSAGE_END`, `REASONING_MESSAGE_CHUNK`, `REASONING_END`, `REASONING_ENCRYPTED_VALUE` |
| Step (2) | `STEP_STARTED`, `STEP_FINISHED` |
| Raw / Custom (2) | `RAW`, `CUSTOM` |

#### 5.12.2 Bu Depoda Eklenen CUSTOM Çerçeveleri

| Çerçeve Adı | Üretim Noktası | Kullanım Amacı |
|---|---|---|
| `plan` | `AssistantEventEnricher.enrich` L120-135 | Plan kartı |
| `tool_denied` | Yukarıdakiyle aynı, L139-147 | Plan kapısı tarafından reddedilen araçlar |
| `ask_user` | Yukarıdakiyle aynı, L151-159; `AssistantAskUserBridge.publishNow` | Yapılandırılmış netleştirme kartı |
| `model_degrade` | Yukarıdakiyle aynı, L163-169 | Modelin varsayılan zincire geri dönüş bildirimi |
| `todo` | Yukarıdakiyle aynı, L173-186 | Oturum TODO listesi |
| `elicitation` | Yukarıdakiyle aynı, L191-200 | MCP elicitation formu |
| `cost_meta` | Yukarıdakiyle aynı, L210-220 | Bu turun tutarı/token sayısı |
| `memory_turn` | Yukarıdakiyle aynı, L226-247 | Bellek enjeksiyonu/güncelleme istatistikleri |
| `auto_done` | Yukarıdakiyle aynı, `enrich` sonundaki "grupta RUN_FINISHED var" bölümü (satır numarası yazılmadı: bu kısım sık değişiyor, satır numaraları daha önce bir kez kaymıştı) | 4. Kademe "Otomatik dosya düzenleme" kapsamında otomatik yürütülen eylemler; kapanış kartı geri alınabilir öğeleri buna göre listeler |
| `dcs-heartbeat` | `HeartbeatMiddleware` L49 | Ön ucun 600 saniyelik watchdog zamanlayıcısını besleyen 20 saniyelik kalp atışı |
| `dcs-resume-truncated` | `AssistantRunStreamHub` L52 | Akış sürdürme saklama penceresi taşma bildirimi |

### 5.13 Agent Tarafı Faturalandırma Zinciri

```mermaid
sequenceDiagram
  autonumber
  participant F as AssistantAgentFactory
  participant B as BillingModelDecorator
  participant S as AiBillingService
  participant L as AssistantCostLedger
  participant E as AssistantEventEnricher
  participant FE as Ön Yüz
  F->>B: En dış dekoratörü kurgula (creditService / keyPool / issueRecorder ile)
  B->>B: Her model çağrısında — maliyeti tahmin et → cüzdan/kredi ön kontrol kapısı
  B->>B: Akışı geçir; usage topla; eksikse karakterden tahmin et (est işaretiyle)
  B->>S: recordTransactional / recordTransactionalCredits
  S-->>B: usage kaydet + cüzdan/kredi düş
  B->>L: accumulate(runId, tokens, yuan)
  E->>L: RUN_FINISHED öncesi take(runId)
  E-->>FE: cost_meta CUSTOM çerçevesi
```

Ayrıntılar için bkz. 4.5. Agent tarafında yalnızca iki ek unsur vardır:

1. **Ön kontrol kapısı**: Yalnızca cüzdan modunda bakiye ≥ `max(0.01, eşik, turTahmini)` olmalıdır; ön ödemeli katmanda yeterli kredi bulunmalıdır, eksik kısım ise bakiye yedekleme anahtarı açık olduğunda kullanılabilir cüzdan bakiyesine göre değerlendirilir (iki katmanlı defter mutabakatından sonra cüzdandan gerçekten kesinti yapılabilir).
2. **Maliyet rozeti**: `AssistantCostLedger` runId bazında biriktirilir, `cost_meta` yalnızca gösterim amaçlıdır; ön uç kendi başına fiyat hesaplamaz.

### 5.14 Otomasyon: AGUI Dışından Geçen Yan Yol

`AssistantAutomationController` "zamanlanmış/tetiklemeli otomatik görevleri" yönetir, yürütme giriş noktası ise `AutomationRunner`:

```text
AutomationRunner.run
  → agentFactory.createReadOnly(user, threadId, seçili salt okunur MCP'ler)
  → agent.call(prompt, ctx).block(RUN_TIMEOUT)
```

`/agui/run` üzerinden **geçmez**, SSE yoktur ve ön uç etkileşimi bulunmaz. Salt okunur kurulum; `ask_user` / `submit_plan` / `todo_write` / `save_memory` gibi etkileşim/yazma araçlarını kırpar, yalnızca `view_skill` / `load_skill_through_path` / `read_file` + salt okunur SPI + açıkça işaretlenmiş salt okunur MCP araçlarını bırakır. Gözetimsiz çalıştığı için onay kartı açılamaz.

### 5.15 Sorun Giderme Rehberi: Neden "Ajanımda Belirli Bir Yetenek Yok"

Bu sırayla kontrol edildiğinde sorun büyük ölçüde tespit edilebilir:

1. **Rol**: `smartdock:assistant:use` var mı? Yoksa → sohbet giriş noktasına bile erişilemez.
2. **Kiracı aktivasyonu**: `assistant_config` içinde ilgili kiracı etkinleştirilmiş mi? Değilse → 403 "Etkinleştirilmedi".
3. **Kullanıcı durumu**: `assistant_user_quota` değeri `disabled=1` mi? Günlük tur/bütçe sınırı aşıldı mı?
4. **Model yapılandırması**: `ai_config` içinde kullanılabilir bir CHAT satırı, kiracı aidiyeti, CNY ve etkin durum var mı? Kullanıcının kendi seçimi izin verilen aralıkta mı?
5. **Sağlayıcı Key'i**: `ai_provider_access` / ortam değişkeni kullanılabilir mi? Key havuzu soğuma süresinde mi?
6. **Araç kapısı**: `tool_gate` JSON'unda ilgili araç `off` / `admin` durumunda mı?
7. **Beceriler**: frontmatter `minRole`, `skill:<name>` matrisi ve `disabled` maskesi arasından en kısıtlayıcı olanı uygulanır.
8. **Web erişimi**: `web_search` için oturum anahtarı + kiracı arama Key'i + günlük kota gerekir; üçü de zorunludur.
9. **MCP**: server etkin mi, `mcp:<server>` kapısı izin veriyor mu, bağlama başarısız oldu mu (başarısızlık yalnızca warn üretir, oturumu engellemez).
10. **Önbellek**: Model/araç kapısı/beceri değişiklikleri bir sonraki istekte geçerli olur; beceri gövdesi ve düşünme seviyesi her istekte okunur, önbellek beklenmez.

Yönetim sayfasında özel bir tanılama uç noktası bulunur: `GET /assistant/capability/panorama` (`AssistantCapabilityPanoramaController`); mevcut kiracı için kullanılabilir modelleri, araçları ve anahtar yüzeyini çıktı olarak verir.

### 5.16 Çekirdek Sınıflar / Çekirdek Metotlar Ana Tablosu (En Sık Başvurulan Üç Tablo)

> Bu bölüm, belgenin en çok "başvuru kılavuzu" niteliği taşıyan kısmıdır. "Giriş ve Kurulum → Modeller ve Araçlar → Oturumlar ve Kartlar" şeklinde üç grup halinde düzenlenmiştir. Satır numaraları `0a5a11a` temel alınarak verilmiştir.

#### Tablo A: Giriş, Kurulum ve Dışa Giden Olaylar

| Sınıf | Dosya:Satır | Tek Cümlelik Sorumluluk | Çekirdek Metotlar | Tam Olarak Ne Yapar | Kaldırılırsa Ne Olur |
|---|---|---|---|---|---|
| `AguiRestController` (Framework) | starter jar | AGUI HTTP giriş noktası | `runWithAgentId` | Body'yi ayrıştırır, MVC controller'a devreder; `POST /agui/run/{agentId}` | Sohbet uç noktası olmaz |
| `AguiMvcController` (Framework) | starter jar | SSE aktarımı | `handleInternal` | `SseEmitter` oluşturur, worker iş parçacığında processor çalıştırır, çerçeve çerçeve SSE yazar | Akışlı çıktı olmaz |
| `AguiRequestProcessor` (Framework) | starter jar | Protokol orkestrasyonu | `process` / `resolveAgentId` | context ayrıştırır → agentId seçer → agent seçer → adapter oluşturur → run | Protokol başlatılamaz |
| `AssistantRuntimeContextResolver` | `engine/core/AssistantRuntimeContextResolver.java:68` | Kimlik/kabul/kalıcılık bekçisi | `resolve` | 10 kapı + kimlik köprüsü + Holder + önbellek geçersiz kılma | Kimlik doğrulama, kota ve kayıt olmaz; korumasız çalışıp para yakar |
| `AssistantIdentityHolder` | `engine/core/AssistantIdentityHolder.java:30` | Aynı iş parçacığı kimlik köprüsü | `set` / `consumeEntry` | Tek kullanımlık ThreadLocal aktarımı; aynı iş parçacığı + 30 sn geçerlilik; alınamazsa 401 | Fabrika kimliği alamaz, oturum oluşturma başarısız olur |
| `AssistantAgentConfiguration` | `engine/config/AssistantAgentConfiguration.java:31` | Agent fabrikasını kaydeder | `assistantAgentRegistryCustomizer` | `registerFactory("smartdock-assistant", ...)` | `/agui/run/smartdock-assistant` agent bulamaz |
| `AguiAgentRegistry` (Framework) | starter jar | Agent kayıt defteri | `registerFactory` / `getAgent` | Factory önceliklidir, her seferinde yeni örnek üretir; aksi halde singleton | Seçilebilir agent olmaz |
| `ThreadSessionManager` (Framework) | starter jar | Oturum düzeyinde agent önbelleği | `getOrCreateAgent` / `removeSession` | `(user, thread)` ilk seferde oluşturulur, sonrasında yeniden kullanılır | Her turda yeniden oluşturulur, durum ve maliyet kontrolden çıkar |
| `AssistantAgentFactory` | `engine/core/AssistantAgentFactory.java:158` | Genel Agent kurulumu | `create` / `createFromLogin` | Model yapılandırması → dekoratörler → araçlar → ara katmanlar → ReActAgent | Agent olmaz |
| `AssistantEventEnricher` | `engine/core/AssistantEventEnricher.java:68` | Olay çevirisi/zenginleştirme | `enrich` | Veritabanına yazma, CUSTOM çerçeveleri, düşünme filtreleme, tekrar oynatma havuzunu besleme | Ön uç planları/maliyetleri/kartları göremez, geçmiş kaydedilmez |
| `AssistantRunRecorder` | `engine/persist/AssistantRunRecorder.java:385` | Run/mesaj kalıcılığı | `onEvents` / `finishRun` / `finalizeBuildFailure` | Metin/araç/düşünme bölümlerini kaydeder; son durumu senkron yazar; hata kapanışını oluşturur | Mesaj geçmişi ve son durum olmaz, tur iadesi yapılamaz |
| `AssistantRunStreamHub` | `engine/core/AssistantRunStreamHub.java:94` | Run tekrar oynatma havuzu | `accept` / `bridge` / `attach` | 4096 çerçevelik halkasal pencere; attach önce geçmişi oynatır sonra canlı devam eder; bağlantı kopması yalnızca izleyiciyi düşürür | Yenileme/cihaz değiştirme sonrasında izlemeye devam edilemez |

#### Tablo B: Modeller, Araçlar, Beceriler ve Ara Katmanlar

| Sınıf | Dosya:Satır | Tek Cümlelik Sorumluluk | Çekirdek Metotlar | Tam Olarak Ne Yapar | Kaldırılırsa Ne Olur |
|---|---|---|---|---|---|
| `AssistantModelFactory` | `infrastructure/AssistantModelFactory.java:118` | Model seçimi + model oluşturma | `resolveConfig` / `resolveConfigWithUserChoice` / `buildModel` | Kullanıcı seçimi → asistan varsayılanı → son kullanılan → arayüz varsayılanı; `OpenAIChatModel` oluşturur | Çağrılacak model olmaz |
| `ThinkingTierModelDecorator` | `engine/core/ThinkingTierModelDecorator.java:26` | Düşünme seviyesi çevirisi | `stream` | `fast/balanced/deep` → `reasoning_effort` / `thinking.type` | Seviye ayarı etkili olmaz |
| `SkillInjectModelDecorator` | `engine/core/SkillInjectModelDecorator.java:24` | Mevcut tur beceri enjeksiyonu | `stream` | Seçilen beceri gövdesini sona ekler; görünürlük kapısından geçirir | Manuel beceri seçimi geçersiz kalır |
| `DateInjectModelDecorator` | `engine/core/DateInjectModelDecorator.java:32` | Tarih çapası | `stream` | "Bugün..." bilgisini ekler | Model bugünün tarihini bilmez |
| `MemoryInjectModelDecorator` | `engine/core/MemoryInjectModelDecorator.java:38` | Uzun süreli bellek enjeksiyonu | `stream` | Son soruya göre belleği sorgular, system mesajı ekler | Bellek devreye girmez |
| `AssistantPiiModelDecorator` | `engine/security/AssistantPiiModelDecorator.java:23` | Dışa giden veri maskeleme | `stream` | Ad/telefon/kimlik/e-posta verilerini blok bazında maskeler | Ham PII dış ağa çıkar |
| `BillingModelDecorator` | `infrastructure/BillingModelDecorator.java:216` | Faturalandırma | `doStream` / `record` | Ön bakiye kapısı; usage toplar; deftere işler; maliyeti biriktirir | Ücret düşülmez, usage kaydedilmez |
| `ToolRegistry` | `engine/core/ToolRegistry.java:155` | Platform araçları tek kayıt noktası | `registerAll` / `effectiveMinRoleSingle` | 21 aracı role/kapıya göre kaydeder, aynı döngüde izin kurallarını yazar | Tüm platform araçları kaybolur |
| `ProviderToolRegistry` | `engine/core/ProviderToolRegistry.java:112` | SPI araç kaydı | `registerProviders` / `eligibleSpecs` | Provider'ları toplar, filtreleyip köprüleyerek kaydeder, ALLOW/ASK yazar | İş araçlarının tamamı kullanılamaz |
| `BizToolAgentAdapter` | `engine/core/BizToolAgentAdapter.java:32` | SPI → motor aracı | `doExecute` / `checkPermissions` | Salt okunura izin verir, yazma için ASK uygular, denetim ve ilerleme bildirimi yapar | SPI araçları çalıştırılamaz |
| `AssistantSkillGateMiddleware` | `engine/core/AssistantSkillGateMiddleware.java:55` | Beceri görünürlük otoritesi | `filterVisible` / `visibleTo` | Devre dışı maskesi + minRole + matris | Beceriler herkese görünür olur |
| `AssistantSkillUsageMiddleware` | `engine/core/AssistantSkillUsageMiddleware.java:58` | Beceri kullanım istatistikleri | `onActing` | Yalnızca başarılı kullanımda +1 artırır; manuel kapsülleri tekilleştirir | Kullanım sayısı sürekli 0 kalır |
| `AssistantPlanGateMiddleware` | `engine/core/AssistantPlanGateMiddleware.java:78` | Onay bekleyen plan yazma kapısı | `onReasoning` / `onActing` | Yazma araçlarını çıkarır; aynı gruptaki yazma çağrılarını reddeder | Onay olmadan yazma yapılabilir |
| `HeartbeatMiddleware` | `engine/core/HeartbeatMiddleware.java:49` | Akış katmanı kalp atışı | `withHeartbeat` | Her 20 saniyede bir `dcs-heartbeat` gönderir | Sessiz dönemlerde ön uç bağlantının koptuğunu sanır |
| `AssistantCompactionMiddleware` | `engine/core/AssistantCompactionMiddleware.java:82` | Otomatik sıkıştırma | `onReasoning` / `microcompact` | Mikro sıkıştırma → tam özet → ayırıcı/denetim kaydı yazar; hatada devre keser | Bağlam pencere sınırını aşar |

#### Tablo C: Oturumlar, HITL, Beceri Deposu, Faturalandırma ve Otomasyon

| Sınıf | Dosya:Satır | Tek Cümlelik Sorumluluk | Çekirdek Metotlar | Tam Olarak Ne Yapar | Kaldırılırsa Ne Olur |
|---|---|---|---|---|---|
| `RunLedgerService` | `service/RunLedgerService.java:58` | Oturum/run kalıcılığı | `ensureConversation` / `registerRun` / `persistUserRound` / `finishRun` | İlk bağlama, kayıt, tek işlemde user turu kaydı, son durum | Oturum geçmişi olmaz |
| `ConversationResumeService` | `service/ConversationResumeService.java:39` | Akış sürdürme kontrolü | `prepare` | En son RUNNING durumundaki run'ı sorgular; sürdürülebilirse attach olur, değilse yoklama yapar | attach uç noktası işlevsiz kalır |
| `AssistantHitlController` | `controller/AssistantHitlController.java:48` | Askıdaki kart sorgusu | `pending` | Aidiyet doğrulaması + önbellekten yeniden oluşturma; örnekler arası 409 | Yenileme sonrasında onay kartı kaybolur |
| `AssistantPendingInterruptCache` | `engine/persist/AssistantPendingInterruptCache.java:59` | Askıdaki kart önbelleği | `store` / `peek` / `clear` | thread bazında interrupt kartlarını saklar | Cihaz değiştirildiğinde kurtarılamaz |
| `AssistantAskUserController` | `controller/AssistantAskUserController.java:49` | Netleştirme yanıtı | `answer` / `snooze` | Bağımsız uç noktadan yanıtlar, run RUNNING durumunda kalır | Netleştirme kartı gönderilemez |
| `AssistantStateStoreConfig` | `engine/config/AssistantStateStoreConfig.java:39` | Agent durum depolaması | `assistantStateStore` | DataSource sarmalar, `search_path=agentscope,public` | İstekler arasında durum kaybolur |
| `AssistantSkillSource` | `engine/core/AssistantSkillSource.java:88` | Üç katmanlı beceri deposu | `repositories` / `all` | classpath → config → DB birleştirmesi yapar | Yalnızca yerleşik beceriler kalır |
| `DatabaseSkillRepository` | `engine/core/DatabaseSkillRepository.java:55` | Çevrimiçi beceri katmanı | `getAllSkills` / `disabledIds` | Kiracı beceri satırlarını okur; 30 sn TTL; bozuk satırları atlar | Yetenek Merkezi'ndeki beceri değişiklikleri geçerli olmaz |
| `AiBillingService` | `../ruoyi-ai-billing/.../AiBillingService.java:156` | Faturalandırma defter kaydı | `recordTransactionalUnified` / `recordTransactionalUnifiedDetail` | İdempotans → fiyat hesaplama → ön ödemeli katman/cüzdan iki katmanlı düşüm → usage ekleme | Deftere kayıt düşülmez |
| `AutomationRunner` | `service/AutomationRunner.java:210` | Gözetimsiz yürütme | `run` | Salt okunur kurulum + `agent.call().block()`, AGUI üzerinden geçmez | Otomasyon çalışmaz |
| `AssistantExpertService` / `AssistantExpertWriteService` | `service/AssistantExpertService.java`, `service/AssistantExpertWriteService.java` | Uzman okuma/yazma | `listExperts` / `detail` / `verifySnapshot`; `create` / `update` / `review` / `toggle` | Role göre görünürlük; durum makinesi + iyimser kilitleme + inceleme günlüğü aynı işlemde | Uzman listesi boş kalır, inceleme başarısız olur |
| `ExpertAssemblyPolicy` | `support/ExpertAssemblyPolicy.java` | Uzman kurulumu | `allowedToolNames` / `composeSystemPrompt` | Salt okunur = platform salt okunur koruma listesi; özel = beyaz liste kesişimi | "Yalnızca salt okunur" seçilse bile tüm araçlar verilir |

### 5.17 Uzmanlar: Oturum Düzeyinde Uzman Yapılandırması + Aynı Kiracı İçinde İncelemeli Paylaşım (Uzman Modu Faz 1, 2026-12-21)

**Uzman nedir**: Yeniden kullanılabilir bir ajan yapılandırmasıdır—persona (sistem istemi), araç kapsamı (Yalnızca salt okunur / Özel beyaz liste / Tümü), isteğe bağlı model yapılandırması ve düşünme seviyesi, kategori / etiketler / örnek sorular. Bir oturum bir uzmana bağlandığında, tüm oturum **incelemeden geçtiği anda dondurulan anlık görüntüye** göre kurulur (bkz. 5.6). Bu yapı, "görev devri için kullanılan alt ajanlardan" tamamen ayrıdır: uzmanlar bağımsız `/assistant/subagent/experts` arayüz önekini kullanır ve görev devri kataloğuna girmez; mevcut `/defs/**` yalnızca `publish_status IS NULL` satırlarını tanır.

**Veri** (`backend/script/sql/migration/20261221_expert_autoread.sql` taşıması, tekrar çalıştırılabilir; temel şema ile dağıtım SQL'i senkronizedir):

- `assistant_subagent_def` yeniden kullanılır: `publish_status` alanı boş olmayan satırlar uzmandır (`draft` / `pending` / `shared` / `rejected` / `disabled`) ve buna 11 sütun eklenmiştir—`category`, `tags`, `quick_prompts`, `publish_status`, `owner_id`, `source_kind` (`manual` / `builtin`), `version` (gösterim sürümü, iyimser kilit değil), `published_snapshot`, `snapshot_sha256`, `lock_version` (iyimser kilit) ve `published_at`.
- `assistant_conversation.expert_id`: bu oturumda kullanılan uzman; oturum oluşturulurken bir kez yazılır (henüz mesaj gönderilmemiş boş bir taslağa sonradan bir kez bağlanabilir), sohbet resmen başladıktan sonra bir daha değiştirilemez.
- `assistant_expert_review`: yalnızca ekleme yapılan inceleme / etkinleştirme-durdurma günlüğü (`submit` / `withdraw` / `approve` / `reject` / `enable` / `disable`, tümü işlemi yapan kişiyi içerir; neden yalnızca "Reddedildi" satırında, o anki anlık görüntü hash değeri ise yalnızca "Onaylandı" satırında bulunur).

**Durum makinesi** (`support/ExpertStateMachine.java`, saf fonksiyon; geçersiz geçişlerin tamamı 409 döndürür ve hata metni Çince durum adlarını içerir):

```
draft ──gönder──▶ pending ──onayla──▶ shared ──devre dışı──▶ disabled
  ▲                 │ │                                         │
  │                 │ └─reddet (gerekçe zorunlu)─▶ rejected     └─etkinleştir─▶ shared (anlık görüntü değişmez, yeniden inceleme yok)
  └───geri çek──────┘                     rejected ──yeniden gönder──▶ pending
shared / disabled ──düzenle ve kaydet──▶ pending (yayınlanan anlık görüntü değişmez)
```

Silme işlemi yalnızca `draft` / `rejected` için geçerlidir (yumuşak silme).

**Oturuma uzman nasıl bağlanır**:

1. Yeni bir görevin ilk mesajı `forwardedProps.expertId` taşır. Boş = taşınmamış; taşınmış ancak ayrıştırılamıyorsa → 400 "Uzman parametresi geçersiz, lütfen yeniden uzman seçin" (`ExpertIdParser`, sessizce normal oturum olarak işlenmez).
2. `AssistantRuntimeContextResolver.persistUserSide` → `RunLedgerService.persistUserRound(…, expertId)`, kullanıcı mesajını kaydeden aynı işlem içinde oturum satırının `expert_id` alanını yazar. Bağlamadan önce `AssistantExpertService.bindExpert` kontrolünden geçer: aynı kiracıya ait, `shared`, silinmemiş ve anlık görüntüsü mevcut olmalıdır; aksi takdirde 400 "Bu uzman artık kullanılamıyor, lütfen yeniden seçin" döner. Oturum zaten başka bir uzmana bağlıysa → 409 "Oturuma bağlı uzman değiştirilemez, lütfen yeni bir oturum açın"; daha önce mesaj gönderilmiş bir oturuma sonradan uzman eklenirse → 409 "Lütfen uzman seçmeden önce yeni bir oturum açın"; henüz mesaj gönderilmemiş boş bir taslağa sonradan bağlama yapılabilir (`ConversationDraftService.applyExpertBinding`—eşzamanlı ilk oluşturma yarışında başka bir istek önce davrandığında yeniden okunan satır da aynı doğrulamadan geçer).
3. Sonraki her turda `AssistantAgentFactory.create`, oturum satırındaki `expert_id` üzerinden anlık görüntüyü alarak kurulumu yapar. Bir uzmanın devre dışı bırakılması zaten bağlanmış oturumları etkilemez (`verifySnapshot` yalnızca anlık görüntü hash değerini doğrular, yayın durumuna bakmaz); uzman satırı yumuşak silindikten sonra bile ona bağlı eski oturumlar normal şekilde devam eder—`verifySnapshot` silinmemiş satırlarda bulamazsa yalnızca geçmiş oturumlar için yumuşak silinmiş satırları da kapsayarak tekrar arar (yeni bağlamalar `bindExpert` üzerinden geçer, yumuşak silinmiş satırlar buradan geçemez); yalnızca satır gerçekten bulunamadığında (mevcut değilse / başka kiracıya aitse) "Uzman yapılandırması mevcut değil, oturuma devam edilemiyor" hatası verilir.
**Çalışma zamanında birleştirme**: Her mesaj `AssistantRuntimeContextResolver.resolve` noktasına girip kabul kapısından geçtikten, günlük tur hakkı düşüldükten ve kullanıcı mesajı ile RUNNING durumundaki run kaydedildikten sonra `applyExpertThinkTier`, bağlı uzmanın anlık görüntüsünü bir kez okur; kademe için bu anlık görüntü esas alınır ve sonraki birleştirme parmak izinin yeniden kullanması için aktarılır. Anlık görüntü okunamazsa önce mevcut run koşullu olarak sonlandırılır ve günlük tur iade edilir, ardından hata mesajı kullanıcıya iletilir (iş istisnalarında orijinal mesaj; veritabanı arızaları 503 "Uzman yapılandırması geçici olarak kullanılamıyor, lütfen daha sonra tekrar deneyin" hatasına dönüştürülür; sonlandırma işleminin kendisi de başarısız olursa yalnızca günlük kaydı düşülür ve mevcut run arka plan toplayıcısına bırakılır); oturum satırı okunurken veritabanı hatası oluşursa uzman bağlanmamış gibi devam edilir ve varsayılan oturum davranışı değişmez. Birleştirme parmak izi (`currentAssemblyFingerprint`) ile fabrika inşa tarafı (`AssistantAgentFactory.create`) aynı formülü kullanır: kiracı yapılandırması + bu turda fiilen geçerli olan model penceresi (uzman bir model sabitlediyse uzmanınki kullanılır) + internet erişimi kullanılabilirlik biti + modül sürümü + uzman anlık görüntü bölümü (`ExpertAssemblyPolicy.assemblyKey`, yalnızca birleştirmeye katılan alanlar alınır ve sha256 özetine sıkıştırılır); anlık görüntü bölümü değiştiğinde (yeniden inceleme onaylanıp yeni sürüm çıktığında), ona bağlı oturumun bir sonraki mesajında tüm grup yeniden oluşturulur. Agent oluşturulurken araçlar anlık görüntüye göre kırpılır (`ExpertAssemblyPolicy`); özel beyaz listeye sahip uzmanlarda kendi kendine beceri okuma özelliği bulunmaz (`AssistantSkillGateMiddleware` yapıcısının beşinci parametresine false geçilir: beceri okuma aracı kaydedilmez ve beceri dizini eklenmez).

**Kim ne yapabilir**:

| İşlem | Arayüz | Yetki ve Doğrulama |
|---|---|---|
| Listeleme | `GET /assistant/subagent/experts` (`AssistantSubagentController` içinde) | `smartdock:assistant:use`; normal üyeler yalnızca `shared` kayıtlarını alır ve sahip bilgisi döndürülmez; düzenleme yetkisi olanlar mevcut kiracıdaki tüm kayıtları alır |
| Detay | `GET …/experts/{id}` | `smartdock:assistant:use`; üyeler yalnızca `shared` kayıtlarını görebilir, tam persona metni ve araç beyaz listesi gibi özel alanlar null döner; tam veriyi yalnızca yazar ve düzenleme yetkisi olanlar alır (inceleyiciler tam veriyi detay arayüzünden değil, inceleme arayüzünün yanıt paketinden alır) |
| Oluşturma / Etkinleştirme-Durdurma / Toplu Etkinleştirme-Durdurma | `AssistantExpertController` | Kimin oluşturduğuna bakılmaksızın yalnızca düzenleme yetkisi (`smartdock:assistant:subagent:edit`) yeterlidir |
| Düzenleme / Gönderme / Geri Çekme / Silme | `AssistantExpertController` | Düzenleme yetkisi + sahiplik doğrulaması: yalnızca yazar veya yönetici değiştirebilir; ön tanımlı uzmanları yalnızca yönetici değiştirebilir ve bunlar silinemez; silme işlemi yalnızca Taslak / Reddedildi durumundakilere açıktır |
| İnceleme (Onaylama / Reddetme) | `POST …/experts/{id}/review` | `smartdock:assistant:expert:review` (platform yöneticilerinde varsayılan olarak bulunur); sahiplik doğrulaması yapılmaz |
| İnceleme Kayıtları | `GET …/experts/{id}/reviews` | İnceleyici veya yazar görebilir; diğer üyelere `shared` satırları için 403, `shared` olmayan satırlar için mevcut değilmiş gibi 404 döner |

"Düzenleme yetkisi" = platform yöneticisi veya `smartdock:assistant:subagent:edit` sahibi olmak; "İnceleme yetkisi" = platform yöneticisi veya `smartdock:assistant:expert:review` sahibi olmak. Her ikisi de rol düzeyinde güvene dayanır; yazar aynı zamanda inceleme yetkisine sahipse kendi gönderdiği uzmanı inceleyebilir (tek yöneticisi olan kurumlarda inceleme yapacak ikinci bir kişi yoktur). Normal üyeler (varsayılan "Üye" rolünde ikisi de bulunmaz) yalnızca paylaşılan uzmanları görebilir ve çağırabilir; 1. fazda üyelerin kendi uzmanlarını oluşturmasına izin verilmez.

**Bilinen bir sınır**: Listeleme arayüzü düzenleme yetkisine göre filtreleme yapar; düzenleme yetkisi olmayanlar yalnızca `shared` kayıtlarını alabilir. Dolayısıyla "yalnızca inceleme yetkisi verilen, düzenleme yetkisi verilmeyen" özel roller şu anda inceleme bekleyen uzmanları göremez (varsayılan roller etkilenmez: hem kiracı yöneticisinde hem de platform yöneticisinde her iki yetki de vardır). Bu tür bir "salt inceleyici" rolünün desteklenip desteklenmeyeceği açık bir soru olarak bırakılmıştır.

**Yazma yolunun üç kuralı** (`AssistantExpertWriteService`): İncelemede "anlık görüntüyü dondurma + inceleme günlüğü yazma + koşullu güncelleme" aynı işlem (transaction) içinde yürütülür; düzenleme / inceleme / etkinleştirme-durdurma işlemlerinin tümü `lock_version` ile koşullu güncelleme yapar ve uyuşmazlık durumunda 409 döndürür; toplu etkinleştirme-durdurma tek tek yürütülür, bir öğedeki hata diğerlerini etkilemez, yinelenen ID'ler yalnızca bir kez sayılır ve başarısız öğeler için tek tek neden döndürülür (`ok` içindeki numaralar Snowflake ID hassasiyet kaybını önlemek için dizgedir; `failed` içindeki `id` Long türündedir ve Snowflake değeri serileştirici aracılığıyla dizge olarak gönderilir). Altı durum işleminin (Gönderme / Geri Çekme / Onaylama / Reddetme / Etkinleştirme / Durdurma) her biri inceleme günlüğüne bir satır ekler; düzenleme ve silme tasarım gereği günlük yazmaz. İnceleme günlüğündeki `snapshot_sha256` alanı yalnızca "Onaylama" satırında değer alır (hangi anlık görüntünün dondurulduğunu kaydeder).

**Temizleme ölçütü**: Uzman tanımları ve inceleme günlükleri kiracı düzeyinde yapılandırma ve denetim kayıtlarıdır; bu nedenle "kişisel veri temizleme" ve tekil kullanıcı silme süreçlerine dahil edilmez (alt ajan tanımları ve işlem günlükleriyle aynı ölçüt: silinen yazar arayüzde "Bilinmiyor" olarak görünür); tüm kiracı kapatıldığında birlikte silinir (`TenantLifecycleService`, önce inceleme günlükleri, ardından tanımlar silinir). Oturum üzerindeki `expert_id` alanı oturum satırıyla birlikte temizlenir.

**Ön tanımlılar**: `AssistantExpertSeedRunner` (çekirdek giriş noktası, `ModuleEntryGuardTest` içinde kayıtlıdır) başlangıçta mevcut her kiracı için 3 ön tanımlı uzmanı (Sözleşme İnceleme / Haftalık Rapor Asistanı / Mevzuat Soru-Cevap) idempotent biçimde ekler: `(tenant_id, slug)` üzerinden önce sorgulayıp sonra ekler, ekleme işlemi `ON CONFLICT DO NOTHING` üzerinden yürütülür ve kiracının değiştirdiği satırların üzerine yazılmaz; çalışma zamanında yeni oluşturulan kiracılar uzman listesini ilk okuduklarında tembel (lazy) olarak tamamlanır (aynı gerçekleme). Üç ön tanımlı uzmanın avatar renkleri konuma göre atanır (Sözleşme İnceleme turuncu `#d97706` / Haftalık Rapor Asistanı yeşil `#1f8a5b` / Mevzuat Soru-Cevap mor `#7c3aed`); renk, yayınlanan anlık görüntü alanlarından biridir; yeni eklenen satırlar anlık görüntüyle tutarlıdır, mevcut satırların rengi ise başlangıç verisiyle değiştirilmez (rengi değiştirmek için düzenleme → yeniden inceleme ile yeni anlık görüntü üretilmesi gerekir). Ön tanımlı araç beyaz listesi `AssistantExpertService.PRESET_TOOLS` olarak belirlenmiştir (5 öğe: `read_file` / `grep_files` / `glob_files` / `list_files` + `doc_toolbox`); uzman beyaz liste doğrulaması ve `/defs/options` içindeki `expertTools` seçenekleri `SubagentToolCatalog.EXPERT_TOOLS` üzerinden yürütülür (9 öğe = `SAFE_TOOLS` içindeki 8 öğe + `doc_toolbox`), doğrulama giriş noktası `normalizeExpertAllowedTools` (`doc_toolbox` tanır) şeklindedir; alt ajan emniyet kemeri listesi `SAFE_TOOLS` içinde `doc_toolbox` yer almaz ve alt ajan `normalizeAllowedTools` bunu reddetmeye devam eder.

---

## 6. Veri Düzlemi: Tablo Sahipliği ve Kiracı İzolasyonu

### 6.1 Tablo Sahipliği (Alana Göre)

| Alan | Başlıca Tablolar | Notlar |
|---|---|---|
| Profil (profile) | `profile_event`, `profile_event_archive`, `profile_subject`, `profile_identity_link/merge`, `profile_score_dimension/rule`, `profile_score_snapshot`, `profile_score_model`, `profile_model_run/snapshot`, `profile_segment*`, `profile_review_queue`, `profile_reach_*`, `profile_engine_config`, `profile_source_config`, `profile_protocol`, `profile_schema_registry`, `profile_pii_field` | `profile_pii_field` genel alan sözlüğüdür, `tenant_id` içermez |
| Analitik (analytics) | `analytics_session`, `analytics_daily`, `analytics_funnel`, `analytics_custom_report`, `analytics_replay_task`, `analytics_rebuild_log`, `analytics_visitor_first_seen` | Olay kaynağı doğrudan `profile_event` tablosunu sorgular, ayrı bir olay tablosu oluşturulmaz |
| Veri Toplama (demo mission) | `task`, `task_field`, `submission`, `audit`, `notice`, `feedback`, `dcs_changelog` | `dcs_changelog` genel tablodur |
| Risk Kontrolü (risk) | `risk_event`, `risk_rule`, `risk_whitelist`, `risk_action`, `profile_review`, `captcha_log`, `sensitive_word`, `word_fp_feedback` | Tümü `tenant_id` içerir |
| Faturalandırma (ai-billing) | `ai_config`, `ai_model_price`, `ai_usage`, `ai_provider_access`, `ai_model_health`, `tenant_wallet`, `tenant_wallet_ledger`, `tenant_billing_mode`, `ai_credit_*`, `service_charge_rule`, `wallet_payment_order`, `wallet_alert_state`, `ai_doc_domain` | `ai_credit_plan` genel paket tablosudur |
| Dosya Güvenliği (file-security) | `file_review`, `file_review_config`, `file_guard_log` | Tümü `tenant_id` içerir |
| Sistem (system) | `sys_user`, `sys_role`, `sys_dept`, `sys_post`, `sys_config`, `sys_dict_*`, `sys_notice`, `sys_oss`, `sys_social`, `sys_logininfor`, `sys_oper_log`, `sys_module`, `sys_module_audit` | `sys_menu`, `sys_tenant`, `sys_tenant_package`, `sys_client`, `sys_oss_config`, `sys_deployment` (dağıtım biçimi, genel tek satır) ve ilişki tabloları genel tablolardır |
| Asistan (assistant) | `assistant_conversation`, `assistant_folder`, `assistant_message`, `assistant_run`, `assistant_run_issue`, `assistant_favorite`, `assistant_feedback`, `assistant_memory`, `assistant_memory_pref`, `assistant_memory_auto_task`, `assistant_memory_consolidation_batch`, `assistant_skill`, `assistant_skill_usage`, `assistant_user_pref`, `assistant_user_quota`, `assistant_attachment`, `assistant_action`, `assistant_compaction`, `assistant_config`, `assistant_model_setting`, `assistant_announcement`, `mcp_server`, `mcp_call_log`, `assistant_subagent_def`, `assistant_subagent_run`, `assistant_subagent_event`, `assistant_expert_review`, `assistant_web_search_log`, `assistant_expert_package`, `assistant_expert_package_version`, `assistant_expert_package_import`, `kb_connection`, `kb_document`, `kb_call_log` | Ayrıca üç adet `agentscope.*` durum tablosu vardır; uzmanlar `assistant_subagent_def` tablosunu yeniden kullanır (`publish_status` değeri boş olmayan satırlar), bkz. 5.17; üç `kb_*` tablosu harici bilgi tabanı bağlantılarını / belgelerini / çağrı günlüklerini tutar; üç uzman paketi tablosu ise kurulu paketleri / sürüm anlık görüntülerini / içe aktarma kayıtlarını tutar |
| Agent Durumu | `agentscope.agentscope_sessions`, `agentscope.agentscope_snapshots`, `agentscope.agentscope_store` | Bağımsız şema, AgentScope çatısı tarafından okunur ve yazılır |

> Ölçek ölçütü: `backend/script/sql/baseline/` altında 157 adet `CREATE TABLE` bulunur (`01_schema.sql` 150 = public 142 + agentscope 8, `07_analytics.sql` 7; toplamda public 149 ve agentscope 8 tablo); bunların arasında `dcs_` önekine sahip yalnızca 1 tablo kalmıştır (`dcs_changelog`, veri düzlemi beyaz listesi). DDL için baseline esas alınır, artımlı değişiklikler `migration/*.sql` üzerinden yürütülür.

### 6.2 Kiracı İzolasyonunun Üç Kuralı

1. **İş tabloları `tenant_id` içerir**: MyBatis-Plus'ın `TenantLineInnerInterceptor` bileşeni koşulu otomatik olarak enjekte eder.
2. **Genel tablolar `tenant.excludes` içinde açıkça hariç tutulur**: `sys_menu`, `sys_tenant`, `sys_tenant_package`, `sys_client`, `sys_oss_config`, `sys_role_menu`, `sys_user_role`, `sys_deployment`, `dcs_changelog` vb. Yeni eklenen genel tablolar bu listeyle senkronize edilmelidir; aksi takdirde eklenti bunları iş tablosu sanarak koşul ekler ve "sütun mevcut değil" hatası verir.
3. **Elle yazılan SQL eklenti enjeksiyonu nedeniyle hata verdiğinde**: `@InterceptorIgnore(tenantLine = "true")` ekleyin ve kiracı koşulunu SQL içinde kendiniz yazın. Hatayı aşmak için tabloyu excludes listesine eklemeyin.

### 6.3 PostgreSQL Lehçesi Kırmızı Çizgileri

| Yasak | Yerine Kullanılacak |
|---|---|
| Ters tırnak `` ` `` | Çift tırnak veya tırnaksız |
| `LIMIT offset, n` | `LIMIT n OFFSET offset` |
| `GROUP_CONCAT` | `string_agg` |
| Otomatik artan birincil anahtar | Snowflake ID (`ASSIGN_ID`) |
| UUID birincil anahtar | Snowflake ID (harici sözleşme gerektirmedikçe) |

### 6.4 JSONB Kullanım Senaryoları

| Tablo / Alan | Ne Saklar | Neden JSONB |
|---|---|---|
| `profile_event.props` | Olay özellikleri | Farklı olayların alanları farklıdır; hafif şema doğrulaması |
| `task.assignee_user_ids` / `auditor_user_ids` | Kullanıcı ID dizisi | Tek görevde birden fazla kişi; ilişki tablosunu önler |
| `submission.data` | Dinamik alan değerleri | Alan tanımları `task_field` içindedir; değerler tanıma göre değişir |
| `assistant_config.tool_gate` | Araç açma/kapama matrisi | Araç adları dinamik olarak artar; her seferinde sütun eklemeyi önler |
| `profile_score_model` yapılandırması | Gruplama (binning) / ağırlıklar | Modelin tamamı bir JSON ağacıdır |

### 6.5 DDL Disiplini

- Yeni tablo / alan / indeks / tetikleyici / görünüm ekleme: **ilgili baseline dosyası + yeni bir migration dosyası** birlikte hazırlanmalı ve her ikisi de tekrar çalıştırılabilir olmalıdır (`IF NOT EXISTS` / `ON CONFLICT`).
- Baseline, "yeni bir ortamı tek seferde kurmak" için yetkili şemadır; migration ise "mevcut ortamları artımlı olarak yükseltmek" içindir.
- DDL'i değiştirmeden yalnızca kodu değiştirmek = yeni ortam dağıtımının doğrudan başarısız olması demektir; bu, bu depoda katı bir geçit kuralıdır.

---

## 7. Katmanlar Arası Yetenekler: Her İsteğin Temas Ettiği Unsurlar

### 7.1 Oturum Açma ve Yetkiler

| Öğe | Kural |
|---|---|
| Oturum durumu | Sa-Token, JWT simple modu |
| Token iletimi | `Authorization: Bearer <token>` |
| Oturum ID biçimi | `userType:userId` (örn. `"00:1"`), `LoginHelper.getUserId()` ile ayrıştırılır |
| Yetki dizgesi | **Üç parçalı** `alan:kaynak:eylem`; iki parçalı dizgeler süper yönetici `*:*:*` tanımıyla eşleşmez |
| Yetki kaynağı | Rol yetkileri + menü yetkileri, `SysPermissionServiceImpl` tarafından birleştirilir |
| Önyüz yönergesi | `v-hasPermi="['a:b:c']"`; yetki yoksa DOM öğesini doğrudan kaldırır |

### 7.2 Kiracı

- `TenantHelper.getTenantId()`: Mevcut kiracı (süper yönetici kiracı değiştirdiğinde dinamik kiracıdır).
- `TenantHelper.dynamic(...)`: Geçici kiracı geçişi yapar ve **süper yöneticinin geçiş durumunu siler**; önce saklayıp sonra geri yükleyin.
- Asistan resolver'ı akış iş parçacıklarında Sa-Token bağlamına erişemediğinden, dinamik kiracı Redis anahtarından `userId` üzerinden doğrudan okunmalıdır (`resolveTenantId` L352).

### 7.3 Şifreleme Anahtarları (Başlangıçta Reddetme)

| Ortam Değişkeni | Neyi Korur | Kural |
|---|---|---|
| `SMARTDOCK_AI_CONFIG_KEY` | `ai_config.api_key`, `ai_provider_access.api_key` | 16/24/32 karakterlik görünür ASCII; yapılandırılmamış / yanlış uzunluk / eski anahtar → **servis başlamayı reddeder** |
| `SMARTDOCK_MCP_HEADERS_KEY` | `mcp_server.headers` | Bir önceki anahtardan farklı olmalıdır |
| `SMARTDOCK_KB_CREDENTIAL_KEY` | `kb_connection.credential_ciphertext` | Üç anahtar da birbirinden farklı olmalıdır; etkin bilgi tabanı bağlantısı varken eksikse → **servis başlamayı reddeder** (`KbCredentialKeyStartupRunner`); henüz etkin bağlantı yoksa başlayabilir ancak bağlantı kaydetme reddedilir |

`EncryptKeyStartupRunner` / `KbCredentialKeyStartupRunner` başlangıç doğrulamasını yapar; `EncryptKeyMigrationRunner` otomatik anahtar değişimini yürütür (eski yerleşik anahtar yalnızca şifre çözmek için kullanılır, asla şifreleme yapmaz; yalnızca AI ve MCP anahtarlarına ait geçmiş şifreli metinleri kapsar, harici bilgi tabanı tablolarında eski anahtarla şifrelenmiş veri yoktur). Alanlar üzerindeki `@EncryptField` tanımlarında yalnızca `${smartdock.encrypt.*}` yer tutucusu yazılır, sabit değer (literal) kullanımı yasaktır.

### 7.4 İdempotans ve Tekrar Önleme

| Senaryo | Mekanizma |
|---|---|
| Olay defteri | `(tenant_id, source, event_uid)` benzersizliği + `insertIgnore` |
| Uygulama içi bildirimler | `dedup_key` + kısmi benzersiz indeks |
| Yinelenen form gönderimi | `@RepeatSubmit` + Redis kesişimi (aspect) |
| Faturalandırma | `ai_usage` idempotans anahtarı + cüzdan/puan hareketleri idempotans anahtarı (4.5'teki sınıra dikkat edin) |
| Segmentasyon / puanlama eşzamanlılığı | Redisson kilidi + `advisoryXactLock` |

### 7.5 Hız Sınırlama, Günlükleme ve Saat Dilimi

| Yetenek | Kural |
|---|---|
| Hız sınırlama | `@RateLimiter` + Redis kesişimi (aspect); asistanda ayrıca kabul kapısı bulunur (kiracı ve site genelinde ikili aktif sınır) |
| İşlem günlükleri | `@Log` + `LogAspect` → `OperLogEvent` → `sys_oper_log` tablosuna eşzamansız yazılır |
| Oturum açma günlükleri | `SaTokenListener` → `LogininforEvent` → `sys_logininfor` tablosuna eşzamansız yazılır |
| Saat dilimi | Arka uç GMT+8 olarak sabittir (`-Duser.timezone=GMT+8`); başlangıç ve test verileri UTC+8 duvar saati zamanını kullanır |
| İstisnalar | `GlobalExceptionHandler` tekdüze olarak `R<T>` yapısına dönüştürür; iş istisnaları kod içeren `ServiceException` kullanır |

---

## 8. Testler ve Geçit Kontrolleri: Hangi Kurallar "Sabit Kodlanmış" Durumda

### 8.1 Üç ArchUnit Geçit Kontrolü

| Test | Yol | Neyi Yakalar |
|---|---|---|
| `LayeringTest` | `ruoyi-admin/src/test/java/org/dromara/test/arch/LayeringTest.java` | Controller doğrudan Mapper'a bağımlı olamaz ve başka modüllerin Service sınıflarını ödünç alamaz |
| `PackageHygieneTest` | Yukarıdakiyle aynı dizin | Yeni kodun paket adı ve katmanlama uyumluluğu; `assistant.legacy` ana ve test ağaçlarında 0 adet `.java` bulunmalıdır (9. partiden itibaren) |
| `PackageMigrationGuardTest` | Yukarıdakiyle aynı dizin | Taşıma ilerleme koruyucusu; temel çizgi (baseline) yalnızca azalabilir, artamaz |

Temel çizgi dosyası: `ruoyi-admin/src/test/resources/arch-baseline.json`. **Kalan satırlar test tarafından yakalanır**; bu nedenle bir ihlali düzelttiğinizde ilgili satırı silmelisiniz, yalnızca ekleyip silmemek olmaz.

### 8.2 Birim Testi Dağılımı

| Modül | Test Dosyası Sayısı | Temsili Testler |
|---|---:|---|
| `ruoyi-admin` | 209 | `LayeringTest`, `PackageHygieneTest`, `P06AguiSseTest`, `D1BillingTest` |
| `ruoyi-profile-engine` | 48 | `AnalyticsSessionizerTest`, `ProfileRuleWeightsTest`, `ProfilePiiMaskerTest` |
| `ruoyi-assistant` | 108 | `AssistantTenantScopeTest`, `AssistantMcpEndpointContractTest`, `BillingModelDecoratorQuotaMapTest` |
| `ruoyi-ai-billing` | 31 | `AiBillingCalculatorUnitTest`, `ProviderKeyPoolUnitTest` |
| `ruoyi-risk` | 19 | `RiskScoreServiceUnitTest`, `CaptchaServiceUnitTest` |
| `ruoyi-file-security` | 13 | `FileGuardDecisionUnitTest`, `PdfJsScannerUnitTest` |
| `ruoyi-mission` | 4 | `StateMachineTest`, `FieldValidatorTest` |
| `ruoyi-system` | 8 | Uzantı pazaryeri: bildirim (manifest) doğrulaması / kurulum işlemi / kurulum durumu / güncelleme / kaynak |
| `ruoyi-job` / `ruoyi-assistant-spi` | 0 | `src/test` yok |

> Test dosyası sayıları 2026-12-15 tarihinde her modülün `src/test/**/*.java` kapsamına göre sayılmıştır; test senaryosu sayısı partilere göre değişebileceğinden ilgili komut çıktısı esas alınmalıdır.

### 8.3 Test Çalıştırırken Dikkat Edilecek İki Tuzak

1. **Kök POM varsayılan olarak `skipTests=true` değerindedir**. Açıkça `-DskipTests=false` belirtilmezse sahte yeşil ışık alırsınız.
2. **Surefire, `groups` ile filtreleme yapar** (`local` / `dev`). Geçit kontrollerini çalıştırırken mutlaka `-Dgroups=local` (veya `local,dev`) eklenmelidir; aksi halde `@Tag("local")` testleri hiç çalıştırılmaz. Kesin komutlar için `backend/AGENTS.md` belgesini ve kabul istemini esas alın.

---

## 9. Bilinen Sınırlar ve Doğrulanmamış Maddeler (Kanıt Düzeyine Göre Sınıflandırılmış)

> Bu bölüm deponun kanıt kurallarını izler: **Kaynak kodu izlemeyle doğrulandı** = yalnızca kodu okuyarak yolun varlığı kesinleştirilebilir; **Testle doğrulandı** = başarısız/başarılı bir test mevcuttur; **Doğrulanmadı** = çalışma zamanı koşulları eksiktir. "Kaynak kodunda mevcut" durumunu "canlı ortamda yaşandı" şeklinde ifade etmeyin.

### 9.1 Kaynak Kodu İzlemeyle Doğrulananlar (Planlanması Önerilir)

| # | Sorun | Kanıt | Etki | Öneri |
|---:|---|---|---|---|
| 1 | `SearchPathDataSource.withSearchPath`, `SET search_path` başarısız olduğunda havuz bağlantısı sızdırıyor | `AssistantStateStoreConfig.java:59-62`: `try` yalnızca `stmt` çağrısını sarıyor; `conn` ne kapatılıyor ne de iade ediliyor | PG dalgalanmalarında her durum okuma/yazma işlemi bir bağlantı sızdırır ve Hikari havuzu tükenebilir | Dış katmana try/catch ekleyin; SET başarısız olduğunda yeniden fırlatmadan önce `conn.close()` çağırın |
| 2 | Faturalandırma idempotans anahtarının koruma kapsamı eski belgelere göre daha dar | `BillingModelDecorator.java:38-41/373`: anahtar `instanceId` içeriyor; abonelikler arası veya agent yeniden kurulumu sonrası tekrar oynatmalar yeni anahtar üretir | Tekrar oynatma senaryolarında çifte ücretlendirme oluşabilir | Belge tanımını "aynı abonelik içinde tekrar önleme" olarak güncelleyin; abonelikler arası koruma için ayrıca iş anahtarı ekleyin |
| 3 | Sıkıştırma devre kesicisi agent örneği düzeyinde ve geri döndürülemez durumda | `AssistantCompactionMiddleware.java:139-157` (ardışık hata sayacı) + `350-353` (`blocked=true`) | Devre kesildikten sonra ilgili oturumdaki uzun sohbetler sağlayıcı pencere sınırına çarpıp hata verebilir, kendi kendine iyileşmez | Oturum değiştirin / yeniden kurulumu tetikleyin veya "manuel sıfırlama" girişi ekleyin |
| 4 | Enricher sıcak yolda satır içi eşzamanlı veritabanı sorgusu yapıyor | `AssistantEventEnricher.java:88-107/256-279`; `AssistantRunRecorder.java:385/730` | PG yavaşladığında SSE son kare gecikmesi büyür | Run ters sorgusu için kısa süreli önbellek ekleyin; son durum yazımlarını eşzamanlı tutun (doğruluk öncelikli) |

### 9.2 Doğrulanmamış (Çalışma Zamanı / Ortam Gerektirir)

| # | Sorun | Neden Doğrulanmadı | Nasıl Doğrulanır |
|---:|---|---|---|
| 5 | Süper yönetici kiracı değiştirdiğinde resolver'ın dinamik kiracı anahtarı ile fabrikanın anlık görüntü kiracı anahtarı ayrışabilir | Gerçek ortamda süper yönetici kiracı geçişi + kademe değişimi + günlük incelemesi gerektirir | `[AgentRebuild] 权限规则装回旧会话 state 失败` (yetki kurallarını eski oturum state'ine geri yükleme başarısız) kaydının oluşup oluşmadığını gözlemleyin |
| 6 | `ProfileRiskReviewService.ensurePending` için canlı ortam çağrı noktası olup olmadığı | Tüm depoda yalnızca birim testi çağrıları bulundu | Çağrı noktalarını genel olarak arayın; gerçekten yoksa ayrılmış bir arayüz olup olmadığını doğrulayın |
| 7 | `AiGateway` için iş tüketicisi olup olmadığı | Yalnızca billing içi ve birim testi referansları bulundu | Önyüz/arka uç çağrılarını arayın; 2. fazda etkinleştirilip etkinleştirilmeyeceğini doğrulayın |
| 8 | `RiskCaptchaController` uç noktasına anonim erişim olup olmadığı | Sınıf üzerinde yetki anotasyonu yok, genel oturum açma kesicisine dayanıyor | Oturum açılmamış istekle test edin + `security.excludes` yapılandırmasını inceleyin |
| 9 | `JdbcAgentStateStore` içindeki `session_id` birleştirme biçimi | Çatı (framework) gerçeklemesi bu depoda değil | AgentScope kaynak kodunu inceleyin / tersine derleyin veya PG'deki gerçek satırlara bakın |
| 10 | POM düzeyinde döngüsel bağımlılık yok ancak bayt kodu düzeyinde gizli çalışma zamanı döngüsü olup olmadığı | Tüm depo için bayt kodu analizi yapılmadı | `jdeps`/ArchUnit ile tam kapsamlı bağımlılık analizi çalıştırın |

### 9.3 Açıkça İncelenmemiş Yüksek Riskli Alanlar

- **Önyüz derleme çıktıları ve CDN dağıtımı**: Bu belge yalnızca arka ucu inceler.
- **SnailJob sunucusunun zamanlama üst verileri**: Bağımsız bir servis tarafından yönetilir, bu depoda DDL'i yoktur.
- **Model sağlayıcılarının gerçek faturalandırma ölçütleri**: Yalnızca bu deponun kayıt mantığı incelenmiştir, sağlayıcı faturaları doğrulanmamıştır.
- **Çoklu örnek ağ bölünmesi / ayrık beyin (split-brain)** (ayrık beyin: örnekler arası iletişim koptuktan sonra her birinin yalnızca kendisinin çalıştığını varsayması): Yalnızca yapışkan yönlendirme (sticky routing) ve `owner_instance` kod yolu incelenmiştir, hata enjeksiyonu yapılmamıştır.

---

## Ek A: Tam Controller Envanteri (Alana Göre)

> Ölçüt: `ruoyi-modules` altında 99 Controller (2026-12-14 sayımı); metot sayısı ilgili Controller içindeki `@*Mapping` tanımlarının yaklaşık sayısıdır.

### A.1 Profil — profile (15 adet, `com.smartdock.profile.query`)

| Controller | Temel Yol | Metot Sayısı |
|---|---|---:|
| `ProfileQueryController` | `/profile` | 8 |
| `ProfileAdminController` | `/profile` | 4 |
| `ProfileDeletionController` | `/profile/deletion` | 3 |
| `ProfileExportController` | `/profile/export` | 1 |
| `ProfileSourceConfigController` | `/profile/source-config` | 1 |
| `ProfileIdentityController` | `/profile/identity` | 2 |
| `ProfileProtocolController` | `/profile/protocol` | 5 |
| `ProfileSchemaController` | `/profile/schema` | 3 |
| `ProfileScoreModelController` | `/profile/model` | 17 |
| `ProfileRuleController` | `/profile/rule` | 12 |
| `ProfileDimensionController` | `/profile/dimension` | 8 |
| `ProfileScenarioController` | `/profile/scenario` | 5 |
| `ProfileSegmentController` | `/profile/segment` | 16 |
| `ProfileReviewController` | `/profile/review` | 7 |
| `ProfilePiiFieldController` | `/profile/pii` | 3 |

### A.2 Analitik — analytics (3 adet)

| Controller | Temel Yol | Metot Sayısı |
|---|---|---:|
| `AnalyticsController` | `/analytics` | 25 |
| `AnalyticsHealthController` | `/analytics/health` | 1 |
| `AnalyticsReplayController` | `/analytics/replay` | 5 |

### A.3 Veri Toplama Demosu: mission (7 adet)

| Controller | Temel Yol | Metot Sayısı |
|---|---|---:|
| `TaskController` | `/task` | 8 |
| `SubmissionController` | `/submission` | 2 |
| `AuditController` | `/audit` | 3 |
| `FeedbackController` | `/mission/feedback` | 7 |
| `NoticeController` | `/notice` | 2 |
| `ChangelogController` | `/changelog` | 5 |
| `StatsController` | `/mission/stats` | 1 |

### A.4 Risk Kontrolü: risk (8 adet)

| Controller | Temel Yol | Metot Sayısı |
|---|---|---:|
| `RiskDashboardController` | `/risk` | 3 |
| `RiskEventController` | `/risk` | 2 |
| `RiskActionController` | `/risk` | 11 |
| `RiskRuleController` | `/risk` | 5 |
| `RiskWhitelistController` | `/risk` | 4 |
| `RiskContentConfigController` | `/risk/content-config` | 2 |
| `SensitiveWordController` | `/sensitive-word` | 8 |
| `RiskCaptchaController` | `/captcha` | 4 |

### A.5 Faturalandırma: ai-billing (12 adet)

| Controller | Temel Yol | Metot Sayısı |
|---|---|---:|
| `AiConfigController` | `/ai-config` | 29 |
| `AiModelPriceController` | `/ai-model-price` | 7 |
| `AiPriceController` | `/ai-price` | 2 |
| `AiUsageController` | `/ai-usage` | 5 |
| `AiCreditController` | `/ai-credit` | 12 |
| `TenantWalletController` | `/tenant-wallet` | 8 |
| `TenantWalletLedgerController` | `/tenant-wallet-ledger` | 1 |
| `WalletPaymentOrderController` | `/wallet-payment-order` | 3 |
| `ServiceChargeRuleController` | `/service-charge-rule` | 5 |
| `AiDocDomainController` | `/ai-doc-domain` | 5 |
| `AiFaviconController` | `/ai/favicon` | 1 |
| `AiSearchController` | `/ai-search` | 6 |

### A.6 Dosya Güvenliği: file-security (1 adet)

| Controller | Temel Yol | Metot Sayısı |
|---|---|---:|
| `FileReviewController` | `/fileReview` | 9 |

### A.7 Sistem Yönetimi: system (25 adet)

| Controller | Temel Yol | Metot Sayısı |
|---|---|---:|
| `SysUserController` | `/system/user` | 16 |
| `SysRoleController` | `/system/role` | 15 |
| `SysMenuController` | `/system/menu` | 10 |
| `SysDeptController` | `/system/dept` | 7 |
| `SysPostController` | `/system/post` | 8 |
| `SysDictTypeController` | `/system/dict/type` | 8 |
| `SysDictDataController` | `/system/dict/data` | 7 |
| `SysConfigController` | `/system/config` | 9 |
| `SysNoticeController` | `/system/notice` | 5 |
| `SysClientController` | `/system/client` | 7 |
| `SysTenantController` | `/system/tenant` | 12 |
| `SysTenantPackageController` | `/system/tenant/package` | 8 |
| `SysOssController` | `/resource/oss` | 6 |
| `SysOssConfigController` | `/resource/oss/config` | 6 |
| `SysSocialController` | `/system/social` | 1 |
| `SysProfileController` | `/system/user/profile` | 4 |
| `SysNoticePortalController` | `/announcement` | 4 |
| `CacheController` | `/monitor/cache` | 1 |
| `SysLogininforController` | `/monitor/logininfor` | 5 |
| `SysOperLogController` | `/monitor/operlog` | 4 |
| `SysUserOnlineController` | `/monitor/online` | 4 |
| `ModuleController` | `/smartdock/module` | 4 |
| `ModuleAuditController` | `/smartdock/module` | 1 |
| `DeploymentController` | `/smartdock/deployment` | 2 |
| `ExtensionMarketController` | `/smartdock/market` | 10 |

### A.8 Asistan: assistant (37 adet)

| Controller | Temel Yol | Metot Sayısı |
|---|---|---:|
| `AssistantActionController` | `/assistant` | 4 |
| `AssistantAnnouncementController` | `/assistant/announcement` | 4 |
| `AssistantAskUserController` | `/assistant` | 3 |
| `AssistantAttachmentController` | `/assistant/attachment` | 2 |
| `AssistantAutomationController` | `/assistant/automations` | 18 |
| `AssistantAutonomyController` | `/assistant/autonomy` | 1 |
| `AssistantBlockedCapabilityController` | `/assistant` | 2 |
| `AssistantCapabilityPanoramaController` | `/assistant/capability` | 1 |
| `AssistantConversationController` | `/assistant` | 17 |
| `AssistantConversationDraftController` | `/assistant/conversation` | 1 |
| `AssistantConversationFolderTaskController` | `/assistant/conversation` | 1 |
| `AssistantConversionAdminController` | `/assistant/conversion/admin` | 4 |
| `AssistantConversionController` | `/assistant/conversion` | 4 |
| `AssistantConversionInternalController` | `/assistant/conversion/internal` | 5 |
| `AssistantElicitationController` | `/assistant` | 1 |
| `AssistantExpertController` | `/assistant/subagent/experts` | 10 |
| `AssistantFavoriteController` | `/assistant/favorite` | 3 |
| `AssistantFeedbackController` | `/assistant` | 3 |
| `AssistantFolderController` | `/assistant/folder` | 7 |
| `AssistantHitlController` | `/assistant/hitl` | 1 |
| `AssistantMcpController` | `/assistant/mcp` | 6 |
| `AssistantMemoryController` | `/assistant/memory` | 9 |
| `AssistantModelSettingController` | `/assistant/model-setting` | 4 |
| `AssistantQuotaController` | `/assistant/quota` | 7 |
| `AssistantReportController` | `/assistant/report` | 1 |
| `AssistantRetentionController` | `/assistant/retention` | 6 |
| `AssistantRuntimeController` | `/assistant/admin/runtime` | 3 |
| `AssistantSandboxAdminController` | `/assistant/runtime/sandbox` | 7 |
| `AssistantSkillAdminController` | `/assistant/skill` | 13 |
| `AssistantSkillViewerController` | `/assistant/skills` | 1 |
| `AssistantStatusController` | `/assistant` | 13 |
| `AssistantSubagentController` | `/assistant/subagent` | 14 |
| `AssistantToolGateController` | `/assistant/toolgate` | 2 |
| `AssistantToolViewerController` | `/assistant/tools` | 1 |
| `AssistantUserPrefController` | `/assistant/user-pref` | 2 |
| `AssistantWorkspaceFileController` | `/assistant/workspace/file` | 14 |
| `CapabilityController` | `/ai/capability` | 4 |

### A.9 admin'in Kendisi (5 adet)

| Controller | Temel Yol |
|---|---|
| `AuthController` | `/auth` |
| `BootstrapController` | `/auth/bootstrap` |
| `SysProfileEmailController` | `/system/user/profile/email` |
| `CaptchaController` | Sınıf düzeyinde yol yok |
| `IndexController` | Sınıf düzeyinde yol yok |

---

## Ek B: Temel Kaynak Kodu Dizini ("Ne Görmek İstiyorum"a Göre)

| Görmek istediğim… | Açın |
|---|---|
| Başlatma giriş noktası | `backend/ruoyi-admin/src/main/java/org/dromara/DromaraApplication.java` |
| Modül bağımlılıkları | `backend/pom.xml` + `backend/ruoyi-modules/*/pom.xml` |
| Genel istisna işleme | `backend/ruoyi-common/ruoyi-common-web/src/main/java/org/dromara/common/web/handler/GlobalExceptionHandler.java` |
| Giriş/yetki yakalama | `backend/ruoyi-common/ruoyi-common-security/src/main/java/org/dromara/common/security/config/SecurityConfig.java` |
| Kiracı eklentisi | `backend/ruoyi-common/ruoyi-common-tenant/src/main/java/org/dromara/common/tenant/config/TenantConfig.java` |
| MyBatis eklenti sırası | `backend/ruoyi-common/ruoyi-common-mybatis/src/main/java/org/dromara/common/mybatis/config/MybatisPlusConfig.java` |
| Modüller arası bağdaştırıcı | `backend/ruoyi-admin/src/main/java/org/dromara/web/adapter/` |
| Profil olayı giriş noktası | `backend/ruoyi-modules/ruoyi-profile-engine/src/main/java/com/smartdock/profile/event/ProfileEventServiceImpl.java` |
| Puanlama motoru | `.../profile/engine/ProfileScoreEngine.java` |
| Oturum yeniden oluşturma | `.../analytics/engine/AnalyticsSessionizer.java` |
| Veri toplama durum makinesi | `.../statemachine/TaskStateMachine.java` / `SubmissionStateMachine.java` |
| Risk kontrol puanlaması | `.../risk/service/RiskScoreService.java` |
| Faturalandırma hesaba işleme | `.../ruoyi-ai-billing/.../service/support/AiBillingService.java` |
| Dosya denetimi | `.../ruoyi-file-security/.../listener/OssUploadedEventListener.java` |
| Agent fabrikası | `.../ruoyi-assistant/.../assistant/engine/core/AssistantAgentFactory.java` |
| Agent bekçisi | `.../assistant/engine/core/AssistantRuntimeContextResolver.java` |
| Agent olayları | `.../assistant/engine/core/AssistantEventEnricher.java` |
| Araç kaydı | `.../assistant/engine/core/ToolRegistry.java` / `ProviderToolRegistry.java` |
| Beceri geçidi | `.../assistant/engine/core/AssistantSkillGateMiddleware.java` |
| Sıkıştırma | `.../assistant/engine/core/AssistantCompactionPolicy.java` / `AssistantCompactionMiddleware.java` |
| Durum depolama | `.../assistant/engine/config/AssistantStateStoreConfig.java` |
| Yeniden oynatma alıcısı | `.../assistant/engine/core/AssistantRunStreamHub.java` |
| Önyüz AGUI istemcisi | `frontend/src/api/smartdock/assistant/aguiClient.ts` |

---

## Ek C: Eski Dokümantasyona Göre Düzeltmeler (Bu Belge Esas Alınmalıdır)

| # | Eski Belgedeki İfade | Durum | Doğru Bilgi |
|---:|---|---|---|
| 1 | `docs/agent-engine.md` L24: `app.agui.default-agent-id` | Güncel değil | Yapılandırma anahtarı: `agentscope.agui.default-agent-id` |
| 2 | `docs/agent-engine.md` L32-75: Bağlama kesiti | Güncel değil | Dekoratör/araç/ara katman imzalarının tamamı değişti; `AssistantAgentFactory.java:158-400` esas alınmalıdır |
| 3 | `docs/agent-engine.md` L112-113: 4 yerleşik beceri | Güncel değil | Şu anda 30 adet mevcut (bkz. 5.9) |
| 4 | `docs/agent-engine.md` L129: Sıkıştırma eşiği 60000 / 1/10 koruma | Güncel değil | Tetikleme eşiği = `max(4000, bağlamPenceresi − min(azamiÇıktı, 21000) − 13000)`; son pencere son 1 turu korur |
| 5 | `docs/agent-engine.md` L130: Sıkıştırma manuel olarak tetiklenebilir | Güncel değil | Manuel tetikleme uç noktası bulunamadı; yönetim sayfası yalnızca sıkıştırma fatura kayıtlarını gösterir |
| 6 | `docs/agent-engine.md` L140: AgentScope 2.0.3 | Güncel değil | Gerçekte `io.agentscope:agentscope-bom:2.1.0-beta2` (28 olay türü değişmedi) |
| 7 | `docs/agent-engine.md` L152-159: 3 CUSTOM çerçeve türü | Güncel değil | Gerçekte 9 tür + kalp atışı + kaldığı yerden devam kırpması (bkz. 5.12.2) |
| 8 | `docs/agent-engine.md` L171: `AssistantHitlController` onaylama/durdurma işlemini üstlenir | Yanlış | Yalnızca `GET /pending` mevcuttur; onaylama/durdurma bir sonraki `/agui/run` içindeki `resume` üzerinden ilerler |
| 9 | `docs/architecture.md` L114: Önyüz SSE için `utils/sse.ts` kullanılır | Yanlış ilişkilendirme | AGUI sohbeti `frontend/src/api/smartdock/assistant/aguiClient.ts` (fetch + ReadableStream) üzerinden çalışır; `utils/sse.ts` ise bildirim gönderimi için kullanılan EventSource'tur |
| 10 | `docs/architecture.md` L115: SPI araç örnekleri | Güncel değil | Gerçekte üç sağlayıcı vardır: mission (görevler/yapılacaklar/gönderimler/görev oluşturma), profile (profilleme/hedef kitle seçimi/segmentasyon/inceleme), analytics (genel bakış/eğilimler/huni/elde tutma/yol/özel) |
| 11 | `docs/architecture.md` L118: İdempotentlik anahtarı mükerrer hesaba işlemeyi önler | Fazla kesin ifade | Yalnızca aynı abonelik içindeki tekrarlı tetiklemeleri önler; abonelikler arası geçişte veya agent yeniden oluşturulduğunda çift kayıt oluşabilir (bkz. 4.5/9.1) |

---

*Bu belge, salt okunur kod haritalaması + kaynak kodu örnekleme incelemesinin ürünüdür; hiçbir iş kodunda değişiklik yapılmamıştır. Satır numaralarında kayma fark ederseniz sınıf/metot adlarını esas alın; ayrıca bu belgeyi doğrudan güncellemekten çekinmeyin.*
