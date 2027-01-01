[中文](CHANGELOG.md) | [English](CHANGELOG.en.md) | **Türkçe**

# Sürüm Notları (Changelog)

SmartDock sürümlerine ilişkin tüm önemli değişiklikler [Keep a Changelog](https://keepachangelog.com/en/1.1.0/) ve Anlamsal Sürümleme (SemVer) ilkelerine uygun olarak bu dosyada kayıt altına alınır.

---

## [2.0.0-i18n] - 2027-01-01 (`v2.0.0-i18n`)

`v2.0.0-i18n`, SmartDock'un küresel çok dilli kullanım ve tekrar üretilebilir açık kaynak teslimatı için kilometre taşı sürümüdür; **Çince (`zh-CN`), İngilizce (`en-US`) ve Türkçe (`tr-TR`)** dillerinde uçtan uca yerelleştirmenin yanı sıra tedarik zinciri güvenliği, işlem ve faturalandırma doğruluğu, betik sandbox sıkılaştırması, gözlemlenebilirlik ve LTS çalışma zamanı / veri katmanı yükseltmelerini bir araya getirir.

### 1. Çok Dilli Destek (`zh-CN` / `en-US` / `tr-TR`)

- **Tam Ön Uç Arayüz Yerelleştirmesi (`vue-i18n` 11.3)**: Yapay zekâ ajan çalışma alanı (sohbet akışı, dosya paneli, yükleme pencereleri, otomasyon düzenleyicisi, HITL yazma onay kartları, alt ajan dizini ve süreç satırları), Yetenek Merkezi, Uzman/Eklenti Pazarı, kredi/cüzdan faturalandırması ve Fiyatlandırma Merkezi, sandbox izleme ekranları ile Kullanıcı Profilleme ve Davranış Analizi görünümleri `zh-CN`, `en-US` ve `tr-TR` dillerine eksiksiz uyarlandı.
- **Arka Uç Mesaj Paketleri ve Üç Dilli Dokümantasyon**: Arka uç `i18n/messages` kaynakları birleştirildi; kök dizindeki `README.{md,en.md,zh.md}`, `AGENTS.{md,en.md,tr.md}`, `CONTRIBUTING.{md,en.md,tr.md}` ile `docs/` altındaki mimari, kurulum, sandbox, profil motoru, ajan motoru, yol haritası ve etkileşimli diyagram belgelerinin üç dilli karşılıkları yayımlandı.
- **Otomatik Dokümantasyon ve Dil Bağlantı Kapısı**: `scripts/check_docs_i18n_links.py` ile aynı dilde iç bağlantı hedeflemesi, başlık çapası doğrulaması, görsel `alt` metinleri, Mermaid diyagram çevirileri ve güvenlik uyarılarında çevrilmemiş metin kalmaması zorunlu kılındı.

### 2. Güvenlik Düzeltmeleri ve Tedarik Zinciri Sıkılaştırması

- **Açılışta Hata-Güvenli (Fail-Closed) Anahtar ve JWT Doğrulaması**: `EncryptKeyStartupRunner` ve `KbCredentialKeyStartupRunner`, servis başlangıcında `SMARTDOCK_AI_CONFIG_KEY`, `SMARTDOCK_MCP_HEADERS_KEY`, `SMARTDOCK_KB_CREDENTIAL_KEY` (birbirinden farklı 16/24/32 bayt ASCII anahtarlar) ve `SMARTDOCK_JWT_SECRET` değerlerini doğrular; eksik, hatalı uzunlukta veya eski yerleşik anahtar algılandığında servisi başlatmayı reddeder ve git deposunda hiçbir gizli bilgi tutulmaz.
- **Değişmez Konteyner Özet Sabitlemesi (`@sha256:`)**: Tüm Dockerfile taban imajları ile `deploy/docker-compose*.yml` ve `backend/script/docker/docker-compose.yml` içindeki servis imajları 64 haneli SHA-256 özetiyle sabitlenmiş ve `scripts/check_container_digests.py` kapısıyla koruma altına alınmıştır.
- **SHA-Sabitli GitHub Actions ve İzin Listesiz Gizli Bilgi Taraması**: `.github/workflows/pr-ci.yml` yalnızca `pull_request` tetikleyicisi ve en düşük `contents: read` yetkisiyle çalışır; tüm üçüncü taraf eylemler 40 karakterlik commit SHA ile sabitlenir, `gitleaks` taraması ve Apache-2.0 `LICENSE` / `NOTICE` bütünlük kontrolü her PR'da koşar.

### 3. Doğruluk ve Tutarlılık Garantileri

- **Yazma Öncesi İnsan Onayı (HITL)**: Varsayılan "Önce Sor" modunda tüm yazma araçları kalıcı veritabanı değişikliğinden önce durarak etki özetini içeren bir onay kartı sunar; iptal edildiğinde yan etki oluşmaz, onaylandığında işlem yürütülüp denetim kaydı yazılır.
- **Eşkuvvetli (Idempotent) Olay Defteri ve İstek Korumaları**: Profil motoru `(tenant, source, event_uid)` benzersiz kısıtıyla salt-eklenir (append-only) olay defteri kullanır; yinelenen iletimler güvenle yoksayılır ve yeniden oynatılabilir. Yazma uç noktaları `@RepeatSubmit` ve dağıtık kilitlerle korunur.
- **Çift Hatlı Kredi/Cüzdan Faturalandırması ve Marj Korumaları**: Açık kredi fiyatlandırması ile cüzdan kesintileri birleştirildi; Fiyatlandırma Merkezi'ndeki kırmızı/sarı minimum kâr marjı korumaları negatif marjlı hatalı yapılandırmaları ve mükerrer düşümleri engeller.
- **Uzman Ekibi Tamamlanma Mutabakatı ve İstek Tekilleştirme**: Çalışma satırı eksik olan ekip üyelerinin yanlışlıkla `completed` sayılması önlenerek `plan_json` üzerinden `partial` / `failed` mutabakatı sağlandı; AgentScope 2.1 çok turlu geçmiş aktarımları için `InputMessageDeduplicationMiddleware` devreye alındı.

### 4. Sandbox Sıkılaştırması (Varsayılan Kapalı)

- **Yerel Docker Yalıtım Rotası**: Tek kullanımlık konteynerler `--network none` ağ kesintisi, salt okunur kök dosya sistemi (read-only rootfs), root olmayan kullanıcı, kaldırılmış Linux yetenekleri (capabilities), `no-new-privileges` ve `1 CPU / 512 MiB / 128 PIDs` sınırlarıyla çalışır.
- **OpenSandbox HTTP Servis Rotası (Önerilen)**: Arka ucu ana makinedeki `docker.sock` erişiminden tamamen ayırarak `@sha256:` ile sabitlenmiş root olmayan araç imajları (`python:3.12-slim`) ve disk yazma kotalarıyla çalışan bağımsız HTTP denetim düzlemi üzerinden betik yürütür.

### 5. Gözlemlenebilirlik ve CI Kalite Kapıları

- **İş Parçacıkları Arası İz Yayılımı ve Tur Telemetrisi**: `context-propagation` 1.1.4 ile `traceId` MDC bağlamı Java 21 sanal iş parçacıkları (virtual threads), `@Async` görevler ve arka plan işçileri arasında kayıpsız taşınır; araç adımı süreleri, kredi tüketim kırılımı ve 90 günlük bilgi tabanı erişim denetim günlükleri sunulur.
- **Ücretsiz, Yerel-Öncelikli PR CI Kapısı (`scripts/ci_gate.py`)**: İş akışı güvenlik politikası, katı anonimlik kontrolü, atlanan veya zayıflatılan test yasağı, `gitleaks` taraması, katman duyarlı doğrulama ve **>=85% paket ve modül bazlı test kapsaması** zorunluluğunu uygular.

### 6. LTS ve Veri Katmanı Yükseltmeleri

- **Arka Uç Çalışma Zamanı ve Ajan Yığını**: Java 21 LTS (sanal iş parçacıkları etkin), Spring Boot `3.5.14`, Spring AI `1.1.5`, AgentScope `2.1.0`, Sa-Token `1.45.0` ve MyBatis-Plus `3.5.16`.
- **PostgreSQL 18 Yükseltmesi (`SMD-38`)**: Üretim Compose ve yedekleme araçları `/var/lib/postgresql` veri dizini düzeni, üç dilli özellik benimseme kayıtları ve `scripts/check_pg18_adoption.py` kapısıyla `postgres:18-alpine@sha256:...` sürümüne yükseltildi.
- **Redis 8 Yükseltmesi (`SMD-39`)**: Önbellek, dağıtık kilitler (`RLock`), hız sınırlayıcılar (`RRateLimiter`) ve yenileme belirteci depolaması Redisson `3.52.0` uyumluluk doğrulaması ve `scripts/check_redis8_adoption.py` kapısıyla `redis:8-alpine@sha256:...` (`--requirepass` ve `--appendonly yes`) sürümüne geçirildi.
- **Ön Uç Yığını**: Vue `3.5.30`, TypeScript, Element Plus `2.13.5`, Pinia `3.0.4`, Vue Router `5.0.3` ve Vue I18n `11.3.0`.

### 7. Yükseltme ve Etiketli Sürüm Başvuruları

- Sıfırdan kurulum, sürüm geçişi ve etiketli GitHub yayını adımları için [Dağıtım Kılavuzu](docs/deploy.tr.md), [PostgreSQL 18 Özellik Benimseme Kaydı](docs/decisions/postgresql-18-feature-adoption.tr.md), [Redis 8 Özellik Benimseme Kaydı](docs/decisions/redis-8-feature-adoption.tr.md) ve [v2.0.0-i18n Sürüm Hazırlık Kaydı](docs/decisions/v2-0-0-i18n-release.tr.md) belgelerine bakın.
