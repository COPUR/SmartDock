[中文](README.md) | [English](README.en.md) | **Türkçe**

# SmartDock Dağıtım Paketi

Bu dağıtım paketi = **tek sunuculu Docker Compose beşli yığını (postgres / redis / minio / backend / frontend) + isteğe bağlı OpenSandbox sandbox ortamı + tekrar çalıştırılabilir kurulum/yükseltme/yedekleme/temizleme/kaldırma betikleri seti + kurulum kılavuzu** (belge dönüştürme işçisi `converter` isteğe bağlı bir profile olup varsayılan olarak başlatılmaz).
Bu proje **PostgreSQL 17** kullanır; ön uç ağ geçidi monitor / warm-flow yönlendirme bölümlerini içermez.

## İçindekiler

```
deploy/
├── docker-compose.yml                  # 核心五件；--profile tools 起 OpenSandbox；--profile conversion 起文档转换
├── docker-compose.cloud-sandbox.yml    # 云上 OpenSandbox override：bridge 形态，8080 只绑 172.17.0.1
├── .env.example                        # 配置模板（正式安装由 install.sh 自动生成随机密钥到 .env）
├── ops/logrotate-smartdock             # 主机侧日志轮转模板（install.sh 安装到 /etc/logrotate.d/smartdock）
├── sql/
│   ├── initdb/                 # 首启自动执行：00 扩展 + 01..04 基线 + 06/07 + 08 迁移合并版（05 演示数据不自动执行）
│   └── verify-schema.sql       # 建表自检（输出 0 行 = 清单上的 154 张表齐全）
├── scripts/
│   ├── install.sh                      # 正式首装：校验密钥 → 起核心五件 → 建桶/回写 OSS 配置 → 起沙箱 → 安 cron/logrotate → verify
│   ├── upgrade.sh                      # 升级/回滚：校验包 → 备份 → 单事务 SQL → 换 jar/dist → 验收；--rollback 回滚
│   ├── backup.sh                       # 数据库备份 + 保留 N 天（默认 7；cron 每天 03:00）
│   ├── verify.sh                       # 统一验收：密钥/容器/库表/时区/OSS/端口/沙箱/日志轮转
│   ├── cleanup.sh                      # 安全清理（默认 dry-run；--apply 真删）：旧备份/临时包/悬空镜像与构建缓存
│   ├── remove.sh                       # 停服 / 卸载 / 删除运行数据（--purge 需 --yes）
│   ├── dump-db.sh                      # 原子备份运行中的库（备份校验后再落盘）
│   ├── restore-db.sh                   # 恢复备份；支持 --yes / --recreate / --no-start
│   ├── export-remote-db.sh             # 从任意可达 PG 导出（跨机迁移用）
│   ├── dump-data.js                    # 无 pg_dump 时的数据导出（只导数据）
│   ├── verify-schema.sh                # 旧版建表 + 种子自检入口（保留兼容）
│   ├── lib.sh                          # 脚本共用函数
│   ├── package.ps1 / package.sh        # 打交付包：固定 commit 记录 + manifest/md5/LF 规范化 + 剔除本地密钥
│   └── deploy.sh                       # 旧版手工起栈脚本（新装请用 install.sh）
├── backend/Dockerfile                  # JDK21 + GMT+8 + UTF-8 + exec 顶 PID1（INSTALL_DOCKER_CLI=false 时跳过 docker 客户端）
├── frontend/{Dockerfile,nginx.conf}    # 80 网关 + /prod-api 反代 + /oss/ 只读代理到 MinIO + 登录限流/安全头
└── data/ logs/ backups/ update/ state/ # 运行时生成，已 gitignore
```

## Hızlı Başlangıç (Yeni Bulut Sunucusu, `/opt/smartdock` Önerilir)

```bash
# 0) 服务器需已有 Docker 24+ 与 Compose v2（脚本只检查，不自动装 Docker；不改云安全组）
# 安全组只放行 22 / 80；5432 / 6379 / 9000 / 9001 / 8080 不要对公网开放（9001 用 SSH 隧道）

# 1) 上传交付包并解到 /opt/smartdock
mkdir -p /opt/smartdock
tar -xzf smartdock-<日期>.tar.gz -C /opt/smartdock --strip-components=1
cd /opt/smartdock/deploy

# 2) 一条首装（缺 .env 会自动生成随机强口令/密钥，绝不打印密钥；沙箱默认启用）
#    使用外接知识库前在 .env 补 SMARTDOCK_KB_CREDENTIAL_KEY（须与前两把不同）
#    容器内构建工具镜像若网络慢，可先指定镜像源（只填主机名）：
#    TOOLS_APT_MIRROR=mirrors.aliyun.com bash scripts/install.sh --public-url http://<公网IP或域名>
bash scripts/install.sh --public-url http://<公网IP或域名>[:端口]

# 3) 建第一个负责人：浏览器打开 http://<IP>/bootstrap
#    一次性口令在 deploy/.env 的 SMARTDOCK_BOOTSTRAP_TOKEN（不要贴到公开处；建完 owner 后清空并重启 backend）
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
- Yükseltme yedekleri: `deploy/update/bak/<时间>/` (db.dump + eski jar/dist/durum, saklama süresi cleanup.sh tarafından kontrol edilir)

## Temel Yapılandırma Noktaları (`.env`)

- `.env` yalnızca sunucuda oluşturulur, izinleri 600'dür ve gitignore kapsamındadır; `.env.example` içine hiçbir gerçek gizli anahtar veya varsayılan parola konulmaz;
- `SMARTDOCK_PUBLIC_URL` tarayıcı erişim temel adresidir (`/oss` olmadan); `sys_oss_config.domain` otomatik olarak `${SMARTDOCK_PUBLIC_URL}/oss` şeklinde ayarlanır ve nginx `/oss/` üzerinden MinIO'ya salt okunur olarak vekillenir (9000 portu genel ağa doğrudan açılmaz);
- `SMARTDOCK_JWT_SECRET`, `backend/application.yml` içindeki `${SMARTDOCK_JWT_SECRET:...}` aracılığıyla enjekte edilir; üretim ortamında rastgele bir değer girilmesi zorunludur (`openssl rand -hex 32`);
- `SMARTDOCK_AI_CONFIG_KEY` / `SMARTDOCK_MCP_HEADERS_KEY`: 16/24/32 görünür ASCII karakter uzunluğunda ve birbirinden farklı olmalıdır; `openssl rand -hex 16` ile 32 karakter elde edilir;
- `SMARTDOCK_BOOTSTRAP_TOKEN`: ≥16 karakterlik rastgele değer, `/bootstrap` ile ilk owner hesabını oluşturmak için kullanılır; oluşturulduktan sonra temizleyip backend servisini yeniden başlatın;
- Sandbox: devre dışı bırakmak için `SMARTDOCK_RUNTIME_SANDBOX_API_KEY` değerini boş bırakın; etkinleştirildiğinde `opensandbox/config.toml` içindeki `api_key` ile aynı olmalı ve `SMARTDOCK_RUNTIME_SANDBOX_IMAGE` mutlaka `sha256:<64位>` olmalıdır (install.sh araç imajını inşa ettikten sonra otomatik yazar);
- Belge dönüştürme varsayılan olarak kapalıdır (`SMARTDOCK_CONVERSION_ENABLED=false`); açılmasa bile `SMARTDOCK_CONVERTER_TOKEN` rastgele bir değere sahip olmalıdır (compose ayrıştırma gereksinimi).

## İşletim ve Bakım

```bash
cd /opt/smartdock/deploy
bash scripts/verify.sh                 # 统一验收（建议每次升级/回滚/改配置后都跑）
bash scripts/backup.sh                 # 立即备份一次（也由 cron 每天 03:00 执行）
bash scripts/cleanup.sh                # dry-run 预览清理项
bash scripts/cleanup.sh --apply        # 实际清理（备份/日志/升级临时目录；加 --docker 清悬空镜像与旧 build cache）
bash scripts/remove.sh --stop          # 停并删容器/网络（保留数据与 .env）
bash scripts/remove.sh --purge --yes   # 删除容器卷 + data/logs/backups/update/state + .env + cron/logrotate（不可恢复）
```

## Yükseltme ve Geri Alma

```bash
# 把新版本包（smartdock-<tag>.tar.gz 或解压目录）放到 deploy/update/
bash scripts/upgrade.sh deploy/update/smartdock-<tag>.tar.gz
# 或：bash scripts/upgrade.sh            # 默认取 update/ 下最新包
```

`upgrade.sh` adımları:

1. Teslimat paketindeki `manifest.json` ve `MANIFEST.md5` doğrulamasını yapar (dosya bazında md5);
2. Yükseltme öncesinde veritabanını ve eski jar/dist/migrasyon dizini/durum verilerini `update/bak/<时间>/` konumuna yedekler;
3. Yeni eklenecek SQL ifadelerini hesaplamak için `state/applied-migrations.txt` ile yeni paketteki `migrations.txt` içeriğini karşılaştırır; her migrasyonun kendi `BEGIN;/COMMIT;` ifadelerini çıkarıp tek bir işlem (transaction) halinde çalıştırır (`psql --single-transaction -v ON_ERROR_STOP=1`); hata durumunda işlem otomatik olarak geri alınır ve eski sürüm çalışmaya devam eder;
4. jar, `frontend/dist`, `backend/script/sql` ve manifest/migrasyon durumunu değiştirir; backend/frontend servislerini yeniden inşa edip başlatır;
5. Servisler sağlıklı duruma geldikten sonra `verify.sh` çalıştırır; hata durumunda anlık görüntüyü korur ve geri alma komutunu yazdırır.

```bash
bash scripts/upgrade.sh --rollback <时间标签|latest>   # 回滚到指定升级快照（默认最新）
```

Geri alma işlemi eski jar/dist ile eski migrasyon dizini/durumunu geri yükler, veritabanı üzerinde `restore-db.sh --yes --recreate` çalıştırır (DROP DATABASE sonrasında yedekten yeniden oluşturarak yükseltme öncesi duruma birebir döner), ardından servisleri yeniden inşa edip başlatır ve kabul doğrulamasını yapar.

> Dağıtım betiklerinin / orkestrasyon yapılandırmasının yükseltilmesi: Mevcut durumda `upgrade.sh` yalnızca uygulama çıktılarını (jar/dist/SQL/migrasyon dizini/manifest) değiştirir; yeni paket `deploy/` tarifini (compose/nginx/scripts) değiştirdiyse lütfen yeni paketi ilk kurulum yöntemine göre `deploy/` ile senkronize edin (mevcut `.env`, `data/`, `logs/`, `backups/`, `opensandbox/config.toml` ve `state/` öğelerini koruyarak) ve ardından `compose up -d --build` çalıştırın.

## Eski Veritabanından Veri Taşıma

```bash
PGPASSWORD=<旧库密码> ./scripts/export-remote-db.sh <旧库IP> <端口> smartdock_shots postgres
# 服务器上：先起空库，再恢复
./scripts/restore-db.sh backups/smartdock_shots-<时间>.dump --yes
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
