[中文](README.md) | [English](README.en.md) | **Türkçe**

# SmartDock Dağıtım Paketi

Bu dağıtım paketi = **tek sunuculu Docker Compose beşli yığını (postgres / redis / minio / backend / frontend) + isteğe bağlı OpenSandbox sandbox ortamı + tekrar çalıştırılabilir kurulum/yükseltme/yedekleme/temizleme/kaldırma betikleri seti + kurulum kılavuzu** (belge dönüştürme işçisi `converter` isteğe bağlı bir profile olup varsayılan olarak başlatılmaz).
Bu proje **PostgreSQL 17** kullanır; ön uç ağ geçidi monitor / warm-flow yönlendirme bölümlerini içermez.

## İçindekiler

```
deploy/
├── docker-compose.yml                  # Temel 5 servis; --profile tools OpenSandbox'ı, --profile conversion belge dönüştürmeyi başlatır
├── docker-compose.cloud-sandbox.yml    # Bulut OpenSandbox geçersiz kılması: bridge modu, 8080 yalnızca 172.17.0.1'e bağlanır
├── .env.example                        # Yapılandırma şablonu (ilk kurulumda install.sh rastgele anahtarları .env içine üretir)
├── ops/logrotate-smartdock             # Sunucu logrotate şablonu (install.sh tarafından /etc/logrotate.d/smartdock olarak kurulur)
├── sql/
│   ├── initdb/                 # İlk başlatmada otomatik çalışır: 00 eklentiler + 01..04 temel + 06/07 + 08 birleşik migrasyonlar (05 demo verisi varsayılan olarak atlanır)
│   └── verify-schema.sql       # Şema öz denetimi (0 satır çıktı = listedeki 154 tablonun tamamı mevcut)
├── scripts/
│   ├── install.sh                      # Üretim ilk kurulumu: anahtar doğrulama -> temel 5 servis -> kova/OSS yazma -> sandbox -> cron/logrotate -> verify
│   ├── upgrade.sh                      # Yükseltme/geri alma: paket doğrulama -> yedek -> tek işlem SQL -> jar/dist değişimi -> doğrulama; --rollback geri alır
│   ├── backup.sh                       # Veritabanı yedeği + N gün saklama (varsayılan 7; cron her gün 03:00)
│   ├── verify.sh                       # Birleşik doğrulama: anahtarlar/konteynerler/şema/saat dilimi/OSS/portlar/sandbox/logrotate
│   ├── cleanup.sh                      # Güvenli temizlik (varsayılan dry-run; --apply gerçekten siler): eski yedekler/geçici paketler/boşta imajlar ve derleme önbelleği
│   ├── remove.sh                       # Durdurma / kaldırma / çalışma verilerini silme (--purge için --yes gerekir)
│   ├── dump-db.sh                      # Çalışan veritabanının atomik yedeği (diske yazmadan önce doğrulanır)
│   ├── restore-db.sh                   # Yedek geri yükleme; --yes / --recreate / --no-start destekler
│   ├── export-remote-db.sh             # Erişilebilen herhangi bir PostgreSQL sunucusundan dışa aktarım (sunucular arası taşıma)
│   ├── dump-data.js                    # pg_dump olmadığında yalnızca veri dışa aktarım yedeği
│   ├── verify-schema.sh                # Eski şema + çekirdek veri doğrulama girişi (uyumluluk için korunur)
│   ├── lib.sh                          # Paylaşılan betik yardımcı işlevleri
│   ├── package.ps1 / package.sh        # Teslim paketi oluşturma: commit kaydı + manifest/md5/LF normalleştirme + yerel gizli anahtarları çıkarma
│   └── deploy.sh                       # Eski manuel başlatma betiği (yeni kurulumlar için install.sh kullanın)
├── backend/Dockerfile                  # JDK21 + GMT+8 + UTF-8 + PID 1 için exec (INSTALL_DOCKER_CLI=false iken docker istemcisini atlar)
├── frontend/{Dockerfile,nginx.conf}    # Port 80 ağ geçidi + /prod-api ters vekili + /oss/ salt okunur MinIO vekili + giriş hız sınırı ve güvenlik başlıkları
└── data/ logs/ backups/ update/ state/ # Çalışma zamanında oluşturulur (gitignore kapsamındadır)
```

## Hızlı Başlangıç (Yeni Bulut Sunucusu, `/opt/smartdock` Önerilir)

```bash
# 0) Sunucuda Docker 24+ ve Compose v2 kurulu olmalıdır (betik yalnızca kontrol eder; Docker kurmaz, güvenlik grubunu değiştirmez)
# Güvenlik duvarı / güvenlik grubu: YALNIZCA 22 ve 80 portlarına izin verin; 5432 / 6379 / 9000 / 9001 / 8080 portlarını ASLA internete açmayın (9001 için SSH tüneli kullanın)

# 1) Teslim paketini yükleyip /opt/smartdock dizinine açın
mkdir -p /opt/smartdock
tar -xzf smartdock-<tarih>.tar.gz -C /opt/smartdock --strip-components=1
cd /opt/smartdock/deploy

# 2) Tek komutla ilk kurulum (.env yoksa güçlü rastgele parolalar/anahtarlar üretir; gizli değerleri asla yazdırmaz; sandbox varsayılan olarak etkindir)
#    Harici bilgi tabanı kullanmadan önce .env içine SMARTDOCK_KB_CREDENTIAL_KEY ekleyin (ilk iki anahtardan farklı olmalıdır)
#    Konteyner içinde araç imajı derlemesi yavaşsa paket yansısı ana bilgisayar adını belirtin:
#    TOOLS_APT_MIRROR=mirrors.aliyun.com bash scripts/install.sh --public-url http://<genel-ip-veya-alan-adi>
bash scripts/install.sh --public-url http://<genel-ip-veya-alan-adi>[:port]

# 3) İlk yönetici hesabını oluşturun: tarayıcıda http://<IP>/bootstrap adresini açın
#    Tek kullanımlık belirteç deploy/.env içindeki SMARTDOCK_BOOTSTRAP_TOKEN değerindedir (herkese açık yerlere yapıştırmayın; yönetici oluşturulduktan sonra boşaltıp backend'i yeniden başlatın)
```

> Üretim temel yapılandırması **önceden tanımlı herhangi bir demo hesabı içermez** (admin/admin123 yoktur). Demo verisi gerektiğinde ilk başlatmanın ardından aşağıdakini manuel olarak çalıştırın:
> `docker compose exec -T postgres psql -U postgres -d smartdock -f /opt/smartdock/demo/05_demo_data.optional.sql`

İlk kurulum betiğinin gerçekleştirdiği sabit adımlar:

1. `.env` doğrulaması yapar: parolalar/JWT varsayılan değerlerde olamaz; zorunlu iki şifreleme anahtarı 16/24/32 karakter uzunluğunda ve birbirinden farklı olmalıdır, bilgi tabanı üçüncü anahtarı da (etkinleştirilmişse) kurallara uygun ve benzersiz olmalıdır; JWT en az 32 karakter olmalıdır; `SMARTDOCK_CONVERTER_TOKEN` gibi zorunlu alanları üretir;
2. `opensandbox/config.toml` üretir (api_key `.env` ile senkronize, allowed_host_paths=çalışma dizininin mutlak yolu, host_ip=172.17.0.1), `smartdock-tools:1.0` inşa eder ve imaj kimliğini (digest) `.env` içine yazar;
3. `docker compose up -d postgres redis minio` → veritabanı başlatma işleminin tamamlanmasını bekler → MinIO `smartdock` kovasını oluşturur (anonim salt okunur indirme) → `sys_oss_config` içine geri yazar:
   `endpoint=minio:9000`, `domain=${SMARTDOCK_PUBLIC_URL}/oss`, `access_policy=1`, `status=0`;
4. `backend` / `frontend` servislerini inşa edip başlatır (backend imajında docker istemcisi kurulu değildir);
5. `opensandbox` servisini başlatır (bridge kipinde, 8080 yalnızca `172.17.0.1` adresine bağlanır);
6. `/etc/cron.d/smartdock-backup` (her gün 03:00), `/etc/cron.d/smartdock-cleanup` (her pazar 03:30) ve `/etc/logrotate.d/smartdock` kurulumunu yapar;
7. Kabul doğrulaması için `bash scripts/verify.sh` çalıştırır.

### Sunucu Dizinleri ve Veriler

- Servis kök dizini: `/opt/smartdock/` (`deploy/` orkestrasyon ve betikler, `backend/` jar, `frontend/` ise dist)
- PostgreSQL verileri: `deploy/data/postgres`; Redis: `deploy/data/redis`; MinIO: `deploy/data/minio`
- Oturum/sandbox çalışma dizini: `deploy/data/assistant-workspace` (kurulum sırasında `chown 65534:65534`)
- Günlükler: `deploy/logs/backend` (logback ile günlük sıkıştırılır, 60 gün saklanır), `deploy/logs/nginx` (logrotate, 14 gün), `deploy/logs/backup.log` / `cleanup.log` (logrotate, 8 hafta)
- Konteyner stdout: compose içinde her servis için `json-file` 50m×3 (Docker daemon da aynı limitlerle yapılandırılmıştır)
- Yedekler: `deploy/backups/smartdock-YYYYmmdd-HHMMSS.dump` (varsayılan olarak 7 gün saklanır)
- Yükseltme yedekleri: `deploy/update/bak/<zaman>/` (db.dump + eski jar/dist/durum, saklama süresi cleanup.sh tarafından kontrol edilir)

## Temel Yapılandırma Noktaları (`.env`)

- `.env` yalnızca sunucuda oluşturulur, izinleri 600'dür ve gitignore kapsamındadır; `.env.example` içine hiçbir gerçek gizli anahtar veya varsayılan parola konulmaz;
- `SMARTDOCK_PUBLIC_URL` tarayıcı erişim temel adresidir (`/oss` olmadan); `sys_oss_config.domain` otomatik olarak `${SMARTDOCK_PUBLIC_URL}/oss` şeklinde ayarlanır ve nginx `/oss/` üzerinden MinIO'ya salt okunur olarak vekillenir (9000 portu genel ağa doğrudan açılmaz);
- `SMARTDOCK_JWT_SECRET`, `backend/application.yml` içindeki `${SMARTDOCK_JWT_SECRET:...}` aracılığıyla enjekte edilir; üretim ortamında rastgele bir değer girilmesi zorunludur (`openssl rand -hex 32`);
- `SMARTDOCK_AI_CONFIG_KEY` / `SMARTDOCK_MCP_HEADERS_KEY`: 16/24/32 görünür ASCII karakter uzunluğunda ve birbirinden farklı olmalıdır; `openssl rand -hex 16` ile 32 karakter elde edilir;
- `SMARTDOCK_BOOTSTRAP_TOKEN`: ≥16 karakterlik rastgele değer, `/bootstrap` ile ilk owner hesabını oluşturmak için kullanılır; oluşturulduktan sonra temizleyip backend servisini yeniden başlatın;
- Sandbox: devre dışı bırakmak için `SMARTDOCK_RUNTIME_SANDBOX_API_KEY` değerini boş bırakın; etkinleştirildiğinde `opensandbox/config.toml` içindeki `api_key` ile aynı olmalı ve `SMARTDOCK_RUNTIME_SANDBOX_IMAGE` mutlaka `sha256:<64-onaltılık-karakter>` olmalıdır (install.sh araç imajını inşa ettikten sonra otomatik yazar);
- Belge dönüştürme varsayılan olarak kapalıdır (`SMARTDOCK_CONVERSION_ENABLED=false`); açılmasa bile `SMARTDOCK_CONVERTER_TOKEN` rastgele bir değere sahip olmalıdır (compose ayrıştırma gereksinimi).

## İşletim ve Bakım

```bash
cd /opt/smartdock/deploy
bash scripts/verify.sh                 # Birleşik doğrulama (her yükseltme, geri alma veya yapılandırma değişikliğinden sonra önerilir)
bash scripts/backup.sh                 # Hemen bir yedek al (cron ile her gün 03:00'te de çalışır)
bash scripts/cleanup.sh                # Temizlenecek öğelerin dry-run önizlemesi
bash scripts/cleanup.sh --apply        # Gerçek temizlik (eski yedekler/günlükler/geçici yükseltme dizinleri; --docker ile boşta imaj ve eski build cache temizlenir)
bash scripts/remove.sh --stop          # Konteynerleri/ağları durdurup siler (verileri ve .env dosyasını korur)
bash scripts/remove.sh --purge --yes   # YIKICI (GERİ ALINAMAZ): konteyner birimlerini + data/logs/backups/update/state + .env + cron/logrotate kayıtlarını kalıcı olarak siler
```

## Yükseltme ve Geri Alma

```bash
# Yeni sürüm paketini (smartdock-<tag>.tar.gz veya açılmış dizin) deploy/update/ içine yerleştirin
bash scripts/upgrade.sh deploy/update/smartdock-<tag>.tar.gz
# Veya: bash scripts/upgrade.sh          # Varsayılan olarak update/ altındaki en yeni paketi seçer
```

`upgrade.sh` adımları:

1. Teslimat paketindeki `manifest.json` ve `MANIFEST.md5` doğrulamasını yapar (dosya bazında md5);
2. Yükseltme öncesinde veritabanını ve eski jar/dist/migrasyon dizini/durum verilerini `update/bak/<zaman>/` konumuna yedekler;
3. Yeni eklenecek SQL ifadelerini hesaplamak için `state/applied-migrations.txt` ile yeni paketteki `migrations.txt` içeriğini karşılaştırır; her migrasyonun kendi `BEGIN;/COMMIT;` ifadelerini çıkarıp tek bir işlem (transaction) halinde çalıştırır (`psql --single-transaction -v ON_ERROR_STOP=1`); hata durumunda işlem otomatik olarak geri alınır ve eski sürüm çalışmaya devam eder;
4. jar, `frontend/dist`, `backend/script/sql` ve manifest/migrasyon durumunu değiştirir; backend/frontend servislerini yeniden inşa edip başlatır;
5. Servisler sağlıklı duruma geldikten sonra `verify.sh` çalıştırır; hata durumunda anlık görüntüyü korur ve geri alma komutunu yazdırır.

```bash
bash scripts/upgrade.sh --rollback <zaman-etiketi|latest>   # Belirtilen yükseltme anlık görüntüsüne geri döner (varsayılan: en yeni)
```

Geri alma işlemi eski jar/dist ile eski migrasyon dizini/durumunu geri yükler, veritabanı üzerinde `restore-db.sh --yes --recreate` çalıştırır (DROP DATABASE sonrasında yedekten yeniden oluşturarak yükseltme öncesi duruma birebir döner), ardından servisleri yeniden inşa edip başlatır ve kabul doğrulamasını yapar.

> Dağıtım betiklerinin / orkestrasyon yapılandırmasının yükseltilmesi: Mevcut durumda `upgrade.sh` yalnızca uygulama çıktılarını (jar/dist/SQL/migrasyon dizini/manifest) değiştirir; yeni paket `deploy/` tarifini (compose/nginx/scripts) değiştirdiyse lütfen yeni paketi ilk kurulum yöntemine göre `deploy/` ile senkronize edin (mevcut `.env`, `data/`, `logs/`, `backups/`, `opensandbox/config.toml` ve `state/` öğelerini koruyarak) ve ardından `compose up -d --build` çalıştırın.

## Eski Veritabanından Veri Taşıma

```bash
PGPASSWORD=<eski-vt-parolasi> ./scripts/export-remote-db.sh <eski-vt-ip> <port> smartdock_shots postgres
# Hedef sunucuda: önce boş veritabanını başlatın, ardından geri yükleyin
./scripts/restore-db.sh backups/smartdock_shots-<zaman>.dump --yes
```

> Tam yedek olmadığında, AI modeli yapılandırmasındaki api_key ve MCP istek başlığı belirteçlerinin (veritabanında şifreli metin olarak tutulur) arayüz üzerinden yeniden girilmesi gerekir.
> MinIO ekleri `data/minio` içindedir ve `backup.sh` varsayılan olarak yalnızca veritabanını yedekler; gerektiğinde lütfen `data/minio` konumunu bulut diski anlık görüntülerine dahil edin veya ayrıca arşivleyin.

## Teslimat Paketi İçeriği ve Doğrulama

`package.ps1` / `package.sh`, `deploy/release/smartdock-<Tag>.tar.gz` (+ `.md5`) çıktısını üretir; paket kök dizini şunları içerir:

- `deploy/` (`.env`, `local-sandbox.env`, `opensandbox/config.toml` ve çalışma zamanı verileri/günlükler/yedekler çıkarılmıştır; metin dosyaları LF satır sonuna dönüştürülmüştür)
- `backend/ruoyi-admin/target/ruoyi-admin.jar`, `backend/script/sql/`, `frontend/dist/`
- `manifest.json`: `tag` / `commit` / `branch` / `dirty` / `builtAt` / jar md5 / frontend index md5 / migrasyon listesi
- `migrations.txt`, `MANIFEST.md5` (`md5sum -c --quiet MANIFEST.md5`)

> Mevcut çalışma alanında henüz commit edilmemiş dağıtım değişiklikleri varsa `dirty=true` bunu olduğu gibi kaydeder; resmi sürümlerde paketlemeden önce ilgili commit işlemi yapılmalıdır.

## Sorun Giderme

| Belirti | Neden / Çözüm |
|------|-------------|
| backend sürekli yeniden başlıyor, günlüklerde şifreleme anahtarı hatası var | `.env` içindeki zorunlu iki şifreleme anahtarı boş, aynı veya uzunluğu 16/24/32 karakter değil; bilgi tabanı için üçüncü anahtar girilmişse ilk ikisinden farklı ve geçerli uzunlukta olmalıdır |
| Sayfa açılıyor ancak API 502 döndürüyor | backend henüz hazır değil veya çökmüş: `docker compose logs -f backend`; sorunu tespit etmek için `bash scripts/verify.sh` çalıştırın |
| Giriş doğrulama kodu (CAPTCHA) görünmüyor | Ters vekil sunucu `/prod-api/code` isteğini engelliyor; paketteki nginx buna izin verir, dış katmandaki vekil sunucuyu kontrol edin |
| Çince karakterler bozuk görünüyor | Saat dilimi `Asia/Shanghai` + `-Duser.timezone=GMT+8` olarak sabitlenmiştir; veritabanı `--encoding=UTF8` ile başlatılmalıdır |
| Ekler açılmıyor | `sys_oss_config.endpoint` değerinin `http://` içermediğini, `domain=${SMARTDOCK_PUBLIC_URL}/oss` ayarını, MinIO kova politikasını ve nginx `/oss/` yapılandırmasını kontrol edin |
| OpenSandbox sağlık kontrolü başarısız | `config.toml` içindeki api_key değerinin `.env` ile eşleştiğini, allowed_host_paths ayarının çalışma dizinini içerdiğini, araç imajı digest değerinin `sha256:...` olduğunu ve 8080 portunun yalnızca 172.17.0.1 adresine bağlandığını kontrol edin |
| Disk yedeklerle doldu | `BACKUP_KEEP_DAYS` değerini küçültün veya `bash scripts/cleanup.sh --apply --backups --logs` çalıştırın; `df -h` kontrolü yapın |
