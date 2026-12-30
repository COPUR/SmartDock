[中文](agent-engine.md) | [English](agent-engine.en.md) | **Türkçe**

# Ajan Motoru · Derinlemesine Dokümantasyon

> Bu belge, README'deki "Motor: Ajan Çalışma Zamanı" bölümünün uygulama ayrıntılarını ele alır: kayıt modeli, kurulum kodu, dekoratör zinciri,
> beceriler ve istemler, durum güvenilirliği, tüm AGUI olayları ile yönetim ve operasyon yüzeyleri. Yeteneklere genel bakış ve araç sistemi için README'ye bakın.

> **2026-11-20 Kalibrasyon Notu**: Bu belgedeki bazı uygulama ayrıntıları mevcut ana dalın gerisinde kalmıştır (beceri sayısı 4→10, sıkıştırma formülü, CUSTOM çerçeveleri 3→11, HITL uç noktaları, AgentScope sürümü ve kurulum örnekleri). Katman bazında en güncel bilgiler için [Arka Uç Mimarisi Detayları](backend-architecture.tr.md) Bölüm 5 ve Ek C düzeltme cetvelini esas alın; bu belge tasarım amacını ve tarihsel açıklamaları korur, belirli sayılara atıfta bulunmadan önce lütfen kodu kontrol edin.

![Ajan İstek Akışı](images/ai-flow.svg)

[Bu görsel net görünmüyor mu? Büyüterek görüntüle →](diagrams.tr.html#ai-flow)

## 1. Çoklu Ajan Kayıt Modeli

Bir ajan sabit kodlanmış tekil bir nesne (singleton) değil, kayıt defterindeki bir fabrikadır. Starter, `ObjectProvider` aracılığıyla tüm
`AguiAgentRegistryCustomizer` örneklerini toplar ve kayıt defteri hazır olduğunda geri çağırım yapar:

```java
@Bean
public AguiAgentRegistryCustomizer assistantAgentRegistryCustomizer() {
    return registry -> registry.registerFactory(
        AssistantAgentFactory.AGENT_ID,      // "smartdock-assistant"
        agentFactory::createFromLogin);      // Oturum açan kiracıya göre geç (lazy) oluşturulur
}
```

| Odak Noktası | Davranış |
|---|---|
| Yönlendirme | `POST /agui/run/{agentId}`; `agentId` belirtilmediğinde `app.agui.default-agent-id` (varsayılan: `smartdock-assistant`) devreye girer |
| Oluşturma Zamanı | İlk istek iş parçacığında oturum açmış kiracıya göre tembel (lazy) oluşturulur; model yapılandırması olmayan kiracılar `AiNotConfiguredException` alır, sessiz düşürme yapılmaz |
| Örnek Granülerliği | Her yeni oturumda (`userId + threadId`) yeni bir örnek oluşturulur; `AssistantRuntimeContextResolver` yapısının kiracı kapsamıyla birlikte oturum izolasyonu sağlanır |
| Paylaşılan Yetenekler | Araç kaydı, yetki bağlamı, bellek, beceriler, PII, faturalandırma, AGUI olayları ve durum depolama motor tarafından merkezi olarak sağlanır |
| Çoklu Ajan | Tek bir çalışma zamanına birden fazla fabrika kaydedilebilir; kiracı, sağlayıcı yapılandırması ve faturalandırma defteri ortak kullanılır. İşbirlikçi orkestrasyon (handoff/ekip: bir ajanın görevi diğerine devretmesi veya ekip halinde iş bölümü yapması) fabrika katmanında ayrıca uygulanmalıdır |

## 2. ReActAgent Kurulumu

Aşağıdaki kod `AssistantAgentFactory` kaynağından alınmıştır (okunabilirlik için satır sonları eklenmiş ve parametreler sadeleştirilmiştir; sıralama gerçek kurulumla birebir aynıdır):

```java
Model innermost = new ThinkingTierModelDecorator(
        modelFactory.buildModel(cfg, aguiThreadId), aguiThreadId,
        capabilityService.matchCapability(tenantId, cfg.getProvider(), cfg.getModelName()));

innermost = new SkillInjectModelDecorator(innermost, aguiThreadId, identity.getRoleLevel());
innermost = new DateInjectModelDecorator(innermost);
if (memoryOn) {
    innermost = new MemoryInjectModelDecorator(
        innermost, memoryService, tenantId, userId);
}

Model model = new BillingModelDecorator(
        new AssistantPiiModelDecorator(innermost, piiFilter, tenantId),
        cfg, userId, aiBillingService, tenantWalletService,
        modelPriceService, costLedger, aguiThreadId)
    .creditService(creditService)
    .keyPool(providerKeyPool);

Toolkit toolkit = new Toolkit();
PermissionContextState.Builder pb = PermissionContextState.builder();
Set<String> registered = ToolRegistry.registerAll(toolkit, identity, deps, pb);
registered.addAll(providerToolRegistry.registerProviders(toolkit, identity, aguiThreadId, pb));

ReActAgent agent = ReActAgent.builder()
    .name("smartdock-assistant")
    .sysPrompt(PromptAssets.filterCheatsheet(
        PromptAssets.sysPrompt(memoryOn, false), registered)
        + SkillAssets.catalog(identity.getRoleLevel()))
    .model(model)
    .stateStore(stateStore)
    .toolkit(toolkit)
    .permissionContext(pb.build())
    .middleware(new AssistantCompactionMiddleware(
        workspaceManager, new CompactionSummaryModel(model),
        AssistantCompactionAssets.buildConfig(
            AssistantCompactionPolicy.deriveTriggerTokens(
                cfg.getContextWindow(), cfg.getMaxTokens())),
        conversationService))
    .enablePendingToolRecovery(true)
    .build();
```

Yeni bir ajan eklerken `name`, sistem istemi ve araç yüzeyi iş gereksinimlerine göre uyarlanabilir; geri kalan kurulum sırası doğrudan yeniden kullanılabilir.

## 3. Model Dekoratör Zinciri

Dekoratörler modeli içten dışa doğru sırayla sarar. Bu sıralama rastgele değildir: içe yaklaştıkça modele, dışa yaklaştıkça istek sınırına yaklaşılır.

| Sıra | Dekoratör | Sorumluluk | Anahtar / Açıklama |
|---|---|---|---|
| 1 (En iç) | `ThinkingTierModelDecorator` | `fast/balanced/deep` değerini yerel parametrelere çevirir: `reasoning_effort` veya `thinking.type` | `balanced` enjekte edilmez, sunucu varsayılanı kullanılır |
| 2 | `SkillInjectModelDecorator` | Kullanıcının seçtiği beceri metnini yalnızca mevcut turda enjekte eder, oturum belleğine yazmaz | `skillId` istekle birlikte gönderilir; seçimi kaldırıldığında tamamen kalkar |
| 3 | `DateInjectModelDecorator` | Mesajların sonuna "Bugün …" tarih çapasını ekler | Tur bazlı dinamik alan; önbellek önekine dokunmaz |
| 4 | `MemoryInjectModelDecorator` | Kiracı içi uzun süreli belleği enjekte eder | Yalnızca kiracıda `memoryEnabled=1` ayarlı olduğunda eklenir |
| 5 | `AssistantPiiModelDecorator` | Dış ağa çıkmadan önce ad, telefon, kimlik ve e-posta bilgilerini maskeler | PII içte, faturalandırma dışta |
| 6 (En dış) | `BillingModelDecorator` | Cüzdan/kredi faturalandırması, tur maliyeti özeti, sağlayıcı anahtar havuzu bildirimi | Öncelikle modelin usage verisini kullanır; yoksa giden karakter sayısına göre tahmin eder |

**PII neden faturalandırmanın iç katmanındadır**: PII dekoratörü yerel modelin hemen dışını sarar, böylece modele fiilen gönderilen içerik zaten maskelenmiş olur;
faturalandırma dekoratörü en dış katmandadır, öncelikle modelin döndürdüğü usage bilgisini kullanır ve yalnızca bu bilgi eksik olduğunda giden mesajlara göre token tahmini yapar; deftere yalnızca kullanım miktarı ve tutar kaydedilir,
konuşma metninin tamamı yazılmaz.

**Beceri enjeksiyonu neden belleğin iç katmanındadır**: Beceri metni mevcut tura özgü geçici bir sistem talimatıdır ve bellek dekoratörünün iç katmanında yer alır;
dekoratörlerin tamamı mesaj listesinin sonuna ekleme yaptığından gerçek mesaj sırası `[orijinal..., bellek-bölümü, tarih-bölümü, beceri-bölümü]` şeklindedir. Beceri bölümü oturum belleğine yazılmaz; seçimi kaldırıldığında tamamen kalkar.

## 4. Beceri ve İstem Varlıkları

**Beceri Kütüphanesi (kademeli açıklama: önce yalnızca tek cümlelik bir özet sunulur, model işe yarayacağına karar verirse tam metni çeker; B partisinden itibaren resmi çerçeve tarafından yüklenir)**:

- Beceri varlıkları resmi **SKILL.md biçimindedir**: `resources/skills/<beceri-adi>/SKILL.md`, YAML frontmatter (dosya başlığında YAML ile yazılan üstveri alanı: `name/description/version/displayName/minRole`) + gövde metni; **frontmatter içindeki tek cümlelik açıklama (description), modelin bu beceriyi ne zaman kullanacağına karar verirken dayandığı tek ölçüttür** (eski triggers tetikleyici sözcük mekanizması 2026-10-28 tarihinde kaldırılmıştır, yazılsa bile dikkate alınmaz);
- Yükleme işlemi resmi **katmanlı AgentSkillRepository deposu** (`AssistantSkillSource`) üzerinden yürütülür: classpath `/skills` (yerleşik) → `config/skills/<beceri-adi>/SKILL.md` (dağıtım zamanı geçersiz kılma/ekleme/silme; aynı isimde sonraki katman kazanır) → **çevrimiçi veritabanı katmanı** (Yetenek Merkezi `/ai/assistant-caps?s=skills` üzerinden doğrudan düzenlenir, en yüksek önceliğe sahiptir; 2026-10-28'den itibaren kullanımda olup 2026-12-11'de Yönetim Konsolu'ndan Yetenek Merkezi'ne taşınmıştır); eski `config/prompts/skills/*.md` düz geçersiz kılma yolu kullanımdan kaldırılmıştır;
- Sistem istemindeki beceri kataloğu bölümü, her çağrıda resmi **DynamicSkillMiddleware** tarafından dinamik olarak yeniden oluşturulur (görünürlüğü alt sınıfımız `AssistantSkillGateMiddleware` yönetir);
- Gövde metninin bağlama girdiği üç yolun tamamı aynı kapıdan geçer (frontmatter `minRole` + kiracı araç anahtar matrisindeki `skill:<beceri-adi>` satırları; off = çıkarılır, member/admin = yetki eşiği yalnızca yükseltilebilir, düşürülemez; **devre dışı bırakılan beceriler tüm roller için tamamen maskelenir ve süper yöneticilere bile görünmez**): modelin resmi `load_skill_through_path` çağrısıyla kendisinin çekmesi, kullanıcının ilgili turda seçerek enjekte etmesi (`SkillInjectModelDecorator`) ve `view_skill` aracıyla yedek olarak çekilmesi;
- Anahtar matrisindeki değişiklikler kurulum yüzeyi parmak izi aracılığıyla önbellekteki oturumları geçersiz kılar; devam eden konuşmaları yarıda kesmeden **bir sonraki yeni oturumda geçerli olur**;
- Tek bir beceri gövdesi için üst sınır **20000 karakterdir**; bu sınırı aşan kayıtlar reddedilir;
- Katmanlı geçerlilik süresi: **çevrimiçi veritabanı katmanındaki değişiklikler kaydedildikten sonra saniyeler içinde devreye girer** (Redis yayınıyla anında geçersiz kılma, 30 saniye yedek süre); `config/skills` dağıtım dizini katmanındaki değişiklikler hala yeniden başlatma gerektirir; konteyner dağıtımlarında `config/skills` dizini ayrıca bağlanmalıdır;
- Eski gömülü beceri sabitleri tablosu (`SkillAssets.SKILLS`), sıfır sapma koruma birim testleri için referans kaynağı olarak emekliye ayrılmıştır.

Yerleşik örnek beceriler: `create-mission` (görev oluşturma), `create-template` (şablon oluşturma),
`data-reading` (veri yorumlama), `urge-wording` (hatırlatma/takip metni, yalnızca taslak metin hazırlar, göndermez).

**İstem Varlıkları**:

- Bölümlere ayrılmış varlıklar: rol, disiplin, bellek, yönlendirme, yerleşim, grafik protokolü ve hızlı başvuru kartı;
- Harici `config/prompts/<file>` ile geçersiz kılınabilir (yol ve önbellek kuralları yukarıdakiyle aynıdır); boş olması veya okunamaması durumunda önce classpath'e, ardından gömülü sabitlere geri döner;
- `PromptAssets.filterCheatsheet`, hızlı başvuru kartını **fiilen kayıtlı araç adlarına** göre kırparak modelin göremediği araçların istemde yer almasını önler;
- Hatırlatma/takip disiplini bölümü yalnızca oturum kayıt yüzeyi takip araçlarını içerdiğinde eklenir; mevcut platformda ve demoda takip aracı bulunmadığından çalışma zamanında eklenmez;
- Beceri kataloğu `minRole` değerine göre kırpılır; böylece üye kataloğunda yayıncı/yönetici becerileri görünmez.

## 5. Bağlam, Durum ve Güvenilirlik

| Yetenek | Uygulama |
|---|---|
| Oturum Durumu | `JdbcAgentStateStore` + `PostgresDialect`; tablolar `agentscope` şemasında önceden oluşturulur, `autoCreateTable=false` |
| Bağlantı İzolasyonu | `SearchPathDataSource` vekili (proxy): bağlantı ödünç alındığında `SET search_path TO agentscope, public` çalıştırılır, havuza iade edilmeden önce eski haline döndürülür |
| Otomatik Sıkıştırma | `AssistantCompactionMiddleware`, `CompactionMiddleware` sınıfından miras alır; varsayılan kiracı eşiği **60000 token** olup yaklaşık 1/10'u korunur (alt sınır 2000) |
| Sıkıştırma İşareti | Sıkıştırma sonrasında oturuma bir ayırıcı yazar, böylece ön yüz "Sıkıştırıldı" durumunu gösterebilir; ayrıca Oturum Yönetimi sayfasından manuel olarak da tetiklenebilir |
| Kurtarma | `enablePendingToolRecovery(true)` sonuçsuz kalan `tool_use` kayıtlarını işler; başlangıçta askıda kalan `asking` durumlarını `allowed` olarak günceller |
| Oturum Önbelleği | Oturum başına ajan kurulur; model seçimi veya özel kapsam parmak izi değiştiğinde geçersiz kılınıp yeniden oluşturulur (eski arayüz üzerinden web aramasının açıkça kapatılması da buna dahildir); beceriler ve düşünme kademesi her istekte okunur ve bir sonraki turda geçerli olur |
| Kiracı İzolasyonu | Araç kimlik anlık görüntüsü `userId/tenantId` değerine bağlanır; kullanılabilir model yapılandırma satırı olmadığında hata fırlatır, sessizce platform yapılandırmasına geri dönmez |

## 6. AGUI Olay Protokolü Tam Listesi

**Uç Nokta**: `POST ${VITE_APP_BASE_API}/agui/run/{agentId}` (geliştirme ortamında `/dev-api`, Vite tarafından 8090 portuna yönlendirilir).
Ön yüz, SSE çerçevelerini okumak için `fetch` + `ReadableStream` kullanır (`EventSource` yerine); böylece `Authorization` açıkça taşınabilir.

AgentScope 2.0.3 içindeki `AguiEventType` toplam **28 tür** içerir:

| Grup | Olaylar |
|---|---|
| Run (3) | `RUN_STARTED`, `RUN_FINISHED`, `RUN_ERROR` |
| Text (4) | `TEXT_MESSAGE_START`, `TEXT_MESSAGE_CONTENT`, `TEXT_MESSAGE_END`, `TEXT_MESSAGE_CHUNK` |
| Tool (5) | `TOOL_CALL_START`, `TOOL_CALL_ARGS`, `TOOL_CALL_END`, `TOOL_CALL_RESULT`, `TOOL_CALL_CHUNK` |
| State / Activity (5) | `STATE_SNAPSHOT`, `STATE_DELTA`, `MESSAGES_SNAPSHOT`, `ACTIVITY_SNAPSHOT`, `ACTIVITY_DELTA` |
| Reasoning (7) | `REASONING_START`, `REASONING_MESSAGE_START`, `REASONING_MESSAGE_CONTENT`, `REASONING_MESSAGE_END`, `REASONING_MESSAGE_CHUNK`, `REASONING_END`, `REASONING_ENCRYPTED_VALUE` |
| Step (2) | `STEP_STARTED`, `STEP_FINISHED` |
| Raw / Custom (2) | `RAW`, `CUSTOM` |

Standart olayların yanı sıra `AssistantEventEnricher` aşağıdaki CUSTOM çerçevelerini iletir:

| Çerçeve Adı | Kullanım Amacı |
|---|---|
| `plan` | `submit_plan` tarafından üretilen plan kartı (adımlar, durum, üç düğme) |
| `todo` | `todo_write` tarafından üretilen oturum kontrol listesi |
| `cost_meta` | Mevcut turun tutarı ve token sayısı (ön yüz yalnızca görüntüler, kendi başına fiyat hesaplamaz) |

## 7. Yönetim ve Operasyon Yüzeyleri

Ajan, ana sohbet hattının yanı sıra bir dizi yönetim sayfası ve arayüzle birlikte gelir (denetleyiciler
`ruoyi-assistant` içindeki `controller/` paketinde, ön yüz sayfaları ise `views/smartdock/assistant/` altında yer alır):

| Yüzey | İçerik |
|---|---|
| Oturum Yönetimi Sayfası | Oturum listesi, mesaj yeniden oynatma, yeniden adlandırma, dışa aktarma, kurtarma ve yönetişim (yönetici panelinden temizlenebilir) |
| Bellek Yönetimi Sayfası | Kiracı uzun süreli bellek kayıtlarının görüntülenmesi ve bakımı |
| Asistan Yönetimi Sayfası (Yönetici) | Kullanım istatistikleri, oturum yönetişimi, web araması yapılandırması ve bağlantı testi, duyuru yayımlama/geri çekme, geri bildirim listesi ve istatistikleri, kota geçersiz kılma (kullanıcı bazlı günlük kota ezme veya devre dışı bırakma) |
| Yetenek Panoraması | `AssistantCapabilityPanoramaController`, "ajanımda neden belirli bir yetenek yok?" sorusunu teşhis etmek için mevcut kiracının kullanabileceği model/araç/anahtar yüzeyini çıktılar |
| HITL | `AssistantHitlController`, onay kartlarından gelen onaylama/iptal işlemlerini karşılar ve asıl çalışmayı (run) sürdürür |
| Ekler | `AssistantAttachmentController`, mevcut oturumun eklerini yönetir ve `read_attachment` aracı tarafından okunmasını sağlar |
