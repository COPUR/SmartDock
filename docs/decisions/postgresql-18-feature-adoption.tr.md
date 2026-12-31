[中文](postgresql-18-feature-adoption.md) | [English](postgresql-18-feature-adoption.en.md) | **Türkçe**

# PostgreSQL 17 -> 18 Sürüm Notları Farkı ve Özellik Benimseme Kaydı (SMD-38)

- **Yükseltme Kapsamı**: `postgres:17-alpine` -> `postgres:18-alpine@sha256:8b91ad9fee480dd9c050dd82285299bd6922db2a7cf19afb00fdb936ec561ce5` (PostgreSQL 18.7)
- **İzlenebilirlik**: `SMD-38` / `UC-SMD-07` / `SMD-FS-07` / `SMD-F21`
- **Doğrulama Kapısı**: `scripts/check_pg18_adoption.py` (`scripts/ci_gate.py` tarafından zorunlu tutulur)

## 1. PostgreSQL 17 -> 18 Sürüm Notları Farkı ve Özellik Benimseme Matrisi

| PostgreSQL 18 Yeteneği | Üst Kaynak Değişiklik Özeti (17 -> 18) | SmartDock Kararı | Mühendislik Gerekçesi |
|---|---|---|---|
| **Asenkron G/Ç (`io_method`)** | Sıralı taramaları, bitmap yığın taramalarını ve `VACUUM` ön okumalarını hızlandıran asenkron G/Ç alt sistemini (`io_method = worker \| io_uring \| sync`, varsayılan `worker`) getirir. | **Benimsendi (varsayılan `io_method=worker`)** | `io_uring` seccomp gevşetmelerine veya yükseltilmiş Linux yeteneklerine gerek duymadan standart ayrıcalıksız Docker konteynerlerinde kutudan çıktığı haliyle bloklamayan ön okuma kazancı sağlar. |
| **B-tree Skip Scan ve Planlayıcı İyileştirmeleri** | Öncül indeks sütunları düşük kardinaliteye sahip olduğunda ve öncül önekte eşitlik koşulu belirtilmediğinde B-tree atlamalı taramayı etkinleştirir; ayrıca hesaplanmış sütunlarda sanal üretilmiş sütunları (virtual generated columns) varsayılan yapar. | **Benimsendi (şeffaf motor yükseltmesi)** | Şema değişikliği gerektirmeden çapraz kiracı analizlerinde ve arka plan bakım taramalarında SmartDock'un çok kiracılı `(tenant_id, ...)` bileşik indekslerine doğrudan performans katkısı sağlar. |
| **Yerleşik UUIDv7 (`uuidv7()`)** | Eklenti gerektirmeden doğrudan SQL içinde RFC 9562 zaman damgası sıralı `uuidv7()` üretimini ekler. | **Birincil Anahtarlar İçin Gerekçeli Benimsememe** | SmartDock'un katmanlar arası mimari kuralı tüm MyBatis-Plus varlıklarında ve ön uç JSON serileştirmesinde 64 bit Snowflake `ASSIGN_ID` (`bigint`) birincil anahtarlarını zorunlu kılar. `bigint` anahtarları değiştirmek yabancı anahtar ilişkilerini ve API sözleşmelerini bozar; `uuidv7()` yalnızca isteğe bağlı dış korelasyon belirteçleri için SQL işlevi olarak kullanılabilir. |
| **`OLD` ve `NEW` Takma Adlarıyla `RETURNING`** | `INSERT`, `UPDATE`, `DELETE` ve `MERGE` `RETURNING` ifadelerinin tek seferde hem değişiklik öncesi (`OLD.*`) hem değişiklik sonrası (`NEW.*`) satır değerlerini döndürmesine olanak tanır. | **Uygulama SQL Katmanında Ertelendi** | Mevcut `RunLedgerService` ve profil durum geçişi SQL ifadeleri yalnızca nihai durum sütunlarını döndürür ve mevcut MyBatis-Plus eşleyicileri ile `pgjdbc` 42.7.x sorgularıyla tam uyumludur. Tüm ortamlar PostgreSQL 18+ sürümüne geçtikten sonra fark denetimi sorguları için onaylı desen olarak işaretlenmiştir. |
| **Docker Ana Sürüm `PGDATA` Düzeni (`/var/lib/postgresql`) ve `pg_upgrade`** | Resmi `postgres:18` / `postgres:18-alpine` konteyner imajları `VOLUME /var/lib/postgresql` ve `PGDATA=/var/lib/postgresql/18/docker` (`pg_ctlcluster` uyumlu düzen) kullanır; eski `/var/lib/postgresql/data` yoluna bağlama yapılırsa güvenli şekilde başlamayı reddeder. Ayrıca `pg_upgrade` artık ana sürüm geçişlerinde planlayıcı istatistiklerini korur. | **Benimsendi (`./data/postgres:/var/lib/postgresql`)** | `deploy/docker-compose.yml` dosyası `./data/postgres:/var/lib/postgresql` bağlamasını kullanacak şekilde güncellendi; böylece veriler `18/docker` altında düzenli tutulur ve gelecekteki ana sürüm geçişlerinde tek bağlama sınırı içinde `pg_upgrade --link` çalıştırılabilir. |
| **Varsayılan Veri Sayfası Sağlama Toplamları (`initdb`)** | `initdb` artık veri sayfası sağlama toplamlarını (`--data-checksums`) varsayılan olarak etkinleştirerek sessiz depolama bozulmalarını erken yakalar. | **Benimsendi** | Yeni SmartDock kurulumları konteynerin ilk başlatılmasında veri sayfası sağlama toplamları açık olarak oluşturulur. |

## 2. Uyumluluk Doğrulama Özeti

1. **İlk Başlatma ve Temel SQL (`deploy/sql/initdb/`)**: Varsayılan sekiz başlatma betiğinin tamamı (`00_extensions.sql`, `01_schema.sql`, `02_reference.sql`, `03_identity.sql`, `04_role_menu.sql`, `06_profile_protocol.sql`, `07_analytics.sql`, `08_migrations.sql`) `postgres:18-alpine` üzerinde sıfır hatayla çalışır; `05_demo_data.optional.sql` dosyası `/docker-entrypoint-initdb.d` dışında tutularak varsayılan kurulumda demo hesabı oluşturmaz.
2. **Şema Denetimi (`deploy/sql/verify-schema.sql`)**: `public` ve `agentscope` şemalarında 0 eksik tablo/sütun döndürür ve `Asia/Shanghai` (`GMT+8`) oturum saat dilimi uyumunu doğrular.
3. **JDBC ve Kalıcılık (`RunLedgerRealDbTest`)**: Canlı PostgreSQL 18 konteynerine karşı `pgjdbc` üzerinden çalıştırılarak iyimser durum geçişleri, kiracı yalıtımı koşulları, `COALESCE` güncellemeleri ve `RETURNING` korumaları doğrulanmıştır.

## 3. PostgreSQL 17 -> 18 Mevcut Veritabanı Yükseltme Kılavuzu

PostgreSQL ana sürümleri farklı disk katalog biçimleri kullandığından ve resmi Docker PostgreSQL 18 imajı konteyner depolama bağlama noktasını `/var/lib/postgresql/data` yerine `/var/lib/postgresql` (`18/docker`) konumuna taşıdığından, mevcut PostgreSQL 17 Compose kurulumlarında veri dizini taşınmadan yalnızca imaj etiketi değiştirilmemelidir. Aşağıdaki yedekleme ve geri yükleme adımlarını izleyin:

1. **PostgreSQL 17 çalışır durumdayken doğrulanmış tam yedek alın**:
   ```bash
   cd /opt/smartdock/deploy
   bash scripts/backup.sh backups/pre-pg18-upgrade.dump
   ```
2. **Uygulama ve veritabanı konteynerlerini durdurun ve PostgreSQL 17 veri dizinini arşivleyin**:
   ```bash
   docker compose stop backend converter postgres
   docker compose rm -f postgres
   mv data/postgres "data/postgres-pg17-bak-$(date +%Y%m%d-%H%M%S)"
   mkdir -p data/postgres
   ```
3. **Güncel `deploy/docker-compose.yml` (`postgres:18-alpine@sha256:...` ve `/var/lib/postgresql` bağlaması) ile PostgreSQL 18 servisini başlatın**:
   ```bash
   docker compose up -d postgres
   ```
4. **Yükseltme öncesi `pg_dump` yedeğini `pg_restore` (`restore-db.sh --recreate`) ile geri yükleyin ve birleşik doğrulamayı çalıştırın**:
   ```bash
   bash scripts/restore-db.sh --yes --recreate --no-start backups/pre-pg18-upgrade.dump
   docker compose up -d backend frontend
   bash scripts/verify.sh
   ```
5. **Geri Alma**: Konteynerleri durdurun, arşivlenen `data/postgres-pg17-bak-*` dizinini önceki `deploy/docker-compose.yml` ile birlikte yeniden `data/postgres` konumuna taşıyın ve `docker compose up -d` çalıştırın.
