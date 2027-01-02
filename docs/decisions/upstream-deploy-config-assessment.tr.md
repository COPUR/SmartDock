[中文](upstream-deploy-config-assessment.md) | [English](upstream-deploy-config-assessment.en.md) | **Türkçe**

# Üst Akış Dağıtım ve Yapılandırma Değişiklikleri Değerlendirmesi: Demo Kipi, Yönetim Konsolu URL'leri ve Çok Hatlı Geliştirme Portları (`SMD-57`)

- **İzlenebilirlik**: `SMD-57` / `UC-SMD-BACKLOG` / `SMD-FS-BACKLOG` / `SMD-F-57`
- **Üst Akış Referansları**:
  - Demo kipi (üst akış PR `!56`, `4acef5eb` / `ac8a8dea`): sistem ayarları üzerinden anlık `demo.enabled` anahtarı ve özel `demo` hesabı korumaları;
  - Ön uç izleme ve zamanlayıcı konsolu varsayılanlarının temizlenmesi (üst akış 2026-12-29 düzeltme paketi, `23419979`): `VITE_APP_MONITOR_ADMIN` ve `VITE_APP_SNAILJOB_ADMIN` varsayılan değerlerinin boşaltılması;
  - Çok hatlı paralel yerel geliştirme portları ve vekil değişkenleri (üst akış PR `#7` `e678b914` ve PR `#9` `4712cf3e`): `VITE_APP_PORT`, `VITE_API_PROXY_TARGET` ve `SMARTDOCK_SERVER_PORT`.
- **Yürütme Sınırı**: Bu kart yalnızca yapılandırma doğrulaması, mimari karar kaydı, üç dilli belge güncellemesi ve CI kapısı doğrulaması yapar; **hiçbir canlı dağıtım veya servis yeniden başlatma işlemi çalıştırmaz**.
- **Otomatik Doğrulama ve CI Kapısı**: `scripts/check_smd57_deploy_config.py` (`scripts/ci_gate.py` içerisine bağlanmıştır)

---

## 1. Senkronizasyon Sonrası Çatal (Fork) Compose, Dockerfile ve `deploy/.env.example` Doğrulaması

Üst akış senkronizasyonunun ardından çataldaki tüm konteyner ve dağıtım dosyaları denetlenmiş, çatala özgü veri tabanı ve tedarik zinciri sıkılaştırmalarının eksiksiz korunduğu doğrulanmıştır:

| Dosya | Doğrulanan Çatal Ayarları | Sonuç |
|---|---|---|
| `deploy/docker-compose.yml` | `postgres:18-alpine@sha256:...` (`/var/lib/postgresql` bağlama noktası, `05_demo_data.optional.sql` otomatik `initdb` dışında), `redis:8-alpine@sha256:...` (AOF açık ve `--requirepass` zorunlu), `pgsty/minio@sha256:...` (`9000`/`9001` yalnızca `127.0.0.1` üzerinde), `SPRING_BOOT_ADMIN_CLIENT_ENABLED="false"`, zorunlu `SMARTDOCK_AI_CONFIG_KEY` / `SMARTDOCK_MCP_HEADERS_KEY` / `SMARTDOCK_KB_CREDENTIAL_KEY` / `SMARTDOCK_JWT_SECRET`, `SMARTDOCK_STORAGE_WRITE_FREEZE` yazma dondurma kilidi, `read_only: true` + `cap_drop: ALL` ve isteğe bağlı `tools` / `conversion` profilleri. | **Eksiksiz Korundu** |
| `deploy/backend/Dockerfile`, `deploy/frontend/Dockerfile`, `deploy/converter/Dockerfile`, `deploy/tools/Dockerfile` | Tüm temel imajlar değişmez `@sha256:<64-hex>` özetiyle sabitlenmiştir (`bellsoft/liberica-openjdk-rocky:21.0.8-cds`, `nginx:1.27-alpine`, `python:3.12-slim`); arka uç `-Duser.timezone=GMT+8`, UTF-8, `exec` PID 1 ve `INSTALL_DOCKER_CLI=false` desteğini korur. | **Eksiksiz Korundu** (`check_container_digests.py` yeşil) |
| `deploy/.env.example` | Varsayılan zayıf parola ve gömülü gizli anahtar içermez; `MINIO_IMAGE` `@sha256`, `SMARTDOCK_STORAGE_WRITE_FREEZE=false`, üç ayrı şifreleme anahtarı, `SMARTDOCK_JWT_SECRET`, `SMARTDOCK_BOOTSTRAP_TOKEN`, `SMARTDOCK_CONVERTER_TOKEN` ve OpenSandbox `SMARTDOCK_RUNTIME_SANDBOX_*` değişkenlerini barındırır. | **Eksiksiz Korundu** |

---

## 2. Karar: `VITE_APP_MONITOR_ADMIN` ve `VITE_APP_SNAILJOB_ADMIN` Varsayılanlarının Boş Tutulması ve Ortam Bazlı Yapılandırma

- **Karar**: **`frontend/.env.development` ve `frontend/.env.production` dosyalarında `VITE_APP_MONITOR_ADMIN = ''` ve `VITE_APP_SNAILJOB_ADMIN = ''` değerleri varsayılan olarak boş (`''`) bırakılmalıdır.**
- **Gerekçe**:
  1. Standart `deploy/docker-compose.yml` yığını bağımsız bir Spring Boot Admin veya SnailJob sunucu konteyneri başlatmaz, arka uçta `SPRING_BOOT_ADMIN_CLIENT_ENABLED: "false"` ayarlıdır ve `deploy/frontend/nginx.conf` güvenlik sıkılaştırması gereği dış izleme konsolu rotalarını vekillemez.
  2. Varsayılan URL dolu bırakıldığında, bu harici servislerin kurulmadığı ortamlarda "Çalışma İzleme → Uygulama İzleme / Görev Zamanlama Merkezi" sayfaları bozuk `403` veya bağlantı hatası veren `<iframe>` pencereleri açmaktaydı. Boş bırakıldığında `toExternalHttpUrl(...)` boş dizge döndürür ve arayüz temiz bir `<el-empty>` ("bu dağıtıma bağlı değil") bilgilendirme durumu gösterir.
- **Ortam Bazında Yapılandırma Yöntemi** (`import.meta.env.VITE_*` değişkenleri Vite derleme aşamasında statik olarak gömülür):
  - **Yerel geliştirme**: gitignore kapsamındaki `frontend/.env.development.local` dosyasında `VITE_APP_MONITOR_ADMIN='http://127.0.0.1:<port>'` veya `VITE_APP_SNAILJOB_ADMIN='http://127.0.0.1:<port>'` tanımlayın (veya Vite başlatılırken kabuk ortam değişkeni olarak verin).
  - **Test / Üretim dağıtımı**: Yalnızca kimlik doğrulamalı HTTPS arkasında çalışan harici bir Spring Boot Admin veya SnailJob konsolu gerçekten kurulduğunda, `npm run build:prod` çalıştırmadan **önce** derleme ortam değişkeni veya gitignore kapsamındaki `frontend/.env.production.local` üzerinden tam `https://...` adresini enjekte edin ve ardından `smartdock-frontend` imajını yeniden oluşturun. Kimlik doğrulamasız yönetim konsollarını asla genel ağa açmayın.

---

## 3. Demo Kipi (`PR !56`) Davranışı ve Türkçe Dokümantasyon ile Etkileşimi

- **Çift Katmanlı Anahtar (Varsayılan Kapalı / Fail-Closed)**:
  - `sys_config` tablosundaki `demo.enabled` anahtarı (`20261225_demo_mode.sql` ile varsayılan `'false'` olarak eklenir) önceliklidir; süper yönetici **Sistem → Sistem Ayarları** ekranından anahtarı değiştirdiğinde arka ucu yeniden başlatmaya gerek kalmadan anında devreye girer. Parametre yoksa `application.yml` içindeki `smartdock.demo.enabled` (`DEMO_MODE`, varsayılan `false`) değerine geri döner.
  - Kapalıyken giriş sayfasında demo şeridi gösterilmez ve `POST /auth/demo-login` tüm istekleri reddeder.
- **Özel Demo Hesabı Korumaları**:
  - Bir oturum yalnızca dört koşul birlikte sağlandığında demo hesabı sayılır: varsayılan kiracı `000000`, `smartdock.demo.username` (`DEMO_USERNAME`, varsayılan `demo`) kullanıcı adı, `demo_member` rolü ve süper yönetici olmama (anahtar kapatılsa bile açık olan `demo` oturumlarında kısıtlamalar sürer).
  - **5 self-servis değişiklik kilidi**: parola, profil bilgisi, e-posta, üçüncü taraf hesap bağlama ve parola sıfırlama uçları `demo` hesabı için kilitlidir (yönetici Kullanıcı Yönetimi ekranından zorunlu parola değiştirme kilidine takılmadan sıfırlama yapabilir).
  - **Daraltılmış menü, özel kota ve günlük sıfırlama**: yönetim paneli yalnızca Profilleme ve Analiz, Görev Merkezi ve AI Asistanı menülerini gösterir; günlük `30` konuşma turu + `10` web araması kotası uygular; her gün `04:00`'te yalnızca `demo` hesabına ait verileri otomatik sıfırlar.
- **Türkçe Dokümantasyondaki (`README.md`, `docs/deploy.tr.md`, `deploy/README.tr.md`) `05_demo_data.optional.sql` ile Farkı**:
  - Türkçe ön uç dil paketi (`frontend/src/lang/tr_TR.ts` içindeki `demoEnter`, `demoLogging`, `demoTag`, `demoHint` ve `auth.tr_TR.ts` içindeki `demoNote`) tam olarak yerelleştirilmiştir (`Demo · Kayıt gerekmez ｜ Demoya gir →`).
  - **İki mekanizma birbirinden ayrıdır**: Türkçe belgelerde geçen `05_demo_data.optional.sql` (`admin` ve `user001`–`user003`, parola `admin123`) yalnızca **çevrimdışı yerel geliştirme** için elle yüklenen örnek veridir ve üretim ortamında kesinlikle çalıştırılmamalıdır. Herkese açık veya paylaşımlı tanıtım kurulumlarında `05_demo_data.optional.sql` yüklenmemeli, bunun yerine parolasız tek tıkla giriş ve rastgele BCrypt özeti kullanan **Demo Kipi (`demo.enabled`)** açılmalıdır.

---

## 4. Çok Hatlı Paralel Yerel Geliştirme Portları ve Vekil Değişkenleri (`PR #7` ve `#9`)

Tekil geliştirme ve kabul doğrulaması varsayılan portları **ön uç `5188`** ve **arka uç `8090`** olarak sabit kalır. Aynı makinede birden fazla çalışma ağacını (worktree) izlenen dosyalara dokunmadan paralel çalıştırmak için port çiftlerini (`5188–5197` / `8090–8099`) aşağıdaki ortam değişkenleriyle ayırın:

| Değişken | Okuyan Bileşen | Varsayılan | Paralel Çalıştırma Örneği (2. Hat) |
|---|---|---|---|
| `SMARTDOCK_SERVER_PORT` | `backend/script/bin/start-backend.sh` / `start-backend.ps1` (veya `--server.port`) | `8090` | `SMARTDOCK_SERVER_PORT=8091 ./script/bin/start-backend.sh` |
| `VITE_APP_PORT` | `frontend/vite.config.ts` (`process.env.VITE_APP_PORT`, `.env.development` değerini ezer) | `5188` | `VITE_APP_PORT=5189` (veya `npx vite --port 5189 --host --strictPort`) |
| `VITE_API_PROXY_TARGET` | `frontend/vite.config.ts` (`/dev-api` HTTP + WS/SSE vekil hedefi) | `http://localhost:8090` | `VITE_API_PROXY_TARGET=http://localhost:8091` |
