[中文](e7-platform-upgrade-roadmap.md) | [English](e7-platform-upgrade-roadmap.en.md) | **Türkçe**

# Epik E7: Özellik Benimseme Kapılı Platform ve Bağımlılık Yükseltme Yönetişimi ile RuoYi-Vue-Plus 6.x Benimsememe ADR'si (SMD-7 / SMD-34)

- **İzlenebilirlik**: `SMD-7` / `SMD-34` / `UC-SMD-BACKLOG` / `SMD-FS-BACKLOG` / `SMD-F-7`
- **Yönetişim Ayrımı**: Gemini (`agy`) tarafından taslaklandı; 2026-12-27 tarihinde Mühendislik Lideri (Engineering Lead) tarafından incelenip onaylandı (taslaklayan onaylamadı)
- **Otomatik Doğrulama Kapısı**: `scripts/check_e7_upgrade_gates.py` (`scripts/ci_gate.py` içine bağlı), bildirimsel manifest: [e7-upgrade-gates.yml](e7-upgrade-gates.yml)

## 1. RuoYi-Vue-Plus 6.x Dışlama / Benimsememe ADR'si (SMD-34)

- **Karar**: **Yukarı akış RuoYi-Vue-Plus 6.x açıkça benimsenmeyecektir (No-Adoption)**. SmartDock çok kiracılı (multi-tenancy) 5.6.1 tabanında kalır ve alt LTS çalışma zamanlarını kontrollü çekirdek zincir üzerinden bağımsız yükseltir.
- **Mühendislik Gerekçesi (Çok Kiracılı Yapıyı Koruma Değişmezi)**:
  1. SmartDock alan modelinin tamamı (profil olayları, analitik özetleri, yapay zekâ asistan sohbetleri/bellek/uzmanlar/harici bilgi tabanları ve kredi defterleri) `tenant_id` yalıtımı ile `TenantHelper` kurallarına dayanır.
  2. Yukarı akış RuoYi-Vue-Plus 6.x çok kiracılı yapıyı kaldırır/değiştirir; 6.x sürümüne geçmek kiracı yalıtımını, kiracı paketlerini ve kiracı kapsamlı yapay zekâ yönetişimini bozar.
  3. CI kapısı `backend/pom.xml` dosyasının RuoYi-Vue-Plus 6.x benimsemediğini ve `TenantHelper.java` dosyasının korunduğunu sürekli doğrular.

## 2. Sıralı Çekirdek Yükseltme Zinciri (Kesin Ön Koşul Sırası)

Her yükseltme, üç dilli sürüm notları farkı, yetenek bazında açık **Adopt (Benimse)** veya **No-Adoption / Deferred** kararı ve çalıştırılabilir CI kapısı gerektirir:

| Sıra | Kart | Hedef Yükseltme | Ön Koşul | Değerlendirilecek Platform Yetenekleri | Durum |
|---|---|---|---|---|---|
| 1 | `SMD-34` | RuoYi-Vue-Plus 6.x dışlama | — | Çok kiracılı yapıyı koruma (`tenant_id`, `TenantHelper`, kiracı paketleri, kiracı kapsamlı AI yönetişimi) | **Benimsememe Kaydedildi** |
| 2 | `SMD-35` | Java 21 -> **Java 25 LTS** | `SMD-34` | JEP 491 sanal iş parçacığı sabitleme giderimi, JEP 506 Scoped Values, JEP 519 Compact Object Headers, nesilsel GC | Planlandı (`pom.xml` şu an Java 21) |
| 3 | `SMD-36` | Spring Boot 3.5 -> **Spring Boot 4.2** | `SMD-35` | Modüler starter paketleri, **Jackson 3** geçişi, **Tomcat/Jetty** servlet konteyneri değerlendirmesi, Spring Framework 7 | Planlandı (şu an `3.5.14`) |
| 4 | `SMD-37` | Spring AI 1.1.5 -> **Spring AI 2.1.1** | `SMD-36` | Spring Boot 4.2 uyumluluğu, Advisor/araç çağrısı API farkı, AgentScope ana zincirine karşı arka plan sınırı | Planlandı (şu an `1.1.5`) |

> **Kapalı-Başarısız Sıralama Koruması**: CI, sıra dışı çekirdek sıçramalarını (örneğin Java 21 üzerindeyken Spring Boot 4.2'ye veya Spring Boot 3.5 üzerindeyken Spring AI 2.1.1'e geçmeyi) reddeder.

## 3. Bağımsız Özellik Kapılı Yükseltme Hatları

| Kart | Hedef Yükseltme | Durum | Kanıt ve CI Kapısı |
|---|---|---|---|
| `SMD-38` | PostgreSQL 17 -> **PostgreSQL 18** | **Tamamlandı** | [postgresql-18-feature-adoption.tr.md](postgresql-18-feature-adoption.tr.md) · `scripts/check_pg18_adoption.py` |
| `SMD-39` | Redis 7 -> **Redis 8** | **Tamamlandı** | [redis-8-feature-adoption.tr.md](redis-8-feature-adoption.tr.md) · `scripts/check_redis8_adoption.py` |
| `SMD-40` | Vite 7 -> **Vite 8** | Planlandı (şu an `7.3.2`) | Rolldown paketleyici, Lightning CSS ve Vitest/üretim paket bölme uyumluluğu değerlendirilmelidir |

## 4. Zorunlu Özellik Benimseme Kapısı Sözleşmesi

1. **Kör Sürüm Artışı Yoktur**: Her yükseltme üç dilli karar kaydı (`.md`, `.en.md`, `.tr.md`) yayımlar ve `docs/decisions/README.*` dizininde listelenir.
2. **Yetenek Bazlı Açık Karar**: Her büyük yukarı akış yeteneği açıkça **Adopt**, **No-Adoption** veya **Deferred** olarak kaydedilir.
3. **Çalıştırılabilir CI Denetimi**: Tamamlanan her hat `scripts/ci_gate.py` içine bağlı özel bir doğrulayıcı ve >= %85 kapsama ile teslim edilir.
