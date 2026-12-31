[中文](redis-8-feature-adoption.md) | [English](redis-8-feature-adoption.en.md) | **Türkçe**

# Redis 7 -> 8 Sürüm Notları Farkı ve Özellik Benimseme Kaydı (SMD-39)

- **Yükseltme Kapsamı**: `redis:7-alpine` / `redis:7.2.8` -> `redis:8-alpine@sha256:7c001f908c1ff6b7cb87fabf75dce17abea4de0f4a4a1e26d94a43a7c2a4ddb2` (Redis 8.12.2)
- **İzlenebilirlik**: `SMD-39` / `UC-SMD-07` / `SMD-FS-07` / `SMD-F21`
- **Doğrulama Kapısı**: `scripts/check_redis8_adoption.py` (`scripts/ci_gate.py` tarafından zorunlu kılınır)

## 1. Redis 7 -> 8 Sürüm Notları Farkı ve Özellik Benimseme Matrisi

| Redis 8 Yeteneği | Üst Kaynak Değişiklik Özeti (7 -> 8) | SmartDock Kararı | Mühendislik Gerekçesi |
|---|---|---|---|
| **Hash Alanı Süre Dolumu (`HEXPIRE` / `HSETEX` / `HGETEX`)** | Tek bir Hash anahtarı içinde alan bazlı atomik süre dolumu ve okuma için `HSETEX` / `HGETEX` / `HGETDEL` komutlarını genişletir. | **Ertelendi (Şimdilik Gerekçeli Benimsememe)** | SmartDock'taki `PlusSpringCacheManager` (`RMap` / `RMapCache`) ve `PlusSaTokenDao` (`RBucket` + `Duration` TTL), süre dolumunu Redisson 3.52.0 soyutlamaları ve anahtar düzeyi TTL üzerinden yönetir. Ham `HEXPIRE`/`HSETEX` çağrısı Redisson codec ve önek eşlemesini baypas edeceğinden, Redisson birinci sınıf Redis 8 hash-alan TTL API'si sunana kadar ertelendi. |
| **Asenkron G/Ç İş Parçacıkları ve Komut Motoru (`io-threads`)** | Daha düşük kuyruk gecikmesi ve daha yüksek aktarım hızı için G/Ç iş parçacıklarını (`io-threads`), çekirdek komut yürütmeyi, çoğaltma akışını ve AOF yeniden yazım yollarını optimize eder. | **Benimsendi (Motor Varsayılanı; `io-threads` varsayılanda tutuldu)** | SmartDock, Redis 8'in daha hızlı komut döngüsü ve AOF verimliliğinden doğrudan yararlanır; `deploy/docker-compose.yml` içindeki 1.0 CPU sınırında (`cpus: 1.0`) iş parçacığı çekişmesini önlemek için `io-threads` varsayılan değerinde bırakılmıştır. |
| **Yerleşik Veri Yapıları (JSON, Time Series, Olasılıksal / Bloom & Cuckoo Filtreleri, Vector Sets ve Query Engine)** | JSON, Zaman Serisi, Bloom/Cuckoo/Top-K, Query Engine ve yeni Vector Sets (`VADD` / `VSIM`) yeteneklerini doğrudan Redis 8 imajlarına dahil eder. | **Gerekçeli Benimsememe** | SmartDock kalıcı alan verilerini, analitik kayıtlarını ve vektörleri PostgreSQL 18 üzerinde saklar; Redis yalnızca `maxmemory 256mb` + `volatile-lru` altında geçici önbellek, dağıtık kilit (`RLock`), hız sınırlama (`RRateLimiter`) ve Sa-Token oturum/yenileme belirteci depolaması içindir. Redis'e ek JSON/vektör dizinleri yüklemek 256 MB bellek sınırını zorlar ve PostgreSQL 18 ile veri çoğaltmasına yol açar. |
| **Redisson 3.52.0 Protokol ve Lua Uyumluluğu (`RBucket`, `RLock`, `RRateLimiter`, Sa-Token)** | Redisson kilit, hız sınırlayıcı ve önbellek yöneticilerinin kullandığı RESP2/RESP3 protokol semantiğini ve Lua betiklerini (`EVAL` / `EVALSHA`) korur. | **Benimsendi ve Doğrulandı** | Canlı `redis:8-alpine` (Redis 8.12.2) üzerinde Redisson 3.52.0 ile önbellek okuma/yazma/TTL (`RBucket`), dağıtık kilit karşılıklı dışlama ve serbest bırakma (`RLock`), hız sınırlama izin tüketimi ve pencere yenilenmesi (`RRateLimiter`) ile yenileme belirteci döndürme (atomik döndürme, eski belirteci geçersiz kılma ve TTL koruma) doğrulandı. |
| **Kalıcılık ve Güvenlik (`--requirepass`, `--appendonly yes`, `BGSAVE`)** | Redis 7'den geçişte RDB/AOF geriye dönük uyumluluğunu korur; çok parçalı AOF ve parolalı istemci oturumlarını destekler. | **Benimsendi** | `deploy/docker-compose.yml`, `--requirepass`, `--appendonly yes`, `--maxmemory 256mb` ve `--maxmemory-policy volatile-lru` ayarlarını `REDISCLI_AUTH` sağlık kontrolüyle birlikte zorunlu kılar. |

## 2. Uyumluluk Doğrulama Özeti

1. **Compose ve Tedarik Zinciri Sabitleme**: Hem `deploy/docker-compose.yml` hem de `backend/script/docker/docker-compose.yml`, `redis:8-alpine@sha256:7c001f908c1ff6b7cb87fabf75dce17abea4de0f4a4a1e26d94a43a7c2a4ddb2` imajını sabitler; `scripts/check_container_digests.py` ve `scripts/check_redis8_adoption.py` kapılarından geçer.
2. **Canlı Redis 8 + Redisson 3.52.0 Entegrasyon Doğrulaması**: `--requirepass` ve `--appendonly yes` ile başlatılan geçici `redis:8-alpine` (Redis 8.12.2) konteyneri üzerinde çalıştırıldı:
   - **Önbellek (`RBucket`)**: TTL'li nesne yazma/okuma, süre dolumu ve silme doğrulandı.
   - **Dağıtık Kilit (`RLock`)**: Kilit alma, başka iş parçacığının `tryLock` girişimini reddetme ve kilit bırakma devri doğrulandı.
   - **Hız Sınırlama (`RRateLimiter`)**: `trySetRate(RateType.OVERALL, 3, Duration.ofSeconds(2))` ile ilk 3 iznin verilmesi, 4. isteğin reddedilmesi ve pencere sonrası yenilenme doğrulandı.
   - **Yenileme Belirteci Döndürme**: Sa-Token tarzı belirteç döndürme (eski yenileme belirtecini TTL ile saklama, yeni belirteç üretip eskisini anında silerek tekrar kullanımını engelleme, yeni belirteç TTL doğrulaması) test edildi.

## 3. Redis 7 -> 8 Operatör Yükseltme Kılavuzu

1. **Redis 7 çalışırken anlık görüntü alın ve `deploy/data/redis` dizinini yedekleyin**:
   ```bash
   cd /opt/smartdock/deploy
   docker compose exec -T redis sh -c 'REDISCLI_AUTH="$REDIS_PASSWORD" redis-cli --no-auth-warning BGSAVE'
   cp -a data/redis "data/redis-7-bak-$(date +%Y%m%d-%H%M%S)"
   ```
2. **Güncellenmiş `deploy/docker-compose.yml` (`redis:8-alpine@sha256:...`) dosyasını uygulayın ve Redis'i yeniden başlatın**:
   ```bash
   docker compose up -d redis
   docker compose exec -T redis sh -c 'REDISCLI_AUTH="$REDIS_PASSWORD" redis-cli --no-auth-warning INFO server | grep redis_version'
   ```
3. **Uygulama sağlığını doğrulayın**:
   ```bash
   bash scripts/verify.sh
   ```
4. **Geri alma**: `redis` konteynerini durdurun, arşivlenen `data/redis-7-bak-*` dizinini önceki sürümün `deploy/docker-compose.yml` dosyasıyla birlikte `data/redis` konumuna geri yükleyin ve `docker compose up -d redis` çalıştırın.
