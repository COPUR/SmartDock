[中文](deploy.md) | [English](deploy.en.md) | **Türkçe**

# SmartDock Dağıtım Dokümanı

## 1. Ön Koşullar

- Docker 24+ / Docker Compose v2
- Derleme makinesi: JDK 21 + Maven 3.8+ (arka uç), Node 20.19+ (ön uç)
- Bellek: en az ≥4 GB; üretim hedefi 4C8G (compose 8 GB seviyesine göre sabitlenmiştir: JVM `-Xmx2g`, PG `shared_buffers=512MB`, Redis `maxmemory 256MB`)

## 2. Derleme Çıktıları

```bash
# Arka uç: backend/ruoyi-admin/target/ruoyi-admin.jar üretir
cd backend
mvn clean package -DskipTests

# Ön uç: frontend/dist/ üretir
cd frontend
npm install && npm run build:prod
```

**Arka uç imajı varsayılan olarak docker istemcisini kurar** (yalnızca eski "Arka Uçtan Doğrudan Docker" rotası için gereklidir, bkz. Bölüm 4 "Çalışma Ortamı"; yalnızca istemci kurulur,
arka plan servisi kurulmaz). Bu adım `docker compose build backend` sırasında gerçekleşir ve derleme makinesinin en az bir Docker paket deposuna erişebilmesi gerekir:

- Derleme makinesinin dış ağ erişimi yoksa, Sandbox Servisi (OpenSandbox) rotası izleniyorsa veya betik çalıştırmaya gerek yoksa: `INSTALL_DOCKER_CLI=false docker compose up -d --build backend`
  (`deploy/.env` içine de yazılabilir). Bu şekilde üretilen imaj eski rotayı kullanamaz: eski rota seçildiğinde yönetim konsolundaki ilgili sayfanın ilk adımında docker komutunun bulunamadığı gösterilir.
- Kendi paket deponuz varsa: `DOCKER_CE_MIRRORS="adres1 adres2"` (birden fazla adresi tırnak içine alın), derleme sırasında sırayla denenir.
  Varsayılan olarak önce Çin'deki iki yansı sitesi denenir, son çare olarak resmi depoya başvurulur.

Paket deposunun imzalama anahtarı parmak izine göre sabitlenmiştir: alınan anahtar Docker'ın resmi anahtarı değilse işlem derhal durur ve imzasız paketler kurulamaz.
Üç paket deposuna da bağlanılamadığında derleme başarısız olur ve denenen adresleri listeler—ya ağı düzeltin ya da `INSTALL_DOCKER_CLI=false` ile bu adımı atlayın.

## 3. Tek Komutla Yığın Başlatma (deploy/)

```bash
cd deploy
docker compose up -d --build
```

Orkestrasyon içeriği:

| Servis | İmaj | Açıklama |
|---|---|---|
| postgres | postgres:18-alpine (digest ile sabitlenmiş) | Veriyi `/var/lib/postgresql` altında bağlar (PostgreSQL 18 ana sürüm düzeni); veri dizini boşken ilk başlatmada initdb içine bağlanan temel şemayı otomatik çalıştırır: 00 eklentiler + 01..04 (orijinal temel şema) + 06/07 + 08 (tüm artımlı taşıma betikleri birleştirilmiş). **05 demo verisi varsayılan olarak çalıştırılmaz** (demo gerektiğinde manuel olarak `psql -f` çalıştırın, bkz. `deploy/README.tr.md`). Ayağa kalktıktan sonra bir kez `./scripts/verify-schema.sh` çalıştırın; tabloların eksiksiz olup olmadığı konusunda esas alınan budur |
| redis | redis:8-alpine (digest ile sabitlenmiş) | Oturum / eşgüçlülük (idempotency) / hız sınırlama, AOF açık (AOF: Redis'in eklemeli kalıcılık dosyası; yeniden başlatmada yazılmış veriler kaybolmaz; bkz. `docs/decisions/redis-8-feature-adoption.tr.md`) |
| minio | pgsty/minio (digest ile sabitlenmiş) | Ek dosya nesne depolaması; 9000 API / 9001 yönetim konsolu yalnızca 127.0.0.1 adresine bağlıdır; tarayıcı ekleri nginx `/oss/` salt okunur vekili üzerinden sunulur (9000 portu dışarı açılmaz) |
| backend | Özel derleme (JDK 21) | 8080; veri kaynağı / Redis / şifreleme anahtarları / JWT tamamı ortam değişkenleriyle enjekte edilir |
| frontend | nginx:1.27-alpine | ${HTTP_PORT:-80}; MLPS (Siber Güvenlik Seviye Koruma Değerlendirmesi güvenlik sıkılaştırma standardı) sıkılaştırma başlıkları + giriş hız sınırlama + SSE doğrudan geçiş vekili + `/oss/` salt okunur vekili |

> Depodaki `backend/script/docker/`, üst kaynak RuoYi'den kalan eski MySQL yığınıdır (`image: mysql:8.0.42`) ve bu deponun PostgreSQL yapısıyla uyumlu değildir—**kullanmayın**; tek komutla yığın başlatma yalnızca bu dizindeki `deploy/` dosyasını tanır.

`.env.example` artık varsayılan parolalar içermez; üretim dağıtımı için lütfen `scripts/install.sh` kullanın (`.env` yoksa otomatik olarak rastgele güçlü parolalar ve anahtarlar üretip bunları ekrana yazdırmadan 600 izinli dosyaya yazar) ya da manuel olarak `cp .env.example .env` çalıştırdıktan sonra aşağıdaki zorunlu alanları doldurun:

```bash
POSTGRES_PASSWORD=... REDIS_PASSWORD=... MINIO_PASSWORD=... \
SMARTDOCK_AI_CONFIG_KEY=$(openssl rand -base64 24) \
SMARTDOCK_MCP_HEADERS_KEY=$(openssl rand -base64 24) \
SMARTDOCK_KB_CREDENTIAL_KEY=$(openssl rand -base64 24) \
SMARTDOCK_JWT_SECRET=$(openssl rand -hex 32) \
SMARTDOCK_CONVERTER_TOKEN=$(openssl rand -base64 24) \
SMARTDOCK_BOOTSTRAP_TOKEN=<en-az-16-karakter-rastgele-deger-uretin-depoya-gondermeyin> \
docker compose up -d
```

> `SMARTDOCK_AI_CONFIG_KEY` / `SMARTDOCK_MCP_HEADERS_KEY`, AI sağlayıcı anahtarlarının ve MCP istek başlığı belirteçlerinin veritabanında şifreli saklanması için kullanılan anahtarlardır:
> ikisi de zorunludur, birbirinden farklı olmalıdır ve 16/24/32 görünür ASCII karakter uzunluğunda olmalıdır; biri bile eksikse arka uç başlamayı reddeder. `SMARTDOCK_KB_CREDENTIAL_KEY` üçüncü anahtardır (harici bilgi tabanı API anahtarlarını şifrelemek için kullanılır),
> harici bilgi tabanı bağlantısı yapılandırılmadan önce ayarlanmalı ve diğer iki anahtardan farklı olmalıdır: etkinleştirilmiş bir bilgi tabanı bağlantısı varken eksikse başlatma reddedilir; henüz etkin bağlantı yoksa sistem başlar ancak harici bilgi tabanı bağlantısının kaydedilmesi reddedilir.
> Eski yerleşik anahtarla şifrelenmiş geçmiş AI / MCP şifreli metinleri ilk başlatmada otomatik olarak yeniden şifrelenir (`EncryptKeyMigrationRunner`); harici bilgi tabanı tablosu yeni olduğundan taşınacak eski yerleşik anahtarlı şifreli veri yoktur,
> üçüncü anahtar değiştirildikten sonra bağlantı anahtarlarının arayüzden yeniden kaydedilmesi gerekir. Değişimden sonra sağlayıcı panellerinden ilgili anahtarları/belirteçleri de yenileyin.
>
> `SMARTDOCK_JWT_SECRET`, Sa-Token JWT imzalama anahtarıdır (`application.yml`, `${SMARTDOCK_JWT_SECRET:...}` kullanır); üretim ortamında depodaki demo varsayılan değeri kesinlikle kullanılmamalıdır, `openssl rand -hex 32` önerilir.
>
> Sıfır kurulum veritabanında ayrıca `SMARTDOCK_BOOTSTRAP_TOKEN` ayarlanmalıdır (en az 16 karakterli rastgele değer, `openssl rand -hex 16` ile üretilebilir;
> lütfen kendi rastgele değerinizi üretin ve gerçek değerleri depoya işlemeyin; `deploy/.env` içine de yazılabilir, Compose otomatik okur), 4. adımda ilk sorumluyu (owner) oluşturmak için kullanılır;
> halihazırda hesap bulunan mevcut veritabanlarında boş bırakılabilir.

## 4. İlk Başlatma Sonrası Tek Seferlik Yapılandırma

1. **İlk sorumluyu (owner) oluşturun**: Yeni bir veritabanında önceden tanımlı hiçbir hesap bulunmaz. Tarayıcıda `http://<host>/bootstrap` adresini açın,
   başlatma sırasında ayarlanan `SMARTDOCK_BOOTSTRAP_TOKEN` (`openssl rand -hex 16`, ≥16 karakter) ile owner hesabını oluşturun;
   ilk girişte parola değiştirmeye zorlanır. Mevcut veritabanı yükseltmelerinde (hesaplar zaten varsa) bu adımı atlayıp doğrudan giriş yapın;
2. **Dağıtım kipini onaylayın ve iş modüllerini etkinleştirin**: İlk başlatma sihirbazı owner kullanıcısına Solo (bireysel) / Shared (küçük ekip) / Org (organizasyon) seçeneklerini sunar;
   bu seçim yalnızca hangi yönetim girişlerinin gösterileceğini belirler, kod değiştirmez ve veri taşımaz; daha sonra Çalışma Alanı Ayarları → Dağıtım Kipi üzerinden değiştirilebilir ve alt kipe dönüşte kademeli kontrol yapılır.
   Yeni kurulumda beş iş modülünün tamamı varsayılan olarak kapalıdır ve yalnızca çekirdek açık kalır; Kurumsal Yönetim Panelinde "Platform Operasyonları → Platform Ayarları → İş Modülleri" altından ihtiyaca göre açılabilir, anahtarlar anında etkili olur;
   mevcut veritabanı yükseltmelerinde mevcut yetkilere göre otomatik doldurulur; Kurumsal Yönetim Paneli ana sayfasındaki "Başlarken" kontrol listesi de yetkiye göre İş Modülleri, AI Modelleri ve Anahtarlar, Üye Davet Et veya Yönet ve Dağıtım Kipi olmak üzere dört adımlı giriş bağlantılarını sunar;
3. Kurumsal Yönetim Panelinde "Platform Operasyonları → Platform Ayarları → AI Modelleri ve Anahtarlar" sayfasından sağlayıcı API anahtarlarını girin (temel şema bilinçli olarak hiçbir anahtar içermez);
4. Ek dosya erişimi: `scripts/install.sh` ile ilk kurulumda MinIO kovası (bucket) `smartdock` otomatik oluşturulur, anonim salt okunur indirme ayarlanır ve `sys_oss_config` içine şu değerler geri yazılır: `endpoint=minio:9000`, `domain=http://<genel-taban-adres>/oss`, `access_policy=1`, `status=0`; tarayıcılar 9000 portunu doğrudan genel ağa açmadan nginx `/oss/` salt okunur vekili üzerinden erişir. Manuel yapılandırmada da aynı kuralı izleyin (`endpoint` içinde `http://` bulunmamalıdır; `domain` içinde `/oss` olmazsa ekler 404 döndürür);
5. Üretime geçmeden önce üç parolayı ve varsayılan anahtarları doğrulayın: `POSTGRES_PASSWORD` / `REDIS_PASSWORD` / `MINIO_PASSWORD` ve `SMARTDOCK_JWT_SECRET` değerlerinin tamamına `.env` tarafından rastgele değerler enjekte edilmiş olmalıdır (`scripts/verify.sh`, kalan varsayılan değer sayısının 0 olduğunu tarayarak doğrular). `api-decrypt` içindeki RSA API şifreleme anahtar çifti ön uç ve arka uçta eşleşik olarak sabit kodlanmıştır; bu sürümde henüz değiştirilmemiştir ve canlıya geçiş öncesi teyit edilecekler listesindedir;
6. (İsteğe bağlı) JVM belleğini düşürme: compose dosyasındaki `JAVA_OPTS` ayarını düzenleyin.

### Çalışma Ortamı (Betik Çalıştırma, İsteğe Bağlı)

"Çalışma Ortamı" varsayılan olarak kapalıdır. Açıldığında asistan yalıtılmış bir sandbox içinde betik çalıştırabilir: root olmayan kullanıcıyla, yalnızca ilgili oturumun dosyalarını bağlayarak, süre / bellek sınırlarıyla çalışır ve
işlem bittiğinde sandbox silinir. İki rota vardır:

| Rota | Kapsayıcıyı kim açar | Uygun olduğu durum | Maliyeti |
|---|---|---|---|
| **Sandbox Servisi (OpenSandbox, önerilen)** | Ayrı bir opensandbox servisi; arka uç resmi Java SDK aracılığıyla işi ona devreder | Arka ucun da kapsayıcı içinde çalışması (bu compose yığınında varsayılan durum) | Fazladan bir yerleşik kapsayıcı (opensandbox) ve fazladan bir araç imajı derlemesi |
| Yerel Docker rotası (eski rota: arka uçtan doğrudan bağlantı) | Arka uç docker komutlarını kendisi çalıştırır | Doğrudan makine (bare-metal) kurulumu veya Docker kontrol kanalının zaten arka uca verildiği durumlar | Arka uç kapsayıcısı = makinenin en yüksek yetkisi; arka uç root olmayan hesaba geçirildiğinde betik çalıştırma "çalışma alanını sandbox hesabına devretme" adımında başarısız olur |

İki rotanın yalıtım kabiliyetleri farklıdır: **Yerel Docker rotası** `--network none`, `--read-only`, `--pids-limit 128`, `--memory 512m`, `--cpus 1`, `--cap-drop ALL` ve `no-new-privileges` korumalarına sahiptir; **OpenSandbox rotasında** yapılan ölçümlere göre ağ kesme ve salt okunur kök dizin yoktur, süreç sınırı 4096'dır, yalnızca 1 CPU / 512 MiB sınırı uygulanır; root olmama ve yeteneklerin (capabilities) kaldırılması ise digest ile sabitlenmiş araç imajının kendisinden gelir. Sayfadaki "Sıkılaştırma Kontrol Listesi" etkin rotaya göre her maddeyi olduğu gibi işaretler; tüm rotaların ağsız ve salt okunur çalıştığını varsaymayın.

#### Rota 1: Sandbox Servisi (OpenSandbox)

Arka uç docker istemcisi kurmaz ve kontrol kanalına bağlanmaz. Bu yığında ana makinenin Docker servisini kontrol edebilen tek servis opensandbox'tır (tüm makinede yalnızca o
`docker.sock` erişimine sahiptir) ve arka uç onunla resmi Java SDK üzerinden konuşur. İmaj, sıkılaştırma parametreleri, bağlanacak dizin ve görev süre sınırı arka uç tarafından belirlenir; opensandbox yalnızca yürütür
(`deploy/opensandbox/README.md`).

> **Önce bunu okuyun (2026-12-10 doğrulanan yapılandırma)**: Tek sunucu / yerel ortamda doğrulanan mimari, **server servisinin varsayılan bridge ağında çalıştığı ve 8080 portunu yayınladığı** düzendir.
> Depodaki varsayılan `opensandbox` servisi, `internal: true` içindeki `tools_net` ağındadır ve port yayınlamaz; arka uç ona
> `http://opensandbox:8080` üzerinden bağlanabilse de server servisinin arka uca bildirdiği sandbox uç noktası `host_ip:port` olduğundan arka uç/sandbox buraya her zaman erişemeyebilir.
> Aşağıdaki adımlar doğrulanan bridge düzenine göre yazılmıştır: yerel doğrudan (native) arka uç için `deploy/docker-compose.local-sandbox.yml` kullanın (`0.0.0.0:8080` yayınlar, genel ağı kapatmak için ana makine güvenlik duvarı gerekir); buluttaki tek sunucu için `deploy/docker-compose.cloud-sandbox.yml` kullanın (`scripts/install.sh` otomatik kullanır, 8080 yalnızca `172.17.0.1` adresine bağlanır ve genel ağı dinlemez). Doğrudan Windows arka ucu, `eip`, 8080 güvenlik duvarı ve eksiksiz sorun giderme için bkz. **[sandbox.md](sandbox.tr.md)**.

**OpenSandbox rotasında sandbox içinde fiilen ölçülen koruma duvarları** (bu sürüm için 2026-12-09 tarihinde test makinesinde ölçülmüştür): root olmayan kullanıcı ve sistem yetkilerinin kaldırılması—araç imajındaki
`USER 65534` ile yerleşik gelir; 512 MiB bellek sınırı (bu sürüm ayrıca 1 GiB takas alanı verir); 4096 süreç sayısı sınırı.
**OpenSandbox rotasında ağ bağlantısını kesme ve salt okunur kök dizin yoktur.** Yönetim konsolundaki "Sıkılaştırma Kontrol Listesi" her maddeyi olduğu gibi işaretler; ölçülmeyenlere geçmiş süsü verilmez, "Ölçülmedi" yazılır.

Etkinleştirme adımları:

1. Yapılandırmayı ve anahtarı hazırlayın (anahtarı yalnızca ortam değişkenine koyun, kaynak koduna yazmayın):

   ```bash
   cd deploy
   cp opensandbox/config.toml.example opensandbox/config.toml
   openssl rand -hex 16          # İki tarafın paylaştığı ortak anahtar
   ```

   `opensandbox/config.toml` içinde iki yeri değiştirin: `api_key` alanına yukarıda üretilen değeri yazın; `allowed_host_paths` alanına oturum klasörünün
   ana makinedeki mutlak yolunu yazın. Ardından `deploy/.env` dosyasına ekleyin (gitignore kapsamındadır):

   ```bash
   SMARTDOCK_RUNTIME_SANDBOX_URL=http://172.17.0.1:8080
   SMARTDOCK_RUNTIME_SANDBOX_API_KEY=<yukarida-uretilen-deger>
   SMARTDOCK_RUNTIME_SANDBOX_HOST_WORKSPACE=/mutlak-yol/assistant-workspace
   ```

   `172.17.0.1` varsayılan bridge ağının ağ geçididir; `docker network inspect bridge` çıktısındaki `Gateway` değerini esas alın.
   Arka uç da kapsayıcı içindeyken `config.toml` içinde `eip` **ayarlamayın** (adresi `host_ip` üzerinden bildirmesine izin verin); yalnızca doğrudan (native) çalışan arka uç
   `eip = "127.0.0.1"` gerektirir, bkz. [sandbox.md](sandbox.tr.md).

   Arka uç kapsayıcısındaki oturum klasörü varsayılan olarak compose içindeki `${SMARTDOCK_RUNTIME_SANDBOX_HOST_WORKSPACE:-./data/assistant-workspace}` konumuna düşer,
   dolayısıyla bu değer genellikle `deploy/data/assistant-workspace` dizininin mutlak yoludur. **Mevcut oturum dosyaları bulunan kurulumlarda önce veriyi taşıyın**:
   bu bağlama (mount) satırı devreye girdiğinde birim (volume) içindeki eski oturum klasörü bu ana makine dizini tarafından örtülür (veriler birimde kalır); kopyalama komutu için compose içindeki açıklamalara bakın.

2. Araç imajını derleyin ve digest değerini sorgulayın (`deploy/` dizininde):

   ```bash
   docker compose --profile tools build tools
   docker image inspect --format '{{.Id}}' smartdock-tools:1.0
   ```

   Bulduğunuz `sha256:…` değerini `.env` içindeki `SMARTDOCK_RUNTIME_SANDBOX_IMAGE` alanına yazın. **İmaj mutlaka digest ile sabitlenmelidir**:
   root olmama ve yeteneklerin sıfırlanması imajın kendi özelliğidir; yalnızca isim yazılırsa sonraki bir derleme veya çekme işleminde başka bir imajla değişebilir ve bu iki koruma duvarı sessizce devre dışı kalır.

   Araç imajında Python 3.12, pandas / openpyxl / python-docx / python-pptx, LibreOffice, Çince yazı tipleri (Noto Sans CJK),
   pandoc, poppler (pdftotext), jq, git ve zip / unzip bulunur. Boyutu oldukça büyüktür ve ilk derlemede apt / pip depolarına erişim gerekir; resmi depolara erişemeyen makinelerde `.env`
   içinde `TOOLS_APT_MIRROR` / `TOOLS_PIP_INDEX_URL` / `TOOLS_BASE_IMAGE` ayarlayın (bkz. `.env.example`).

3. Sandbox servisini başlatın ve arka ucun yeni ortam değişkenlerini okumasını sağlayın:

   ```bash
   docker compose --profile tools -f docker-compose.yml -f docker-compose.local-sandbox.yml up -d opensandbox
   docker compose up -d backend
   ```

   Bu override yalnızca server servisinin ağını, portunu ve yapılandırma bağlamasını değiştirir: onu `tools_net` ağından varsayılan bridge ağına taşır ve
   `0.0.0.0:8080` yayınlar. **8080 portunu genel ağa açmayın**; Linux'ta yalnızca yerel makineye ve `172.17.0.0/16` ağına izin vermek için `ufw`/`firewalld`,
   Windows'ta ise güvenlik duvarı kuralları kullanın, bkz. [sandbox.md](sandbox.tr.md).

   Bu rotada arka uç imajındaki docker istemcisine ihtiyaç duyulmaz; `.env` içinde `INSTALL_DOCKER_CLI=false` ayarlayıp ardından `--build` çalıştırabilirsiniz
   (arka uç imajında artık docker komutu bulunmaz).

4. "Yönetim → Çalışma Ortamı ve Depolama" sayfasına gidin, "Yeniden Denetle" düğmesine tıklayın ve üç adımın tamamı yeşile döndükten sonra "Asistanın Betik Çalıştırmasına İzin Ver" seçeneğini açın.

Açıldıktan sonra her kullanımdan önce sandbox servisi yoklanır (3 saniye); ulaşılamazsa ilgili çalıştırma yapılmamış sayılır ve yerel makinede çalıştırmaya düşülmez (fallback yapılmaz). Anahtar açıkken durum
"Kullanılabilir" değilse her 60 saniyede bir otomatik yeniden denetim yapılır ve üç adım tekrar yeşile döndüğünde otomatik olarak düzelir (beklemek istemezseniz "Yeniden Denetle" düğmesine tıklayabilirsiniz).

Sandbox kapsayıcısının parametreleri: 512 MiB bellek / 1 çekirdek / root olmayan kullanıcı (65534); her görev için tek sandbox açılır ve iş bitince silinir; tüm makinede aynı anda en fazla 2 adet çalışır
(sağlık denetimi de kotadan sayılır); etiketimizi taşıyan ve 5 saatten uzun süredir açık kalan sandbox kapsayıcıları her 10 dakikada bir temizlenir (normalde en geç 4 saat).

**Diske yazma sınırı da vardır** (her iki rotada da geçerlidir): bir betik çalıştırması sırasında sandbox içinde yazılan veriler başlangıçta kopyalanan boyutu
`SMARTDOCK_RUNTIME_SCRIPT_DISK_LIMIT_MB` (varsayılan 1024 MB) değerinden fazla aşarsa sandbox zorla sonlandırılır, sonuç geri döndürülmez ve
asistana "Disk yazma sınırı aşıldı" bildirimi iletilir. Çalışma dizini ana makinenin diskine bağlı olduğundan (çoğunlukla veritabanıyla aynı disk) bu değeri boş disk alanından daha büyük ayarlamayın.

Bu rotadaki "Sıkılaştırma Kontrol Listesi" ölçümle elde edilir: sağlık denetimi sırasında gerçek bir test sandbox kapsayıcısı içinde kullanıcı kimliği, ağ kartı, bellek sınırı, süreç sayısı sınırı, sistem yetkileri ve
kök dizinin salt okunur olup olmadığı tek tek incelenir; ölçülmeyen satırlara geçmiş gibi göstermek yerine "Ölçülmedi" yazılır.

**Sayfa nasıl okunmalı** (sunucuda Docker kurulu olduğu halde sayfada "Kendisinde docker yok" yazması doğrudur, denetim bozuk değildir):

- "Bu Servis Süreci" bölümü arka ucun kendisini anlatır: arka uç docker kurmaz ve kontrol kanalına bağlanmaz; bu satırda "Kendisinde docker yok" yazması güvenli durumdur;
  aksine "Kendisi doğrudan Docker'a bağlanabiliyor" yazması kontrol kanalının ayrılması gerektiğine dair bir uyarıdır.
- "Sandbox Servisi" bölümü servisin bildirdiği bilgileri gösterir: yanıt verip vermediği, sabitlenmiş imaj, ana makine dizini, son sağlık denetiminin gerçekten başarıyla çalışıp çalışmadığı ve son denetim zamanı.
- Arka uç yeni yeniden başlatıldığında veritabanında kayıtlı sonuç hala "Kullanılabilir" durumundadır, ancak ölçülen değerler yalnızca bellekte tutulduğundan yeniden başlatmada silinir: sayfada dürüstçe "Ölçülmedi: arka uç yeni yeniden başlatıldı,
  önceki ölçüm değerleri kayboldu; bir dakika içinde otomatik olarak yeniden ölçülecek" yazar, elle tıklamaya gerek yoktur.
- Üç adımdan hangisi geçemezse "Nasıl Bağlanır" bölümünde doğrudan kopyalanabilecek bir komut verilir (sandbox servisini başlatma / araç imajını derleme / imaj digest sorgulama / ana makine dizinini yapılandırma).

#### Rota 2: Eski Rota (Arka Uçtan Doğrudan Docker)

Üç ön koşul gerektirir:

1. Arka uç imajında docker istemcisinin bulunması (`deploy/backend/Dockerfile` derlenirken varsayılan olarak `docker-ce-cli` kurulur;
   `INSTALL_DOCKER_CLI=false` ile derlenen imajda bulunmaz, bkz. Bölüm 2);
2. Oturum klasörü dizininin ana makinede ve arka uç kapsayıcısında **aynı mutlak yola** sahip olması. Sandbox kapsayıcısı (betiği çalıştıran kapsayıcı) ana makinenin Docker servisi tarafından
   başlatılır ve yalnızca ana makine üzerindeki yolları tanır—iki taraf farklıysa betik oturumdaki dosyaları göremez ve yazdığı dosyaları geri teslim edemez;
3. Arka uç kapsayıcısının ana makinedeki Docker servisini kontrol edebilmesi. Varsayılan compose bu ikisini de **bağlamaz**; açmak için `deploy/docker-compose.yml`
   dosyasındaki `backend` servisinin `volumes:` bölümü altındaki şu iki satırın yorum işaretini kaldırın ve ardından `docker compose up -d` çalıştırın:

   ```yaml
   volumes:
     - ./logs/backend:/app/logs
     - /app/data/assistant-workspace:/app/data/assistant-workspace
     - /var/run/docker.sock:/var/run/docker.sock
   ```

   > İlk satırda iki nokta üst üstenin her iki tarafı harfi harfine aynı olmalıdır: sağ taraf arka uç kapsayıcısındaki oturum klasörü dizinidir (`assistant.compaction.workspace-dir` ayarını
   > izler, varsayılanı `/app/data/assistant-workspace`), sol taraf ise ana makinedeki dizindir; Docker yalnızca ana makine üzerindeki yolları tanır.
   > Bağlandıktan sonra oturum klasörleri ana makinedeki bu dizinde kalır.
   > ⚠ Bu dizin mevcut `backend_data` biriminin (volume) **içine** bağlanır: bağlandıktan sonra birimdeki mevcut oturum klasörleri bu ana makine dizini tarafından örtülür ve görünmez olur
   > (veriler birimde durmaktadır, kaybolmaz). Halihazırda oturum dosyaları bulunan kurulumlarda bağlamadan önce birimdeki `assistant-workspace` içeriğini ana makine dizinine kopyalayın
   > (komut için `deploy/docker-compose.yml` içindeki aynı yerdeki açıklamaya bakın).
   > İkinci satırın bağlanması = arka uç kapsayıcısının ana makinenin Docker servisini kontrol edebilmesi, yani tüm makinedeki en yüksek yetkiye sahip olması demektir; kararı kendiniz verin.
   > Bağlanmadığında yalnızca "betik çalıştırma" kullanılamaz, tablo / doküman düzenleme normal şekilde çalışmaya devam eder.

Etkinleştirme yeri: "Yönetim → Çalışma Ortamı ve Depolama"; üç adımlı denetimin (docker komutu bulunuyor / servise bağlanılıyor / sıkılaştırılmış
test sandbox kapsayıcısı çalıştırılabiliyor) tamamı yeşile döndüğünde etkinleşmiş sayılır; sonrasında her gün gece yarısı yeniden denetlenir ve her kullanımdan önce 3 saniyelik yoklama yapılır. 3. adımda "dosyaların içeri girip dışarı çıkabildiğini" doğrulamak için gerçek bir oturum klasörü dizini bağlanır,
başarısız olursa sayfada hangi satırın eksik olduğu açıkça belirtilir. Bu rotanın sağlık denetimi koruma duvarlarını tek tek ölçmez, yalnızca "sandbox kapsayıcısının çalışabildiğini" doğrular;
bu nedenle sıkılaştırma kontrol listesindeki sandbox satırlarında "Ölçülmedi" yazar. Docker kurulu olmayan makinelerde yalnızca kurulum komutu ve doküman konumu gösterilir—"Kur" düğmesi yoktur,
sunucu yöneticinin yerine sistemde değişiklik yapmaz.

Her iki rota da hiçbir şeyi **otomatik olarak kurmaz**: araç imajında eksik bir bileşen olduğunda yönetim sayfası yalnızca neyin eksik olduğunu hatırlatır ve bir derleme komutu verir.

### Doküman Dönüştürme (İsteğe Bağlı)

Asistanın oturumdaki PPT / PPTX dosyalarını PDF'e dönüştürmesini sağlar (oturum klasörü `.ppt` ve `.pptx` destekler).
Varsayılan olarak kapalıdır (`assistant.conversion.enabled=false`);
kapalıyken asistanda `convert_document` aracı bulunmaz, yönetim sayfasında "Etkin Değil" görünür, **Docker otomatik kurulmaz ve imajlar otomatik çekilmez**.

Etkinleştirme adımları:

1. İşçi (worker) belirtecini üretin (yalnızca ortam değişkenine koyun, kaynak koduna yazmayın):

   ```bash
   export SMARTDOCK_CONVERTER_TOKEN=$(openssl rand -base64 24)
   # deploy/.env (gitignore kapsamında) içine yazın: SMARTDOCK_CONVERTER_TOKEN=...
   #                          SMARTDOCK_CONVERSION_ENABLED=true
   ```

2. Arka ucu ve iki işçiyi başlatın:

   ```bash
   cd deploy
   docker compose up -d --build backend
   docker compose --profile conversion up -d --build --scale converter=2
   ```

3. admin olarak giriş yapıp "Yönetim → Çalışma Ortamı ve Depolama" sayfasını açın, "Doküman Dönüştürme" bloğunda "Dönüştürme Görevleri Sayfasını Aç" düğmesine tıklayın; "Çalışıyor" durumunu ve 2 çevrimiçi işçiyi gördüğünüzde kullanıma hazırdır.

İşçi özellikleri (tasarım sayfasıyla tutarlı):

| Öğe | Değer |
|---|---|
| İşçi başına | 3 GB bellek / 1.25 CPU / pids 256 / shm 512 MB |
| Yalıtım | Yalnızca `converter_net` ağına bağlı (`internal: true`, dış ağ yok) / UID 10001 / salt okunur kök / tmpfs 1 GB / yetenekler kaldırılmış / yetki yükseltme yasak |
| Tek iş | Dönüştürücü sınırı: 50 MB, 300 sayfa, 180 saniye; çıktı oturum klasörüne ayrı dosya olarak kaydedilir ve klasörün 10 MB tek dosya sınırına tabidir (çıktı 10 MB'ı aşarsa doğrudan başarısız sayılır, yeniden denenmez—aynı kaynak dosya tekrar dönüştürüldüğünde yine aynı boyutta olur). Web üzerinden yüklenen kaynak dosyalar da önce bu sınıra tabidir |
| Kuyruk | Varsayılan Redis Stream (`smartdock:conversion:tasks`); görev kayıtları ve kiralamalar (lease) veritabanındadır, kuyruk bozulursa 5 saniyelik tamamlayıcı tarama devreye girer |
| Kullan-bırak döngüsü | Bir kapsayıcı aynı anda yalnızca tek iş yapar; 20 işi tamamladığında çıkar ve compose temiz bir kapsayıcıyı yeniden başlatır |

`SMARTDOCK_CONVERSION_QUEUE_PROVIDER` için `redis` veya `db` seçilebilir. RocketMQ bağdaştırıcısı ikinci faz kapsamındadır,
birinci fazda istemcisi dahil edilmemiştir; "otomatik algılama" beklemeyin—makinede başka bir sistemin mesaj kuyruğu çalışıyor olabilir.

Sağlık denetimi: kuyrukta bekleyen görev yokken `/actuator/health` her zaman UP durumundadır (tüm işçiler çevrimdışı kalsa bile kullanıcılar etkilenmez); kuyrukta iş varken 60 saniye boyunca
hiçbir işçiden kalp atışı (heartbeat) alınmazsa DOWN olur; yönetici "İş Alımını Duraklat" düğmesine tıkladığında yalnızca yeni görevler durdurulur, kuyruktakiler korunur.

**Çince dosya adları ve yerel kodlama (D14)**: Dönüştürücü oturum klasöründeki Çince dosya adlarını okuyup yazdığından arka uç JVM'inin UTF-8 yerel kodlamasını görmesi gerekir.
`deploy/backend/Dockerfile` içinde `LANG=C.UTF-8` / `LC_ALL=C.UTF-8` zaten ayarlanmıştır; Linux / macOS doğrudan çalıştırma betikleri (`start-backend.sh` /
`ry.sh`) ve aşağıdaki doğrudan çalıştırma komutları `-Dfile.encoding=UTF-8`, `-Dsun.jnu.encoding=UTF-8` ve
`LANG=C.UTF-8` / `LC_ALL=C.UTF-8` parametrelerinin tamamını birlikte içerir. Windows'taki iki betikte (`start-backend.ps1` / `ry.bat`) yalnızca ilk iki JVM parametresi yeterlidir:
Windows üzerindeki JVM dosya adlarını okuyup yazmak için işletim sisteminin yerleşik Unicode arayüzlerini kullanır, `LANG` / `LC_ALL` üzerinde etkili değildir ve
`-Dsun.jnu.encoding` ayarlansa da ayarlanmasa da sistem kod sayfasını izler (2026-12-20 tarihinde Win10 + JDK 21 üzerinde doğrulandı: kodlama parametresi olmadan başlatıldığında `sun.jnu.encoding` değeri GBK olur;
böyle varsayılan bir JVM ile boşluk, alt dizin ve emoji içerenler dahil Çince dosya adlarını oluşturma / listeleme / geri okuma / yeniden adlandırma işlemlerinin tamamı sorunsuz çalışır).
POSIX sistemlerde ana makine locale ayarı POSIX / ASCII ise `sun.jnu.encoding` değeri `ANSI_X3.4-1968` olarak kalır ve işçiler Çince yolları okurken doğrudan
`InvalidPathException` hatası verir (2026-12-06 tarihinde doğrulandı). HotSpot üzerinde `-Dsun.jnu.encoding=UTF-8` etkili olmayabileceğine dikkat edin;
**POSIX sistemlerde locale ortam değişkenleri de mutlaka birlikte ayarlanmalıdır** (dağıtım koruyucusu: POSIX betiklerinde ve bu dokümandaki doğrudan çalıştırma komutlarında her ikisini de denetler, Windows betiklerinde yalnızca JVM parametrelerini denetler).

### Sağ Panel Metin Önizleme Sınırı (İsteğe Bağlı)

Sağ panelde metin / Markdown / CSV / JSON görüntülerken okuma arayüzü tek seferde en fazla
`assistant.workspace.preview-limit-bytes` döndürür (varsayılan 1 MB, ortam değişkeni
`SMARTDOCK_ASSISTANT_WORKSPACE_PREVIEW_LIMIT_BYTES`, 1 KB–8 MB aralığında sınırlandırılır). Sınır aşılırsa yalnızca başlangıç kısmı döndürülür ve indirme uyarısı gösterilir.
Ön uçta ek bir güvence daha bulunur: Markdown / JSON 512 KB karakteri aştığında tamamı DOM'a dönüştürülmez, düz metin olarak gösterilir (büyük dosyalar açıldığında arayüzün takılmasını önlemek için).

### Yükleme Sınırının Üç Değeri (İsteğe Bağlı)

Oturum klasöründe tek bir dosya için sınır 10 MB olup dış katmanlarda site genelinde iki yükleme sınırı daha vardır. Dıştan içe doğru en küçük sınır önce reddeder; 2026-12-06 tarihinde test makinesinde her katman tek tek doğrulanmıştır:

| Katman | Yapılandırıldığı yer | Varsayılan | Aşıldığında kullanıcının gördüğü |
|---|---|---|---|
| Ağ geçidi (nginx) | `deploy/frontend/nginx.conf` içindeki `client_max_body_size` | 100 MB | Ağ geçidinin kendi ham 413 sayfası (kullanıcı dostu değil) |
| Uygulama kapsayıcısı | `spring.servlet.multipart.max-file-size / max-request-size` | 500 MB | Bağlantı doğrudan kesilir, tarayıcı yalnızca "Ağ Hatası" görür |
| Oturum klasörü tek dosya | Koddaki sabit (`WorkspaceStore.DEFAULT_FILE_LIMIT`) | 10 MB | "Dosya çok büyük: tek bir dosya en fazla 10 MB olabilir, bu dosya yaklaşık N MB…" |

**Kapsayıcı katmanını 10 MB'ın altına düşürmeyin**: boyut bilgisi içeren yükleme isteklerinde kapsayıcı, istek henüz uygulamaya girmeden kendi sınırıyla karşılaştırma yapar ve sınır aşıldığında bağlantıyı doğrudan keser;
kullanıcı "Dosya çok büyük" uyarısını alamaz ve yalnızca "Ağ Hatası" görür—bu denetim uygulama filtrelerinden önce gerçekleştiğinden uygulama bunu yakalayamaz. İki sınır ters düştüğünde arka uç
başlangıç günlüklerinde bir WARN açıklaması yer alır; varsayılan yapılandırmayla dağıtım yapıyorsanız bu bölümü dikkate almanıza gerek yoktur.

"Dosya çok büyük" uyarısı **ağ geçidi üzerinden yapılan yüklemelerde kesin olarak alınır** (ağ geçidi önce istek gövdesinin tamamını alır, ardından arka uca iletir). Ağ geçidini atlayıp tarayıcıyla doğrudan arka uç portuna bağlanıldığında bu uyarı alınamaz
(tarayıcı yalnızca "Ağ Hatası" görür), komut satırı istemcileri doğrudan bağlandığında ise uyarıyı alır—bu nedenle tarayıcı erişimlerini her zaman ağ geçidi üzerinden geçirin.

## 5. Çok Örnekli Dağıtım (AI Asistan Yatay Ölçeklendirme)
Tek makinede varsayılan mod `local` olup sıfır Redis bağımlılığıyla çalışır. İki veya daha fazla arka uç sunucusunun AI asistanına aynı anda hizmet verebilmesi için aşağıdaki dört koşulun tamamı sağlanmalıdır;
biri bile eksik olursa "onay kartı A'da, yanıt B'ye düşüyor" veya "durdurma yalnızca bir bildirim gösteriyor" gibi sahte başarı durumları ortaya çıkar:

1. **Tüm kümede aynı paylaşımlı durum modu**: Tüm düğümlerde `SMARTDOCK_ASSISTANT_SHARED_STATE_MODE=redis` ayarlayın;
   bir kısmını `local`, bir kısmını `redis` yapmayın (`local` düğümü diğer makinelerdeki aktif çalışmaları ölü sayıp sonlandırır).
2. **Her örnek (instance) kimliğinin benzersiz olması**: `SMARTDOCK_ASSISTANT_INSTANCE_ID=backend-a` / `backend-b` ayarlayın (veya varsayılan
   `hostname:pid:rastgele-kod` değerini kullanın). Aynı kimlikle iki süreç başlatılması başlangıç doğrulaması tarafından reddedilir—aksi halde her iki taraf da
   "owner benim" diyerek birbirinin aktif çalışmasını sonlandırır.
3. **Girişte oturum yapışkanlı yönlendirme**: nginx, `X-Thread-Id` değerine göre tutarlı karma (aynı oturumu her zaman aynı makineye düşüren yönlendirme algoritması) uygulamalı ve
   `SMARTDOCK_ASSISTANT_STICKY_REQUIRE_HEADER=true` ayarını açık tutmalıdır (başlık eksikse doğrudan 400 döndürerek isteğin sessizce yanlış makineye düşmesini önler):

   ```nginx
   upstream smartdock_backend {
       hash $http_x_thread_id consistent;
       server 10.0.0.11:8090;
       server 10.0.0.12:8090;
   }
   ```

   Tutarlı karma olmadığında `/agui/run`, HITL onay kartları, karşı soru yanıtları ve akışı kaldığı yerden izleme istekleri canlı oturum durumu bulunmayan başka bir makineye düşebilir;
   bu durumda asistan anlaşılır bir dille "sayfayı yenileyip tekrar deneyin" yanıtı döndürse de kullanıcı deneyimi yine bozulur.
4. **Trafiği açmadan önce veritabanını yükseltin**: Önce `backend/script/sql/migration/` altında bu sürümde eklenen yeni betikleri
   (en azından `2026-11-01_assistant_run_owner.sql` ve `2026-11-01_assistant_attachment_owner.sql`)
   çalıştırın, ardından arka ucu kademeli olarak yeniden başlatın; geçiş sırasında eski sürümle (owner alanı bulunmayan)
   yeni sürümün bir arada çalışmasını önlemek için önce eski düğümleri upstream'den çıkarın.

> **Değişken yeniden adlandırma notu (2026-11-22)**: Bu bölümdeki anahtarların eski adı `DCS_ASSISTANT_*` idi; artık
> `SMARTDOCK_ASSISTANT_*` olarak standartlaştırıldı (`SMARTDOCK_AI_CONFIG_KEY` gibi mevcut değişkenlerle aynı stilde).
> `application.yml` içinde **çift okuma** uygulanır—yeni ad önceliklidir, eski ad yedek (fallback) olarak okunur; böylece eski adlarla kurulmuş ortamlar
> değişiklik yapılmadan da normal şekilde başlar. Eski adlar bir sonraki ana sürüme kadar korunacaktır; yeni kurulumlarda yalnızca yeni adları kullanın.

> Plan kartları, onay sonuçları ve örnek kiraları (lease) Redis'te `global:asst:` öneki altında tutulur
> (`AssistantSharedState.KEY_PREFIX`; `global:smartdock:asst:` **değildir**—
> öneke göre sorun giderirken kod sabitlerini esas alın);
> yanıt gövdeleri ve kullanıcı cevap içerikleri Redis'e yazılmaz. Yerel makine `threadSessionManager` oturum durumunu hâlâ kendi üzerinde tuttuğu için,
> "oturumun orijinal makineye sabitlenmesi" bir performans iyileştirmesi değil, doğruluk ön koşuludur.

## 6. Bare-Metal Kurulum (Docker Olmadan)

1. PostgreSQL 18: Boş veritabanı oluşturduktan sonra `backend/script/sql/baseline/` içindeki yedi SQL betiğini sırayla çalıştırın (01→07; 05 isteğe bağlı demo verisidir, varsayılan olarak yüklenmez, yalnızca demo gerektiğinde manuel çalıştırın);
2. Redis 8: requirepass ayarını yapılandırın;
3. Başlatma:
   ```bash
   LANG=C.UTF-8 LC_ALL=C.UTF-8 java -Duser.timezone=GMT+8 \
     -Dfile.encoding=UTF-8 -Dsun.jnu.encoding=UTF-8 \
     -jar ruoyi-admin.jar \
     --server.port=8090 \
     --spring.datasource.dynamic.datasource.master.url=jdbc:postgresql://127.0.0.1:5432/smartdock \
     --spring.datasource.dynamic.datasource.master.password=<veritabani-parolaniz> \
     --spring.data.redis.host=127.0.0.1 --spring.data.redis.port=6379 --spring.data.redis.database=0 \
     --spring.data.redis.password=<redis-parolaniz>
   ```
4. Ön uç: `npm run build:prod` işleminden sonra `dist/` çıktısını herhangi bir statik sunucuya verin ve `/prod-api` yolunu 8090 portuna ters vekil (reverse proxy) ile yönlendirin
   (bkz. `deploy/frontend/nginx.conf`; SSE arabelleğe almayı kapatma yapılandırmasını korumaya dikkat edin).

## 7. Yükseltme

Resmi teslimat paketi kendi betikleriyle birlikte gelir (`deploy/` altında, sunucu dizini `/opt/smartdock`):

```bash
bash scripts/upgrade.sh deploy/update/smartdock-<tag>.tar.gz
bash scripts/upgrade.sh --rollback <zaman-etiketi|latest>
```

`upgrade.sh`; `manifest.json` / `MANIFEST.md5` doğrulamasını yapar, veritabanını ve eski jar/dist/migrasyon dizinlerini `update/bak/<zaman>/` konumuna yedekler, `state/applied-migrations.txt` üzerinden yeni migrasyonları hesaplayıp tek bir işlem (transaction) içinde çalıştırır, ardından jar/dist dosyalarını değiştirir, servisleri yeniden oluşturup başlatır ve `verify.sh` adımını çalıştırır; hata durumunda anlık görüntüyü korur ve geri alma komutunu yazdırır. Ayrıntılar için bkz. `deploy/README.tr.md`.

Manuel adımlar (betik olmadığında):

- Arka uç: Yeniden `mvn package` çalıştırdıktan sonra `docker compose up -d --build backend` uygulayın;
- Ön uç: Yeniden `npm run build:prod` çalıştırdıktan sonra `docker compose up -d --build frontend` uygulayın (`dist/` imajın içine gömülüdür, bkz. `deploy/frontend/Dockerfile`);
- Veritabanı: Bu temel sürümden sonraki tüm şema değişiklikleri yeni `NNN_*.sql` artımlı betikleri olarak eklenmeli ve sırayla çalıştırılmalıdır; mevcut bir PostgreSQL 17 konteynerini ana sürüm geçişiyle PostgreSQL 18'e yükseltirken (bağlama noktası `/var/lib/postgresql/data` yerine `/var/lib/postgresql` konumuna taşınır), önce PG17 çalışırken `scripts/backup.sh` ile tam yedek alın, eski `data/postgres` dizinini arşivleyin, yeni `postgres:18-alpine` konteynerini başlatın ve `scripts/restore-db.sh --yes --recreate` (`pg_restore` iş akışı; bkz. `docs/decisions/postgresql-18-feature-adoption.tr.md`) ile geri yükleyin;
- Mevcut veritabanını yükseltme (hesaplar zaten varsa): `/bootstrap` adımını atlayın, `SMARTDOCK_BOOTSTRAP_TOKEN` yapılandırmanıza da gerek yoktur; modül anahtarları ve dağıtım modu, `2026-12-14_platform_pivot_module_gate.sql` tarafından mevcut yetkilendirme ve hesaplara göre geriye dönük doldurulur (owner olarak ilk etkin süper yönetici, yoksa en küçük user_id alınır). Yükseltme sonrasında Kurumsal Yönetim Paneli'nde "Platform Operasyonları → Platform Ayarları → İş Modülleri" ile Çalışma Alanı Ayarları → Dağıtım Modu bölümlerini bir kez kontrol edin;
- Demo verisi: `05_demo_data.optional.sql` hem yeni hem mevcut veritabanlarında varsayılan olarak otomatik yüklenmez; demo gerektiğinde manuel olarak `psql -f` çalıştırın (komut için bkz. `deploy/README.tr.md`);
- Geri alma: Sabitlenmiş imaj sürümleri + kalıcı veri birimleri sayesinde `docker compose down` (`-v` eklemeden) ile güvenle geri dönülebilir; `scripts/upgrade.sh --rollback` eski jar/dist dosyalarını geri yükler ve veritabanına `restore-db.sh --yes --recreate` uygular.

**Ön uç statik dosyalarında "bağlama noktası (bind mount)" kullanırken karşılaşılan iki tuzak** (bind mount: ana makinedeki `dist/` dizininin doğrudan nginx konteynerine bağlanması ve konteynerin dosyaları doğrudan ana makineden okumasıdır. Tek komutla yığın başlatma bu yöntemi kullanmaz; yukarıdaki talimatları esas alın):

1. **Bağlama salt okunur olduğunda `docker cp` kesinlikle başarısız olur**—konteyner içine dosya kopyalama reddedilir. Dosyaları değiştirmek için ana makinedeki dizini güncelleyin.
2. **Yeni ve eski dizinleri `mv` ile yer değiştirdikten sonra konteyner hâlâ eski dosyaları okur**—bağlama işlemi konteyner başlatılırken o anki dizine kilitlenir, yer değiştirme sonrasında da eski dizini göstermeye devam eder;
   `nginx -s reload` işe yaramaz (yalnızca yapılandırmayı yeniden okur, yeniden bağlama yapmaz), mutlaka `docker restart <on-uc-konteyneri>` çalıştırılmalıdır.

Doğrulama (sayfaya bakmaktan daha hızlıdır ve "değişmemiş" durumunu doğrudan yakalar): giriş JS dosyasının adını hem ana makinede hem de konteyner içinde kontrol edin; ikisi birebir aynı olmalıdır.

```bash
grep -o 'index-[A-Za-z0-9_-]*\.js' <ana-makine-dist-dizini>/index.html
docker exec <on-uc-konteyneri> grep -o 'index-[A-Za-z0-9_-]*\.js' /usr/share/nginx/html/index.html
```

## 8. Sağlık Kontrolü

Canlı ortamda önce birleşik kabul betiğini çalıştırın:

```bash
cd /opt/smartdock/deploy && bash scripts/verify.sh
```

Bu betik; varsayılan gizli anahtar değerlerini, konteyner sağlığını, PostgreSQL tablo listesini/saat dilimini, Redis PING kontrolünü, MinIO kovalarını (bucket) ve `/oss/` vekilini (proxy), arka uç API'sini, konteyner içi JWT enjeksiyonunu, dinlenen portları (5432/6379/9000/9001/8080 portlarının dışarıya açılması yasaktır), günlük döndürme/yedekleme cron görevlerini ve OpenSandbox yapılandırması ile digest değerini kapsar. Hata ayıklama/izleme uç noktaları nginx üzerinden her zaman 404 döndürür (güvenlik uyumluluğu gereği, bkz. nginx.conf); sağlık durumunu konteyner katmanından kontrol edin:

```bash
docker compose ps                    # Her servisin healthcheck durumu
docker logs -f smartdock-backend --tail 200   # Arka ucun ayrı sağlık yoklaması yoktur; başlangıç günlüklerini, GC ve istisnaları izleyin
```

## 9. Harici Yönetim Konsolu URL'leri, Demo Kipi ve Çok Hatlı Geliştirme Portları

Tam mimari değerlendirme ve üst akış senkronizasyonu doğrulama tablosu için bkz. [Üst Akış Dağıtım ve Yapılandırma Değişiklikleri Değerlendirmesi](decisions/upstream-deploy-config-assessment.tr.md).

### 9.1 İzleme ve Zamanlayıcı Konsolu URL'leri (`VITE_APP_MONITOR_ADMIN` / `VITE_APP_SNAILJOB_ADMIN`)

- `frontend/.env.development` ve `frontend/.env.production` dosyalarında `VITE_APP_MONITOR_ADMIN = ''` ve `VITE_APP_SNAILJOB_ADMIN = ''` varsayılan olarak boş bırakılır.
- Standart `deploy/docker-compose.yml` yığını bağımsız bir Spring Boot Admin veya SnailJob sunucusu başlatmaz (`SPRING_BOOT_ADMIN_CLIENT_ENABLED: "false"`). Değerler boş bırakıldığında "Çalışma İzleme" altındaki ilgili ekranlar bozuk `403` iframe yerine temiz bir bilgilendirme boş durumu (`<el-empty>`) gösterir.
- Ortam bazında yapılandırma (`import.meta.env.VITE_*` derleme zamanında statik gömülür):
  - **Yerel geliştirme**: gitignore kapsamındaki `frontend/.env.development.local` dosyasında `VITE_APP_MONITOR_ADMIN='http://127.0.0.1:<port>'` ve/veya `VITE_APP_SNAILJOB_ADMIN='http://127.0.0.1:<port>'` tanımlayın.
  - **Test / Üretim**: Yalnızca kimlik doğrulamalı HTTPS arkasında çalışan bir Spring Boot Admin veya SnailJob konsolu kurulduğunda, `npm run build:prod` çalıştırmadan önce derleme ortam değişkeni veya gitignore kapsamındaki `frontend/.env.production.local` ile HTTPS adresini verin, ardından `smartdock-frontend` imajını yeniden oluşturun.

### 9.2 Canlı Demo Kipi (`demo.enabled`) ve `05_demo_data.optional.sql` Ayrımı

- **Canlı Demo Kipi (`demo.enabled`)**: `sys_config` tablosundaki `demo.enabled` anahtarı varsayılan olarak `'false'` değerindedir (yedek ortam değişkenleri: `DEMO_MODE=false`, `DEMO_USERNAME=demo`). Süper yönetici **Sistem → Sistem Ayarları** ekranından anahtarı açtığında arka ucu yeniden başlatmadan anında devreye girer:
  - Giriş ekranında parolasız tek tıkla demo girişi (`POST /auth/demo-login`) açılır;
  - Yalnızca varsayılan kiracı `000000` + `demo` kullanıcı adı + `demo_member` rolü + süper yönetici olmama koşulları birlikte sağlandığında demo oturumu sayılır;
  - Parola, profil, e-posta, üçüncü taraf hesap bağlama ve parola sıfırlama olmak üzere 5 self-servis değişiklik yolu kilitlenir;
  - Yönetim menüleri Profilleme ve Analiz, Görev Merkezi ve AI Asistanı ile sınırlandırılır; günlük kota `30` konuşma turu + `10` web aramasıdır ve her gün `04:00`'te yalnızca `demo` hesabının verileri otomatik sıfırlanır.
- **`05_demo_data.optional.sql` ile farkı**: `05_demo_data.optional.sql` (`admin` ve `user001`–`user003`, açık parola `admin123`) yalnızca çevrimdışı yerel geliştirme içindir ve üretim veritabanına kesinlikle yüklenmemelidir. Herkese açık tanıtım ortamlarında `05_demo_data.optional.sql` çalıştırılmaz; bunun yerine `demo.enabled` anahtarı kullanılır.

### 9.3 Çok Hatlı Paralel Yerel Geliştirme Portları (`5188–5197` / `8090–8099`)

Tekil yerel geliştirme varsayılanları ön uç `5188` ve arka uç `8090` olarak kalır. Aynı makinede birden fazla çalışma ağacını paralel başlatırken izlenen dosyaları değiştirmeden eşleşik hat değişkenlerini kullanın:

```bash
# Arka uç (2. hat örneği: 8091)
SMARTDOCK_SERVER_PORT=8091 ./backend/script/bin/start-backend.sh

# Ön uç (2. hat örneği: 5189 -> http://localhost:8091)
cd frontend
VITE_APP_PORT=5189 VITE_API_PROXY_TARGET=http://localhost:8091 npx vite --port 5189 --host --strictPort
```
