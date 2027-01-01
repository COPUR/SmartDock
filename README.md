<p align="right"><b>Türkçe</b> | <a href="README.en.md">English</a> | <a href="README.zh.md">中文</a></p>

<h1 align="center">
  <img src="docs/images/hero-r7.png" alt="SmartDock: yapay zekâ asistanınızı mevcut iş sistemlerinize bağlayın. Gerçek veri sorgulama, gerçek iş akışları ve yazma öncesi onay sunan açık kaynaklı ajan çalışma alanı" width="100%">
</h1>

<p align="center">
  <b><a href="#hızlı-başlangıç">3 adımda çalıştırın →</a></b> |
  <a href="#6-betik-çalıştırma-sandbox-içinde-çalıştır-bitince-imha-et-varsayılan-kapalı">Betik çalıştırma (sandbox, varsayılan kapalı)</a> |
  <a href="docs/project-summary.tr.html">Tek sayfada mevcut sürüm</a> |
  <a href="CHANGELOG.tr.md">Sürüm Notları (v2.0.0-i18n)</a> |
  <a href="README.en.md">English summary</a>
</p>

**SmartDock, açık kaynaklı bir yapay zeka ajanı çalışma alanıdır**: sohbet içinden gerçek verileri sorgulayın ve gerçek iş süreçlerini yürütün; becerileri Markdown ile yazıp tek tıkla devreye alın; yazma işlemleri varsayılan olarak yürütülmeden önce onay ister. Aynı süreç (process) içinde bağımsız olarak da kullanılabilen bir kullanıcı profilleme ve davranış analizi motoru barındırır. Apache-2.0.

**Kimler için**: SOP'leri beceriye dönüştürmek isteyen iş birimi üyeleri | Kimin aktif olduğunu ve nerede takıldığını görmek isteyen operasyon ekipleri | Yetkileri, maliyetleri ve denetimi yöneten yöneticiler | İş sistemlerini entegre etmek isteyen geliştiriciler.

**Nasıl denenir**: Her iki kurulum yönteminde de önce yerel makinede paketleme yapılır (JDK 21 / Maven 3.8+ / Node.js ≥ 20.19), buna ek olarak PostgreSQL 17 + Redis 8 gerekir (Docker yönteminde konteynerlerle başlatılır); başlattıktan sonra kendi model API anahtarınızla giriş yapıp hemen kullanabilirsiniz → [Hızlı Başlangıç](#hızlı-başlangıç).

## Pratik Yetenekler

> Yeni kurulumda varsayılan olarak yalnızca temel yetenekler açıktır: beş iş modülü (Profilleme / Faturalandırma / Risk Kontrolü / Görevler / Dosya Güvenliği), betik çalıştırma sandbox'ı ve belge dönüştürme varsayılan olarak kapalıdır; Kurumsal Yönetim Paneli içinde "Platform Operasyonları → İş Modülleri" bölümünden ihtiyaca göre açılır.

[1 Dosya İşleme](#1-dosya-işleme-bir-proje-seçin-işi-asistana-bırakın) · [2 Sohbette Veri Sorgulama](#2-sohbette-gerçek-veri-sorgulama) · [3 Beceriler](#3-beceriler-tek-tıkla-hazır-istem) · [4 Yazma Öncesi Onay](#4-yazma-işlemlerinde-yürütme-öncesi-onay) · [5 Otomasyon](#5-otomasyon-zamanı-geldiğinde-salt-okunur-tek-tur-çalıştırma) · [6 Betik Çalıştırma (Sandbox, Varsayılan Kapalı)](#6-betik-çalıştırma-sandbox-içinde-çalıştır-bitince-imha-et-varsayılan-kapalı) · [7 Veri Analizi ve Profilleme](#7-veri-analizi-ve-kullanıcı-profilleme)

### 1. Dosya İşleme: Bir Proje Seçin, İşi Asistana Bırakın

Yerel bir klasör seçip kopyasını yükleyerek bir proje oluşturun: sağdaki dosya paneli proje dosyalarını listeler; sohbette asistandan bunları işlemesini (özetleme, dosya düzenleme, çıktı üretme) istersiniz ve sonuçlar bu projenin oturum klasörüne geri yazılarak sağdaki dosya panelinden önizlenir veya indirilir. Orijinal klasörünüz değiştirilmez.

<p align="center">
  <img src="docs/images/screenshots/01-workspace-files.tr.gif" width="760" alt="Gerçek dosya işleme akışı: yerel klasör seçip kopyasını yükleyerek proje oluşturma, sohbette asistana dosyaları işletme ve sonuçları oturum klasörüne yazıp sağ dosya panelinde önizleme veya indirme">
  <br><sub>Ekranda gerçekleşen akış: Proje seçimi → Sohbette asistana işleme talimatı → Sonuçların oturum klasörüne dönmesi → Sağdaki dosya panelinde önizleme / indirme; orijinal klasöre dokunulmaz.</sub>
</p>

Projeler ve dosya paneli açıklamaları için bkz. [Kullanım Kılavuzu](docs/usage.tr.md).

### 2. Sohbette Gerçek Veri Sorgulama

"Görevler" modülünü açtıktan sonra "Bekleyen işlerim neler?" diye sorduğunuzda model, iş sorgulama aracını çağırır ve yanıtı akış halinde (streaming) verir; araç adımları, geçen süre ve kredi tüketimi baştan sona görünür.

<p align="center">
  <img src="docs/images/screenshots/02-workspace-ask.tr.gif" width="760" alt="Gerçek çalışma alanı soru-cevap kaydı: 'Bekleyen işlerim neler?' sorusu sorulduğunda asistan beklemedeki işler aracını çağırır, şu anda bekleyen iş olmadığını yanıtlar ve araç adımları ile kredi tüketimini gösterir">
  <br><sub>Ekranda gerçekleşen akış (demo veritabanı kaydı): Soru sorma → Bekleyen iş sorgulama aracını çağırma → Şu anda bekleyen iş olmadığını yanıtlama → Araç adımlarını genişletme.</sub>
</p>

Gerçekleme ve entegrasyon yöntemi için bkz. [Ajan Motoru](docs/agent-engine.tr.md).

### 3. Beceriler: Tek Tıkla Hazır İstem

Bir beceri, bir `SKILL.md` dosyasıdır: `description` katalogda yerleşik tutulur, gövde metni ise yalnızca ihtiyaç duyulduğunda okunur; Yetenek Merkezi'nde düzenlediğinizde bir sonraki sohbet turunda doğrudan devreye girer.

<p align="center">
  <img src="docs/images/screenshots/03-workspace-skill.tr.gif" width="760" alt="Gerçek beceri kartı kullanımı: 'Haftalık Rapor Yaz' kartına tıklandığında giriş kutusu beceri istemiyle otomatik doldurulur ancak kullanıcı adına gönderilmez">
  <br><sub>Ekranda gerçekleşen akış: "Haftalık Rapor Yaz" beceri kartına tıklama → Giriş kutusuna tam istemin otomatik doldurulması; gönderme tuşu yine kullanıcıya bırakılır.</sub>
</p>

Beceri biçimi, üç katmanlı yükleme ve rol/kiracı çift geçiş kontrolü için bkz. [Ajan Motoru](docs/agent-engine.tr.md).

### 4. Yazma İşlemlerinde Yürütme Öncesi Onay

Varsayılan "Önce Sor" modunda yazma araçları, veritabanına kalıcı kayıt yapmadan önce durarak bu adımın neyi değiştireceğini belirten bir onay kartı çıkarır; iptal edildiğinde değişiklik oluşmaz, onaylandığında ise işlem yürütülür ve denetim kaydı bırakılır. Örnekteki görev oluşturma işlemi için önce "Görevler" modülünün açılması gerekir.

<p align="center">
  <img src="docs/images/screenshots/04-workspace-hitl.tr.png" width="100%" alt="Yazma işlemi onay kartı: görev taslağı oluşturulurken onay beklemek için durur, onaylandığında gerçek verinin değişeceğini belirtir ve İptal ile Yürütmeyi Onayla düğmelerini sunar">
  <br><sub>Ekranda gerçekleşen akış: Görev taslağı oluşturma isteği → Onay bekleme → İptal / Yürütmeyi Onayla düğmeleriyle birlikte "Bu işlemi yürütmek istediğinizden emin misiniz?" kartının belirmesi.</sub>
</p>

Çalışma modları (Önce Sor / Otonom / Plan / Tam Erişim) ve onay kesme mekanizması için bkz. [Ajan Motoru](docs/agent-engine.tr.md).

### 5. Otomasyon: Zamanı Geldiğinde Salt Okunur Tek Tur Çalıştırma

Görevi tek cümleyle açıklayın ve bir zaman seçin; zamanı geldiğinde yalnızca salt okunur araçlarla tek bir tur çalışır, sonuçlar bildirimlere ve oturuma düşer. Yazma işlemleri yürütülmez, hata durumunda nedeni sayfada görülebilir ve üst üste 3 başarısız çalışmada görev otomatik olarak devre dışı bırakılır.

<p align="center">
  <img src="docs/images/screenshots/05-workspace-automation.tr.gif" width="760" alt="Gerçek otomasyon akışı: 'Haftalık Rapor Yaz' şablonundan yeni otomasyon oluşturulduğunda form görev açıklamasını ve her Cuma 17:00 zamanlamasını otomatik doldurur">
  <br><sub>Ekranda gerçekleşen akış: Otomasyon sayfası → "Haftalık Rapor Yaz" şablonuna tıklama → Yeni oluşturma formunda açıklama, çalışma saati ve sonraki beş çalışma tarihinin otomatik doldurulması.</sub>
</p>

Giriş noktası ve kullanım için bkz. [Kullanım Kılavuzu](docs/usage.tr.md).

### 6. Betik Çalıştırma: Sandbox İçinde Çalıştır, Bitince İmha Et (Varsayılan Kapalı)

Dosyaları oturum klasörüne koyup asistana "bunu betikle çalıştır" deyin: varsayılan "Önce Sor" modunda önce betiğin kaynak kodunu gösteren bir onay kartı çıkar, onayınızdan sonra betik tek kullanımlık bir konteyner içinde yürütülür; yeni üretilen dosyalar oturum klasörüne geri aktarılır, yüklenen orijinal dosyalar değişmez, geri aktarılmayan her şey konteynerle birlikte imha edilir.

<p align="center">
  <a href="docs/images/sandbox-scenario.png"><img src="docs/images/sandbox-scenario.png" width="100%" alt="SmartDock betik sandbox senaryosu: oturum klasörü → onay kartı → tek kullanımlık konteyner → sonuçların geri yazılması; yerel Docker rotasında ağ kapalı, salt okunur kök, root dışı kullanıcı, yetenekler kaldırılmış ve yetki yükseltme engelli; OpenSandbox rotasında root dışı kullanıcı, sıfırlanmış yetkiler ve kaynak sınırları vardır ancak ağ yalıtımı ve salt okunur kök yoktur"></a>
  <br><sub>Betik çalıştırma senaryosu (tam boy görmek için tıklayın): Dosya girişi → Onay kartı → Tek kullanımlık konteyner → Sonuçların geri yazılması; iki dağıtım rotasının yalıtım sınırları birbirinden farklıdır ve özellik varsayılan olarak kapalıdır.</sub>
</p>

İki rotanın yalıtım kabiliyetleri farklıdır:

| Rota | Yalıtım ve Sınırlar |
|---|---|
| Yerel Docker rotası | Ağ erişimi kapalı, salt okunur kök dizin, root olmayan kullanıcı, kaldırılmış yetenekler (capabilities), yetki yükseltme engeli; 1 çekirdek / 512 MiB / en fazla 128 süreç. Bedeli, arka ucun ana makinedeki Docker'ı kontrol edebilmesidir (en yüksek yetkiye eşdeğerdir). |
| OpenSandbox servis rotası (önerilen) | Root olmayan kullanıcı (sabit araç imajı), sıfırlanmış sistem yetkileri, 1 çekirdek / 512 MiB / en fazla 4096 süreç; **ağ kesintisi ve salt okunur kök dizin yoktur**. Arka uç yalnızca HTTP isteği gönderir, `docker.sock` ile temas etmez. |

<p align="center">
  <a href="https://github.com/opensandbox-group/OpenSandbox" target="_blank" rel="noopener"><img src="docs/images/opensandbox-logo.svg" width="22" height="22" alt="OpenSandbox logo"></a>
  <sub>OpenSandbox servis rotası, açık kaynaklı <a href="https://github.com/opensandbox-group/OpenSandbox">OpenSandbox</a> (Apache-2.0) projesine dayanır</sub>
</p>

> Varsayılan olarak kapalıdır; yalnızca süper yönetici tarafından açılabilir ve etkinleştirilmeden önce üç adımlı kontrolden geçmesi zorunludur (bkz. [Sandbox Belgeleri](docs/sandbox.tr.md)). Her iki rota da "tamamen güvenilmeyen kodların bile gönül rahatlığıyla çalıştırılabileceği" sert bir yalıtım sunmaz; yüksek riskli betikler için yine insan incelemesi gerekir.

### 7. Veri Analizi ve Kullanıcı Profilleme

"Profilleme" modülü açıldığında iş aksiyonları olaya dönüşür; oturum yeniden oluşturma, sayfa ve yol analizi, huni (funnel), elde tutma (retention), aktiflik ve özel analizler yapılabilir. Profilleme tarafında ise yapılandırılan boyutlara göre puanlama, segmentasyon ve düşük puan incelemesi hesaplanır; her hesaplamada anlık görüntü (snapshot) saklanır.

<p align="center">
  <img src="docs/images/screenshots/06-profile-analytics.tr.png" width="100%" alt="Veri Analizi Merkezi gerçek arayüzü: son 30 gün aralığında üstte altı metrik kartı ve kullanım eğilimi çizgi grafiği, solda profilleme ve analiz gezinme menüsü">
  <br><sub>Ekranda gerçekleşen akış: Veri Analizi Merkezi "Kullanım Özeti" sayfası; haftalık aktif kullanıcıları, aktif kullanıcı sayısını, tek sayfadan hemen çıkma oranını, ortalama kalma süresini ve kullanım eğilimlerini gösterir (demo verisi).</sub>
</p>

Profilleme ve davranış analizi ayrıntıları için bkz. [Kullanıcı Profilleme Motoru](docs/profile-engine.tr.md) ve [Kullanım Kılavuzu](docs/usage.tr.md).

## Hızlı Başlangıç

Kurulum sırasıyla yalnızca üç adımdan oluşur:

1. **Veritabanlarını hazırlayın**: PostgreSQL 17 (veri depolama) ve Redis 8 (önbellek / oturum); ikisi de zorunludur.
2. **Arka ucu başlatın**: Veritabanlarına bağlanır ve 8090 portunu dinler.
3. **Ön ucu başlatın**: Tarayıcıdan sayfayı açın (Docker yönteminde 80, yerel kurulumda 5188), ilk kurulum adımlarını tamamlayın ve model API anahtarınızı girin.

Makinenize göre iki yöntemden birini seçin:

- **Docker varsa** (Linux / macOS veya Windows 10/11 + WSL2 + Docker Desktop) → "Yöntem 1"e bakın: veritabanı, Redis, MinIO, arka uç ve ön uç konteynerlerle ayağa kalkar; ayrıca PostgreSQL / Redis kurmanıza gerek kalmaz.
- **Docker yoksa** (Windows 10/11 veya Linux / macOS / WSL2) → "Yöntem 2"ye bakın: önce PostgreSQL 17, Redis 8 ve JDK / Maven / Node bileşenlerini kendiniz kurun.

İki yöntem arasındaki yetenek farkları:

- Her iki yolda da kullanılabilenler: sohbet, uzmanlar, beceriler, yazma işlemi onay kartları, otomasyon, MCP, oturum klasörü, belge araç kutusu, kullanıcı profilleme ve analiz, Kurumsal Yönetim Paneli.
- Yeni kurulumda beş iş modülü, betik çalıştırma sandbox'ı ve belge dönüştürme (PPT'den PDF'e vb.) varsayılan olarak kapalıdır ve Kurumsal Yönetim Paneli içinde "Platform Operasyonları → İş Modülleri" bölümünden ihtiyaca göre açılır; PDF / Word / Excel vb. sağ panel önizlemeleri doğrudan kullanılabilir.
- Docker yöntemi dahili MinIO konteyneriyle gelir (ekler ve avatarlar için ilk başlatma sonrasında [Dağıtım Kılavuzu](docs/deploy.tr.md) uyarınca yapılandırma gerekir); yerel kurulumda sandbox ve belge dönüştürme varsayılan olarak bulunmaz, gerektiğinde ayrıca Docker kurulup yapılandırılır (Windows yerel arka uç + Docker Desktop uygulaması için bkz. [Sandbox Belgeleri](docs/sandbox.tr.md)); nesne depolama isteğe bağlıdır, kurulmadan da temel özellikler çalışır.

> Model sağlayıcı anahtarları depoda tutulmaz: sistemi başlatıp giriş yaptıktan sonra Kurumsal Yönetim Paneli içinde "Platform Operasyonları → AI Modelleri ve Anahtarlar" bölümünden girilir.

### Yöntem 1: Docker Compose (Docker Olduğunda Önerilir)

Başlamadan önce şunları doğrulayın:

- Docker Desktop (Windows'ta WSL2 arka ucu açık olmalıdır) veya Docker Engine 24+ sorunsuz çalışıyor ve `docker compose version` komutu çıktı veriyor;
- JDK 21, Maven 3.8+ ve Node.js ≥ 20.19 kurulu (1. adımda ana makinede paketleme yapılır, Docker imajları hazır jar ve dist çıktısını doğrudan içine alır);
- 80 portu boş; kullanımdaysa başlatmadan önce `deploy/.env` içindeki `HTTP_PORT` değerini değiştirin.

Aşağıdaki komutlar **bash terminalinde** çalıştırılmalıdır: Windows'ta WSL2 veya Git Bash kullanın, doğrudan PowerShell içinde çalıştırmayın.

**1. Adım: Arka ucu ve ön ucu paketleyin** (depo kök dizininde çalıştırın):

```bash
(cd backend && mvn clean package -DskipTests)
(cd frontend && npm install && npm run build:prod)
```

İşlem tamamlandığında `backend/ruoyi-admin/target/ruoyi-admin.jar` ve `frontend/dist/` üretilir.

**2. Adım: Yapılandırmayı hazırlayın ve 5 konteyneri başlatın**:

```bash
cd deploy
cp .env.example .env
```

Oluşturulan `deploy/.env` dosyasını düzenleyerek en azından şu alanları değiştirin:

- `POSTGRES_PASSWORD`, `REDIS_PASSWORD`, `MINIO_PASSWORD`: veritabanı, Redis ve MinIO parolaları;
- `SMARTDOCK_AI_CONFIG_KEY`, `SMARTDOCK_MCP_HEADERS_KEY`: birbirinden farklı olması gereken iki zorunlu şifreleme anahtarı (her biri boşluk içermeyen 16/24/32 görünür ASCII karakter), her birini `openssl rand -base64 24` komutuyla ayrı ayrı üretin; `SMARTDOCK_KB_CREDENTIAL_KEY` (harici bilgi tabanı kimlik bilgilerini şifrelemek için üçüncü anahtar) harici bilgi tabanı yapılandırılırken zorunludur, ilk iki anahtardan farklı olmalıdır ve yine `openssl rand -base64 24` ile üretilebilir;
- `SMARTDOCK_BOOTSTRAP_TOKEN`: yeni ve boş bir veritabanı için ilk başlatma parolası, `openssl rand -hex 16` ile üretin; verisi olan mevcut veritabanlarında boş bırakın;
- `SMARTDOCK_CONVERTER_TOKEN`: belge dönüştürmeyi açmasanız bile doldurulmalıdır (Compose bu değişkeni doğrular), `openssl rand -base64 24` ile üretin.

> `POSTGRES_DB` / `POSTGRES_USER` şu anda Compose içinde sabitlenmiştir; şablondaki varsayılan değerleri koruyun. Derleme makinesi Docker yazılım depolarına bağlanamıyorsa veya OpenSandbox servis rotasını kullanıyorsanız başlatmadan önce `.env` içinde `INSTALL_DOCKER_CLI=false` ayarını tanımlayın.

Ardından `deploy/` dizininde başlatın:

```bash
docker compose up -d --build
```

`docker compose ps` çıktısında postgres / redis / minio / backend / frontend servislerinin tümünü running veya healthy olarak görmeniz neredeyse hazır olduğunu gösterir; `backend` için healthcheck bulunmadığından günlüklerde `Started DromaraApplication` satırının görünmesini bekleyin:

```bash
docker compose logs backend | grep "Started DromaraApplication"
```

İlk başlatmada PostgreSQL başlangıç SQL dosyalarını (`deploy/sql/initdb/`, varsayılan olarak 05 demo verisini atlar) otomatik çalıştırır, elle tablo oluşturmaya gerek yoktur; başlatma hatası olursa `docker compose logs postgres` çıktısına ve [initdb Açıklamaları](deploy/sql/initdb/README.tr.md) sayfasına bakın.

**3. Adım: Sayfayı açın**: Tarayıcıdan `http://localhost` adresine gidin (`HTTP_PORT` değerini değiştirdiyseniz kendi portunuzu kullanın).

- Yeni ve boş veritabanı `/bootstrap` ekranına girer; `SMARTDOCK_BOOTSTRAP_TOKEN` değerini girerek ilk sorumlu hesabını oluşturun ve parolasını değiştirin; verisi olan mevcut veritabanında doğrudan giriş yapın.
- MinIO yönetim konsolu yerel `127.0.0.1:9001` adresindedir (API portu 9000); ekler ve avatarlar için ilk başlatma sonrasında [Dağıtım Kılavuzu](docs/deploy.tr.md) adımlarına göre `sys_oss_config` ayarını ve kova politikasını yapılandırın.
- Tüm ortam değişkenleri, veri dizinleri, yükseltme ve yedekleme ayrıntıları için bkz. [Dağıtım Kılavuzu](docs/deploy.tr.md).

### Yöntem 2: Yerel Kurulum (Docker Olmadan)

Önce şu 4 maddeyi doğrulayın:

1. **PostgreSQL 17 çalışıyor**, `psql --version` komutu çıktı veriyor ve bir süper kullanıcının parolasını biliyorsunuz (şablon varsayılan olarak `postgres` kullanır; Homebrew / Linux kurulumlarında yaygın varsayılan mevcut sistem kullanıcı adınızdır—`postgres` rolü yoksa aşağıdaki komutlarda geçen `-U postgres` ifadesini kendi süper kullanıcınızla değiştirin). 1. adımda veritabanını ve `pg_trgm` eklentisini oluşturmak için bu hesap kullanılacaktır.
2. **Redis 8 erişilebilir durumda** (yerel 6379 veya uzak sunucu); aşağıda varsayılan olarak yerel `127.0.0.1:6379` ve parolasız bağlantı esas alınmıştır. Windows için resmi yerel Redis 8 sürümü yoktur: uzak bir Redis sunucusuna bağlanın veya uyumlu bir servis kurun.
3. **JDK 21, Maven 3.8+ ve Node.js ≥ 20.19** kurulu ve PATH içinde yer alıyor (`java -version`, `mvn -v` ve `node -v` komutlarının hepsi çıktı veriyor).
4. **Depo kök dizininde** çalışıyorsunuz. Windows'ta PowerShell kullanın ve PostgreSQL bin dizinini PATH'e ekleyin (ör. `C:\Program Files\PostgreSQL\17\bin`); Linux / macOS / WSL2 üzerinde bash kullanın.

Windows'ta PowerShell; Linux / macOS / WSL2'de bash kullanın. Aşağıdaki her adımda iki ortamın komutları bire bir eşleşir. Windows'ta `.ps1` betiğini ilk çalıştırmada ilke engeline takılırsanız önce `Set-ExecutionPolicy -Scope Process Bypass` komutunu yürütün.

**1. Adım: Veritabanını başlatın** (boş veritabanında yalnızca bir kez yapılır):

Bu adım boş `smartdock` veritabanını oluşturur, ardından `deploy/sql/initdb/` altındaki tablo oluşturma, başlangıç verisi ve artımlı taşıma SQL dosyalarını sırayla çalıştırır. Windows'ta karakter bozulmasını önlemek için önce UTF-8 kodlamasını ayarlayın.

Windows (PowerShell):

```powershell
$env:PGCLIENTENCODING = "UTF8"
createdb -U postgres -E UTF8 smartdock
if ($LASTEXITCODE -ne 0) { throw "Veritabanı oluşturma başarısız: PostgreSQL servisini, rol parolasını veya PGPASSWORD değişkenini kontrol edin" }
$sqlFiles = @(
  'deploy/sql/initdb/00_extensions.sql',
  'deploy/sql/initdb/01_schema.sql',
  'deploy/sql/initdb/02_reference.sql',
  'deploy/sql/initdb/03_identity.sql',
  'deploy/sql/initdb/04_role_menu.sql',
  'deploy/sql/initdb/06_profile_protocol.sql',
  'deploy/sql/initdb/07_analytics.sql',
  'deploy/sql/initdb/08_migrations.sql'
)
foreach ($f in $sqlFiles) {
  Write-Host "→ $f"
  psql -v ON_ERROR_STOP=1 -U postgres -d smartdock -f $f
  if ($LASTEXITCODE -ne 0) { throw "SQL yürütme başarısız: $f" }
}
```

Linux / macOS / WSL2 (bash):

```bash
export PGCLIENTENCODING=UTF8
if ! createdb -U postgres -E UTF8 smartdock; then
  echo "Veritabanı oluşturma başarısız: PostgreSQL servisini, rol parolasını veya PGPASSWORD değişkenini kontrol edin"
else
  for f in deploy/sql/initdb/00_extensions.sql deploy/sql/initdb/01_schema.sql deploy/sql/initdb/02_reference.sql \
           deploy/sql/initdb/03_identity.sql deploy/sql/initdb/04_role_menu.sql deploy/sql/initdb/06_profile_protocol.sql \
           deploy/sql/initdb/07_analytics.sql deploy/sql/initdb/08_migrations.sql; do
    echo "→ $f"
    psql -v ON_ERROR_STOP=1 -U postgres -d smartdock -f "$f" || { echo "SQL yürütme başarısız: $f"; break; }
  done
fi
```

Başarı ölçütü: yukarıdaki komutlar hata vermemeli ve aşağıdaki öz denetim komutu **0 satır çıktı vermelidir** (listedeki tüm tablolar eksiksiz demektir):

```bash
psql -U postgres -d smartdock -f deploy/sql/verify-schema.sql
```

Dikkat:

- `psql` parola isterse isteme girin veya mevcut terminalde önce `PGPASSWORD` ortam değişkenini ayarlayın (PowerShell ve bash destekler); parolaları depoya yazmayın.
- Verisi olan mevcut bir veritabanını tekrar oluşturmayın; eksik taşımaları uygulamak için bkz. [Veritabanı Temel Çizgi Açıklamaları](backend/script/sql/baseline/README.tr.md).
- Yalnızca demo verisini deneyimlemek istiyorsanız `deploy/sql/initdb/` altındaki `05_demo_data.optional.sql` betiğini elle çalıştırın: içinde 4 demo hesabı (`admin` / `user001`~`user003`, varsayılan parola `admin123`) ve bir demo görevi bulunur; temiz kurulumda bunu atlayıp ilk başlatma parolasıyla ilk sorumlu hesabını oluşturun.

**2. Adım: Arka uç yapılandırmasını üretin** (`backend` dizinine girin):

Yeni ve boş veritabanında aşağıdaki betiği çalıştırın; üç rastgele şifreleme anahtarı + ilk başlatma parolası içeren `backend/config/smartdock.yml` dosyasını (gitignore kapsamındadır) üretir ve ilk başlatma parolasını ekrana yazdırır—4. adımda kullanmak üzere not edin. Dosya zaten varsa betik üzerine yazmaz ve anahtarları sıfırlamaz.

Windows (PowerShell):

```powershell
cd backend
./script/bin/init-backend-config.ps1
```

Linux / macOS / WSL2 (bash):

```bash
cd backend
./script/bin/init-backend-config.sh
```

Verisi olan mevcut bir veritabanında bu betiği çalıştırmayın (anahtarları yeniden üreteceği için eski şifreli metinler çözülemez); bunun yerine mevcut üç anahtarınızı `backend/config.example.yml` şablonunu baz alarak `backend/config/smartdock.yml` dosyasına işleyin (harici bilgi tabanı etkin değilse `kb-credential-key` boş bırakılabilir).

**3. Adım: Arka ucu paketleyin ve başlatın** (halen `backend` dizinindeyken):

Windows (PowerShell):

```powershell
mvn clean package -DskipTests
./script/bin/start-backend.ps1
```

Linux / macOS / WSL2 (bash):

```bash
mvn clean package -DskipTests
./script/bin/start-backend.sh
```

- Arka uç varsayılan olarak yerel `127.0.0.1:5432/smartdock` (kullanıcı `postgres`, parola `postgres`) ve `127.0.0.1:6379/0` (parolasız) adreslerine bağlanır. Veritabanı veya Redis bağlantınız farklıysa başlatma komutunun sonuna Spring parametreleri ekleyerek üzerine yazın:

Linux / macOS / WSL2 (bash):

```bash
./script/bin/start-backend.sh \
  --spring.datasource.dynamic.datasource.master.password='veritabani-parolaniz' \
  --spring.data.redis.password='redis-parolaniz'
```

Windows (PowerShell, tek satırda çalıştırın):

```powershell
./script/bin/start-backend.ps1 `
  --spring.datasource.dynamic.datasource.master.password='veritabani-parolaniz' `
  --spring.data.redis.password='redis-parolaniz'
```

Uzak Redis için ayrıca adres, port ve veritabanı numarasını ekleyin (örneğin veritabanı 0):

```bash
./script/bin/start-backend.sh \
  --spring.data.redis.host=192.0.2.10 \
  --spring.data.redis.port=6379 \
  --spring.data.redis.database=0 \
  --spring.data.redis.password='redis-parolaniz'
```

Veritabanı yerel makinede değilse başlatma komutuna ihtiyaca göre aşağıdaki iki parametreyi de ekleyin:

```bash
--spring.datasource.dynamic.datasource.master.url=jdbc:postgresql://192.0.2.10:5432/smartdock
--spring.datasource.dynamic.datasource.master.username=postgres
```

- Günlüklerde `Started DromaraApplication` ifadesi göründüğünde başlatma başarılıdır; bu terminali kapatmadan çalışır durumda bırakın.

**4. Adım: Başka bir terminal açıp ön ucu başlatın**: Depo kök dizinine geçin (az önce `backend` içindeyseniz önce `cd ..` çalıştırın) ve şunu yürütün:

```bash
cd frontend
npm install
npm run dev
```

`http://localhost:5188` adresini açın: yeni veritabanı `/bootstrap` ekranına girer; 2. adımda ekrana yazdırılan ilk başlatma parolasıyla ilk sorumlu hesabını oluşturun ve parolasını değiştirin.

### İlk Girişten Sonra (Her İki Yöntemde Aynı)

1. **Gerekli iş modüllerini açın**: Yeni kurulumda beş iş modülünün (Profilleme / Faturalandırma / Risk Kontrolü / Görevler / Dosya Güvenliği) tamamı varsayılan olarak kapalıdır; Kurumsal Yönetim Paneli içinde "Platform Operasyonları → İş Modülleri" sayfasından kullanacaklarınızı açın. "Bekleyen işlerim neler?" sorusunu denemek için "Görevler", veri analizini görmek için "Profilleme" açılmalıdır.
2. **Model API anahtarını girin**: Kurumsal Yönetim Paneli içinde "Platform Operasyonları → AI Modelleri ve Anahtarlar" bölümünden kendi sağlayıcı API anahtarınızı girin, ardından "Ajan Çalışma Alanı"na dönün.
3. **İhtiyaca göre MinIO yapılandırın** (Docker yöntemi): Ekler ve avatarlar için MinIO kullanılacaksa [Dağıtım Kılavuzu](docs/deploy.tr.md) içindeki "İlk Başlatma Sonrası Tek Seferlik Yapılandırma" adımlarına göre `sys_oss_config` ayarını ve kova politikasını güncelleyin.
4. **İsteğe bağlı demo verisi**: Veritabanı başlatılırken ek olarak `05_demo_data.optional.sql` çalıştırıldıysa doğrudan `admin` / `user001`~`user003` (parola `admin123`) ile giriş yapıp bir demo görevi görebilirsiniz; çalıştırılmadıysa yukarıdaki `/bootstrap` akışıyla kendi hesabınızı oluşturun.

### Zorunlu Yapılandırma Hızlı Başvuru Özeti

- `smartdock.encrypt.ai-config-key` / `SMARTDOCK_AI_CONFIG_KEY` ile `smartdock.encrypt.mcp-headers-key` / `SMARTDOCK_MCP_HEADERS_KEY`: iki zorunlu şifreleme anahtarıdır (her biri 16/24/32 görünür ASCII karakter; boşluk, Çince karakter veya tam genişlikli sembol içeremez ve birbirinden farklı olmalıdır); veritabanında saklanan model sağlayıcı API anahtarlarını ve MCP istek başlığı belirteçlerini şifrelemek için kullanılır. `smartdock.encrypt.kb-credential-key` / `SMARTDOCK_KB_CREDENTIAL_KEY` üçüncü anahtardır: harici bilgi tabanı API anahtarlarını korur, harici bilgi tabanı yapılandırılırken zorunludur ve diğer iki anahtardan farklı olmalıdır; etkinleştirilmiş bilgi tabanı bağlantısı varken eksikse sistem başlamayı reddeder, etkin bağlantı yokken sistem başlar ancak harici bilgi tabanı bağlantısı kaydedilmesi reddedilir. Docker yönteminde `deploy/.env` içine elle yazılır; yerel kurulumda `init-backend-config` üçünü de otomatik üretir.
- `smartdock.bootstrap.token` / `SMARTDOCK_BOOTSTRAP_TOKEN`: yeni ve boş veritabanı için ilk başlatma parolasıdır (en az 16 karakter), yalnızca `/bootstrap` ilk kez açıldığında sorumlu hesabı oluşturmak için kullanılır; verisi olan mevcut veritabanlarında gerekmez.
- Docker yöntemindeki `SMARTDOCK_CONVERTER_TOKEN`, belge dönüştürme işçisi (worker) ile arka uç arasındaki dahili belirteçtir; belge dönüştürme açılmasa bile doldurulmalıdır, aksi halde Compose ayrıştırma aşamasında eksik değişken hatası verir.
- Gerçek gizli anahtarları yalnızca yerel makinedeki veya güvenilir sunucudaki gitignore kapsamındaki `.env` ya da `backend/config/smartdock.yml` dosyalarında tutun; depoya göndermeyin, sohbetlere veya açık belgelere yazmayın. Verisi olan mevcut veritabanlarında eski şifreleme anahtarlarını kullanmaya devam edin, yeniden rastgele üretmeyin; anahtar değiştirme adımları için bkz. [Dağıtım Kılavuzu](docs/deploy.tr.md).

## Mimari ve Temel Akışlar

Bu bölümde 4 resmi genel bakış şeması yer alır (sistem mimarisi, yetenek panoraması, istek zinciri, proje yapısı; tam boy görmek için tıklayın); yakınlaştırılabilir diğer özel şemalar [Mimari Atlası](docs/diagrams.tr.html) içindedir.

<p align="center">
  <a href="docs/images/architecture-system.png"><img src="docs/images/architecture-system.png" width="100%" alt="SmartDock sistem mimarisi: tarayıcılar Web ön uç düğümü üzerinden ruoyi-admin bileşim köküne ulaşır; AI asistan motoru, kullanıcı profilleme motoru, yerleşik görev demosu ve platform temeli aynı süreçte çalışır; sağda PostgreSQL, Redis, MinIO, model sağlayıcıları, üçüncü taraf MCP ve isteğe bağlı Docker bileşenleri yer alır; altta portlar, bağlantı türleri ve bileşen açıklamaları bulunur"></a>
  <br><sub>Sistem Mimarisi (tam boy görmek için tıklayın): Tarayıcı → Web Ön Ucu → Arka Uç Bileşim Kökü (AI Asistan Motoru / Kullanıcı Profilleme Motoru / Dahili Demo / Platform Temeli) → Veri ve Dış Servisler; portlar, bağlantı türleri ve bileşen açıklamalarını içerir.</sub>
</p>

İki motor aynı süreçte çalışır ve birbirine bağımlı değildir: iş sistemleri olay protokolü üzerinden profilleme motorunu besler, araç SPI'ı üzerinden iş yeteneklerini asistan motoruna bağlar; platform temeli ise çoklu kiracı (multi-tenancy), yetkilendirme, faturalandırma, denetim, dosya güvenliği ve zamanlama sağlar. Temel akışlar:

- **Bir isteğin yaşam döngüsü**: Giriş → Model dekoratör zinciri → ReAct araç döngüsü → Araç yürütme / onay kartı → AGUI/SSE akışlı çıktı; model dekoratör zinciri ve yetki geçitleri aynı istek boyunca devrededir.
- **Yazma işlemi onayı**: Salt okunur araçlar doğrudan yürütülür; varsayılan "Önce Sor" modunda yazma araçları onay kartında durur, yalnızca izin verildiğinde çalışır, iptalde taslağı korur ve uçtan uca denetim kaydı tutar.
- **Sandbox yürütme (varsayılan kapalı)**: Betikler tek kullanımlık konteynerlerde çalışır; açılmadan önce üç adımlı kontrolden geçer ve yalnızca süper yönetici tarafından etkinleştirilebilir. Yerel Docker rotasında ağ kesintisi, salt okunur kök dizin, root olmayan kullanıcı, kaldırılmış yetenekler ve yetki yükseltme engeli bulunur; OpenSandbox servis rotasında root olmayan kullanıcı, sıfırlanmış sistem yetkileri + kaynak kotaları uygulanır, **ağ kesintisi ve salt okunur kök dizin yoktur**; farklar için [Sandbox Belgeleri](docs/sandbox.tr.md) esas alınmalıdır.

<p align="center">
  <a href="docs/images/capability-map.png"><img src="docs/images/capability-map.png" width="100%" alt="SmartDock yetenek panoraması ve teknoloji ekosistemi: solda etkileşim kanalları, protokoller ve dağıtım kipleri; ortada çift motorlu çalışma zamanı (AI asistan etkileşimi, altı katmanlı model zinciri, beceriler, bellek, dosyalar ve araç ekosistemi ile profilleme olayları, kimlik, puanlama, segmentasyon, inceleme ve davranış analizi), platform temeli ve yerleşik demo; sağda model sağlayıcıları, araç eklentileri ve isteğe bağlı Docker yetenekleri; altta veri depolama, güvenlik yönetişimi ve entegrasyon yolları"></a>
  <br><sub>Yetenek Panoraması ve Teknoloji Ekosistemi (tam boy görmek için tıklayın): Çift motorlu katmanlı yetenekler, platform temeli, veri depolama ve güvenlik sınırları ile model / araç / eklenti pazarı gibi değiştirilebilir ekosistemler.</sub>
</p>

<p align="center">
  <a href="docs/images/request-flow.png"><img src="docs/images/request-flow.png" width="100%" alt="SmartDock ajan istek zinciri: ön uç girdisi birleşik istek katmanı ve aguiClient üzerinden POST /agui/run/{agentId} isteği gönderir; arka uç kimlik doğrulama, AGUI protokol orkestrasyonu ve AssistantAgentFactory kurulumunu tamamlar; ReAct döngüsünde altı katmanlı model dekoratör zinciri dıştan içe Billing, PII, Memory, Date, Skill, Thinking sırasıyla uygulanır; salt okunur araçlar doğrudan çalışır, yazma işlemleri üç katmanlı geçitten sonra onay kartında durur; sonuçlar AGUI olayları ve SSE ile ön uca döner ve oturum durumu, denetim, faturalandırma defteri ile oturum çalışma alanına kaydedilir"></a>
  <br><sub>Ajan İstek Zinciri (tam boy görmek için tıklayın): Girdi → Kimlik doğrulama ve Ajan kurulumu → Altı katmanlı model dekoratörü → ReAct araç döngüsü ve yazma onay kartı → AGUI/SSE yanıt akışı, kalıcılık ve faturalandırma.</sub>
</p>

<p align="center">
  <a href="docs/images/project-tree.png"><img src="docs/images/project-tree.png" width="100%" alt="SmartDock proje yapısı: backend altında ruoyi-admin bileşim kökü, ruoyi-modules iş modülleri (mission, profile-engine, assistant, assistant-spi, ai-billing, file-security, system vb.), ruoyi-common ve eklentiler; frontend bir Vue 3 tek sayfa uygulamasıdır; ayrıca deploy, docs, tools, scripts ve .workshop dizinleri yer alır"></a>
  <br><sub>Proje Yapısı (tam boy görmek için tıklayın): Arka uç çok modüllü Maven yapısı, ön uç Vue 3 tek sayfa uygulaması (SPA), dağıtım ve belge dizinleri; modül bağımlılıkları tek yönlüdür, modüller arası iş birliği port arayüzleri ve admin bileşim kökü üzerinden yürür.</sub>
</p>

Daha fazla bilgi: [Mimari Tasarım](docs/architecture.tr.md) | [Yakınlaştırılabilir Mimari Atlası](docs/diagrams.tr.html) | [Arka Uç Mimarisi Ayrıntıları](docs/backend-architecture.tr.md) | [Ön Uç Mimarisi Ayrıntıları](docs/frontend-architecture.tr.md).

## Kendi İş Sisteminizi Entegre Etme

- **Ajan araçları**: `BizToolProvider` arayüzünü (`namespace()` / `tools()` / `execute()`) gerçekleyip bir Spring Bean olarak kaydedin; okuma/yazma işaretleri, yetki eşikleri, denetim, faturalandırma ve onay kartları motor tarafından yönetilir. Örnekler ve tam alan listesi için bkz. [Ajan Motoru](docs/agent-engine.tr.md).
- **Kullanıcı profilleme olayları**: İş aksiyonlarından `ProfileEventPublisher` üzerinden olay gönderin (olay kodu, kiracı bağlamı ve sayısal veri tipi olmak üzere üç kırmızı çizgiye uyarak), ardından Profilleme Stüdyosu'nda boyutları tanımlayıp yeniden hesaplatın; 10 dakikalık entegrasyon rehberi için bkz. [İş Entegrasyon Kılavuzu](docs/profile-integration.tr.md).
- **Platform kipleri**: Tek bir kurulum paketi beş iş modülünü (Profilleme / Faturalandırma / Risk Kontrolü / Görevler / Dosya Güvenliği) barındırır ve yeni kurulumda hepsi kapalıdır; Solo / Shared / Org olmak üzere üç dağıtım kipi yalnızca gösterilen arayüz girişlerini belirler, kod değişikliği veya veri taşıma gerektirmez.

## Kullanım Sınırları ve Açık Beyan

- **Bu proje, kurulduğu anda kullanıma hazır ticari bir SaaS ürünü değil, çalıştırılabilir açık kaynaklı bir referans gerçeklemedir**: Canlı ortama geçmeden önce kendi model API anahtarlarınızı bağlamanız, varsayılan parolaları değiştirmeniz ve kurumunuzun güvenlik ile uyumluluk değerlendirmelerini tamamlamanız gerekir; bu depo herhangi bir uyumluluk sertifikası veya hukuki görüş teşkil etmez.
- **Sandbox varsayılan olarak kapalıdır**: Etkinleştirildiğinde betikler tek kullanımlık kapsayıcılarda çalıştırılır; yalnızca süper yönetici, üç adımlı kontrolün tamamı geçildikten sonra bu özelliği açabilir. İki yol farklı düzeyde yalıtım sağlar: yerel Docker; ağ erişiminin kapatılması, salt okunur kök dosya sistemi, root dışı çalışma, yeteneklerin kaldırılması ve yetki yükseltmenin engellenmesi kısıtlamalarını uygular; OpenSandbox servis yolu ise root dışı çalışma, sıfırlanmış sistem izinleri + 1 CPU / 512 MiB / 4096 süreç sınırı uygular ancak ağ kesme ve salt okunur kök dosya sistemi içermez; ikisi de güçlü yalıtım sağlamaz. Esas kaynak olarak [Sandbox Dokümantasyonu](docs/sandbox.tr.md) ve sayfadaki "Sıkılaştırma Kontrol Listesi" dikkate alınmalıdır.
- **Üretim temel yapısında önceden tanımlı hiçbir hesap yoktur**: Yeni bir veritabanında ilk sorumluyu oluşturmak için `/bootstrap` + `SMARTDOCK_BOOTSTRAP_TOKEN` kullanılır. Demo hesapları yalnızca `05_demo_data.optional.sql` elle yüklendiğinde oluşur; demo verileri sentetiktir, gerçek iş sonuçları değildir.
- **Yapay zekâ yalnızca taslak hazırlama ve öneri sunmadan sorumludur**: Varsayılan "Önce Sor" kademesinde yazma işlemleri onay kartından geçer, diğer çalışma modları ise ilgili kademeye göre geçiş izni verir; model çıktılarının doğruluğu garanti edilmez, kritik çıkarımlar için kanıt ve denetim izi saklanmalıdır.
- **Gerçek şifreleme anahtarları depoya girmez**: Yalnızca ortam değişkenlerinde veya gitignore kapsamındaki haricî YAML dosyalarında (örneğin `backend/config/smartdock.yml`) tutulur; izlenen kaynak koduna, yapılandırmalara veya SQL dosyalarına yazılmaz; anahtar yenileme sonrasında sağlayıcı yönetim panelinden ilgili API Key veya belirteçlerin de eşzamanlı olarak değiştirilmesi gerekir.
- **Yapılmayanlar**: Çoklu ajanlar arası otonom müzakere orkestrasyonu yapılmaz; iş mantığı platformun içine taşınmaz; gerçek kullanıcı sayıları, performans rakamları veya sıralamalar içermez.

## Teknoloji Yığını ve Modüller

| Kategori | Bileşenler |
|------|------|
| Arka Uç | Java 21, Spring Boot 3.5.14, Spring AI 1.1.5, AgentScope 2.1.0-beta2 (resmî BOM) |
| Çatılar | Sa-Token, MyBatis-Plus, Redisson, Hutool, SnailJob |
| Ön Uç | Vue 3.5, TypeScript, Element Plus, Vite, Pinia, ECharts |
| Veri | PostgreSQL 17, Redis 8, MinIO (isteğe bağlı) |
| Temel | RuoYi-Vue-Plus 5.6.1 (MIT) |

Çekirdek modüller: `ruoyi-admin` (başlatma toplayıcısı), `ruoyi-assistant` (ajan çalışma zamanı), `ruoyi-assistant-spi` (araç SPI sözleşmesi), `ruoyi-ai-billing` (faturalandırma), `ruoyi-profile-engine` (profil motoru), `ruoyi-mission` (yerleşik görev demosu), `ruoyi-system` / `ruoyi-file-security` / `ruoyi-risk` / `ruoyi-job` (platform altyapısı).

## Dokümantasyon Dizini

- [Mevcut Sürüm Genel Bakışı (12 Mimari ve Akış Diyagramı İçerir)](docs/project-summary.tr.html)
- [Mimari Tasarım](docs/architecture.tr.md) | [Mimari Atlası](docs/diagrams.tr.html) | [Tasarım Ödünleşimleri](docs/design-decisions.tr.md) | [Yol Haritası](docs/roadmap.tr.md)
- [Ajan Motoru](docs/agent-engine.tr.md) | [Kullanıcı Profili Motoru](docs/profile-engine.tr.md) | [İş Sistemi Entegrasyon Kılavuzu](docs/profile-integration.tr.md)
- [Dağıtım Kılavuzu](docs/deploy.tr.md) | [Çalışma Ortamı ve Sandbox](docs/sandbox.tr.md) | [Kullanım Kılavuzu](docs/usage.tr.md)
- [Arka Uç Mimarisi Detayları](docs/backend-architecture.tr.md) | [Ön Uç Mimarisi Detayları](docs/frontend-architecture.tr.md) | [Arka Uç Geliştirme El Kitabı](docs/backend-dev-manual.tr.html) | [Ön Uç Geliştirme El Kitabı](docs/frontend-dev-manual.tr.html)
- [Temel SQL Açıklamaları](backend/script/sql/baseline/README.tr.md) | [Ön Uç Geliştirme Açıklamaları](frontend/README.tr.md) | [NOTICE](NOTICE)

## Planlanan: Depolama esnekliği

> **Durum: planlandı, henüz uygulanmadı.** Aşağıdakiler tasarım taslağında tanımlanan hedeflerdir; mevcut sürüm nesne depolama için MinIO kullanmaya devam eder. Ayrıntılar: [Depolama geçişi taslağı (v_sketch)](docs/storage-migration/v_sketch.md).

- **Satıcıdan bağımsız S3 depolama portu:** tek bir S3 uyumlu port üzerinden seçilebilir arka uçlar: SeaweedFS (varsayılan), RustFS, Garage, Ceph RGW, MinIO çatalları (Silo) / MinIO ELS ve AWS S3. Geçiş süresince mevcut MinIO çalışmaya devam eder.
- **Yetenek matrisi:** her arka ucun desteklediği özellikler (Object Lock, sürümleme, presign, multipart, bildirimler, bucket politikası) bir matriste tutulur; desteklenmeyen özellikler sorunsuz şekilde düşürülür (graceful degradation) ve başlangıçta uyarı olarak günlüğe yazılır.
- **Bucket / amaç başına depolama profilleri:** farklı bucket'lar aynı anda farklı arka uçlarda barınabilir.
- **Bucket başına geçici geçiş portu:** çift yazma (dual-write), okuma sırasında kaynağa geri dönüş (read-through fallback), geri doldurma (backfill), doğrulanmış geçiş (cutover) ve tek ayarla geri alma (rollback).
- **Adres bağımsızlığı:** nesneler veritabanında tam URL yerine profil + anahtar ile adreslenir.
- **Test planı:** her PR'da SeaweedFS'e karşı sözleşme testi, gecelik olarak tüm arka uçları kapsayan matris.

## Lisans

Apache License 2.0; ayrıntılar için bkz. [LICENSE](LICENSE). Temel çatı [RuoYi-Vue-Plus](https://gitee.com/dromara/RuoYi-Vue-Plus) 5.6.1 (MIT) projesinden alınmıştır; yapay zekâ çalışma zamanı [AgentScope (Java)](https://github.com/agentscope-ai/agentscope-java) 2.1.0-beta2 (resmî `io.agentscope` koordinatları), model erişimi ise [Spring AI](https://spring.io/projects/spring-ai) 1.1.5 tabanlıdır.

<p align="center">
  <sub>SmartDock · Yapay Zekâ Asistanlarını İş Sistemlerinize Bağlayın</sub>
</p>
