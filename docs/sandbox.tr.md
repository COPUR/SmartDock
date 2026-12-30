[中文](sandbox.md) | [English](sandbox.en.md) | **Türkçe**

# Çalışma Ortamı (Sandbox): Asistanın Güvenle Betik Çalıştırmasını Sağlama

> Bu kılavuz, **Windows 10/11 (Docker Desktop + native arka uç)** ve **Linux sunucuları (Docker Compose)** için "Betik Çalıştırma" yeteneğinin kurulumunu ve kullanımını kapsar.
> Tüm sistemin kurulumu için bkz. [deploy.md](deploy.tr.md); Çalışma Alanının nasıl kullanılacağı için bkz. [usage.md](usage.tr.md).

## 0. Nedir?

<p>
  <a href="https://github.com/opensandbox-group/OpenSandbox" target="_blank" rel="noopener"><img src="images/opensandbox-logo.svg" width="24" height="24" alt="OpenSandbox logo"></a>
  <sub>OpenSandbox servis yolu, açık kaynaklı <a href="https://github.com/opensandbox-group/OpenSandbox">OpenSandbox</a> projesini kullanır (Apache-2.0, resmi site: <a href="https://open-sandbox.ai">open-sandbox.ai</a>).</sub>
</p>

Çalışma ortamının izolasyon yetenekleri farklı iki yolu vardır; önce bunları ayırt edelim:

- **OpenSandbox servis yolu** (bu belgede §1–§4 arasında anlatılan yol): Arka uç, ana makinenin Docker'ına doğrudan dokunmaz; görevleri ayrı bir **OpenSandbox servisine** devreder. Bu servis her istek için tek kullanımlık bir "sandbox odası" (araç imajı) başlatır, komutu çalıştırır, çıktıyı geri akıtır ve ardından odayı kaldırır.
- **Yerel Docker yolu** (sandbox servisi yapılandırılmadığında arka ucun doğrudan `docker` komutunu çalıştırması): Ağ kesme, salt okunur kök dizin ve 128 işlem sınırı mevcuttur; ancak arka ucun ana makinenin Docker'ına (docker komutu / kontrol kanalı) bağlanabilmesini gerektirir.

OpenSandbox servis yolunun sınırları:

- Tüm makinede ana makinenin `docker.sock` erişimini yalnızca OpenSandbox servisi elinde tutar; arka uç yalnızca HTTP gönderir.
- Sandbox odası varsayılanları: root olmayan kullanıcı (`65534`, imajdaki `USER` üzerinden), sistem yetkileri sıfırlanmış, 1 CPU / 512 MiB bellek, 4096 işlem sınırı.
- **OpenSandbox servis yolunun mevcut sürümünde ağ kesme ve salt okunur kök dizin olmak üzere iki koruma duvarı yoktur**: sayfadaki "Sıkılaştırma Listesi" bunları olduğu gibi ✗ olarak işaretler; Yerel Docker yolunda ise bu ikisi mevcuttur. Bunu tam izolasyon olarak görmeyin.
- Yerel Docker yolunun sıkılaştırma parametreleri `--network none --read-only --pids-limit 128 --memory 512m --cpus 1 --cap-drop ALL --security-opt no-new-privileges` (`RuntimeExecTool`) şeklindedir; OpenSandbox yolundaki eksikliklerin tüm sandbox'lar için geçerli olduğunu varsaymayın.
- Araç imajında Python 3.12, pandas / openpyxl / python-docx / python-pptx, LibreOffice, Çince yazı tipleri, pandoc, poppler, jq, git ve zip/unzip bulunur.

Aşağıda §1'den itibaren OpenSandbox servis yolu için iki kurulum biçimi anlatılmaktadır; önce birini seçin ve ikisini karıştırmayın:

| Biçim | Arka Uç Nerede | Uygun Olduğu Senaryo | İlgili Bölüm |
|---|---|---|---|
| Yerel Windows | Native 8090 | Yerel geliştirme ve hata ayıklama | §2 |
| Linux Sunucusu | Docker Compose konteyneri | Ekip / üretim kurulumu | §3 |

## 1. Her İki Biçim İçin Gereksinimler

- Docker Engine 24+ / Docker Compose **v2.24+** (override içindeki `!reset` için gereklidir; daha eski Compose sürümlerinde server'ı `docker run` ile ayrı olarak başlatın).
  Windows'ta Docker Desktop kullanın ve **Linux containers** (WSL2 arka ucu) modunda olduğundan emin olun.
- `8080` portu boş olmalıdır; yerel demo için ≥ 4 GB bellek ve ≥ 4 GB disk alanı önerilir (üç imajın toplamı yaklaşık 3 GB'tır).
- Sandbox'ın oturum dosyalarını okuyup yazacağı bir **ana makine dizini**. Bu belgedeki örnekler:
  - Windows: `E:\smartdock-sandbox`
  - Linux: `/srv/smartdock/assistant-workspace`
- Rastgele bir gizli anahtar:

  ```bash
  openssl rand -hex 16
  ```

  Bu anahtar hem server tarafındaki `api_key` hem de arka uçtaki `SMARTDOCK_RUNTIME_SANDBOX_API_KEY` içine yazılır; iki taraf birebir aynı olmalıdır.

## 2. Windows 10/11: Docker Desktop + Native Arka Uç (2026-12-10 Yerel Test Doğrulamalı)

Bu kurulumun yapısı şöyledir: **arka uç native olarak 8090 portunda çalışır, OpenSandbox server Docker içinde çalışıp `0.0.0.0:8080` portunu yayınlar ve sandbox içindeki execd, `172.17.0.1:8080` üzerinden server'a geri bağlanır**.

### 2.1 Üç İmajı Hazırlama

```bash
docker pull opensandbox/server:release-1.1.0
docker pull sandbox-registry.cn-zhangjiakou.cr.aliyuncs.com/opensandbox/execd:release-1.3.0
```

Araç imajı `smartdock-tools:1.0` **yerel olarak derlenir**, bir kayıt defterinde (registry) bulunmaz. İki yoldan birini seçin:

**A. Bu imaja zaten sahip olan bir makineden taşıma (bu belgede doğrulanan yol; imaj ID'si değişmez)**

Kaynak makinede:

```bash
docker save smartdock-tools:1.0 | gzip -1 > smartdock-tools-1.0.tar.gz
```

Dosyayı yerel makineye kopyalayın, ardından:

```bash
docker load -i smartdock-tools-1.0.tar.gz
docker image inspect --format '{{.Id}}' smartdock-tools:1.0
```

Son komutun çıktısındaki `sha256:...` değerini not edin; daha sonra arka uç ortam değişkenlerine yazacaksınız.

> **Docker sürüm farkı (doğrulandı)**: Aynı imaj için Docker 20.10 (test makinesi) üzerinde `docker image inspect` komutu
> imaj yapılandırma digest'ini (`sha256:f9e980...`) gösterirken, Docker 29 (yerel Docker Desktop) üzerinde manifest digest'ini
> (`sha256:2d9b47...`) gösterir. **İki tarafın içeriği aynıdır ancak arka uca mutlaka "yerel makinedeki `docker image inspect` komutunun gerçek çıktısı" girilmelidir**;
> aksi takdirde server "Araç imajı sunucuda değil" hatası verir.

**B. Yerel makinede yeniden derleme (aynı Dockerfile, imaj ID'si farklı olur)**

```bash
cd deploy
docker compose --profile tools build tools
docker image inspect --format '{{.Id}}' smartdock-tools:1.0
```

Derleme işlemi apt / pip depolarına erişim gerektirir; resmi kaynaklara bağlanamayan makinelerde `.env` içinde `TOOLS_APT_MIRROR` / `TOOLS_PIP_INDEX_URL` / `TOOLS_BASE_IMAGE` ayarlarını yapın.

### 2.2 Yerel Yapılandırmayı Oluşturma

```bash
cd deploy
cp opensandbox/config.toml.example opensandbox/config.toml
```

`opensandbox/config.toml` içinde dört yeri değiştirin:

```toml
[server]
host = "0.0.0.0"
port = 8080
api_key = "<yukarida-uretilen-rastgele-anahtar>"
max_sandbox_timeout_seconds = 14400
# Windows üzerindeki yerel arka uç, sunucunun ana makine portuna 127.0.0.1 üzerinden erişir;
# bu satır ayarlanmazsa sunucu 172.17.0.1 adresini bildirir ve Windows ana makinesi buna ulaşamaz.
eip = "127.0.0.1"

[runtime]
type = "docker"
execd_image = "sandbox-registry.cn-zhangjiakou.cr.aliyuncs.com/opensandbox/execd:release-1.3.0"

[docker]
network_mode = "bridge"
# Sandbox içindeki execd'nin sunucuya geri bağlanması için kullanılır;
# `docker network inspect bridge` çıktısındaki Gateway değerini kullanın (Docker Desktop varsayılanı 172.17.0.1).
host_ip = "172.17.0.1"

[storage]
# TOML içinde ters eğik çizgileri çift yazın; ayrıştırılan yol E:\smartdock-sandbox olur
allowed_host_paths = ["E:\\smartdock-sandbox"]
```

Ana makine dizinini oluşturun:

```powershell
New-Item -ItemType Directory -Force E:\smartdock-sandbox
```

> `config.toml` içinde gizli anahtar bulunur ve `deploy/.gitignore` tarafından zaten yoksayılmıştır; depoya işlemeyin (commit etmeyin).

### 2.3 Server'ı Başlatma

```bash
cd deploy
docker compose --profile tools -f docker-compose.yml -f docker-compose.local-sandbox.yml up -d opensandbox
```

Bu override, depodaki `opensandbox` servisini `tools_net` ağından varsayılan bridge ağına alır ve `0.0.0.0:8080` portunu yayınlar.
Depodaki asıl compose dosyasında `opensandbox`, `internal` ağındadır ve port yayınlamaz; arka uç ona `opensandbox:8080` üzerinden
bağlanabilir ancak server'ın arka uca bildirdiği sandbox uç noktası (endpoint) `host_ip:port` şeklindedir ve bu port ana makineye yayınlanmadığından
üç adımlı sağlık kontrolünün 2. adımı zaman aşımına uğrar.

Doğrulama:

```bash
curl http://127.0.0.1:8080/health
# {"status":"healthy"}

# Sandbox execd geri bağlantısını benzetmek için bridge ağı içindeki küçük bir konteynerden test edin
docker run --rm --entrypoint sh opensandbox/server:release-1.1.0 -c \
  "python -c \"import urllib.request; print(urllib.request.urlopen('http://172.17.0.1:8080/health', timeout=3).read().decode())\""
# {"status":"healthy"}
```

### 2.4 Güvenlik Duvarı: 8080 Portunu Yalnızca Yerel Makine ve Docker Bridge'e Açma

`0.0.0.0:8080` tüm ağ arayüzlerine bağlanır. Windows Güvenlik Duvarı ile yerel ağdan (LAN) gelen bağlantıları **mutlaka** engellemelisiniz (Yönetici PowerShell ile):

```powershell
New-NetFirewallRule -DisplayName 'SmartDock OpenSandbox 8080 (block LAN)' `
  -Direction Inbound -Action Block -Protocol TCP -LocalPort 8080 `
  -RemoteAddress LocalSubnet -Profile Any
```

Doğrulama:

- Yerel makinede `curl http://127.0.0.1:8080/health` hâlâ 200 döndürmeli;
- Aynı yerel ağdaki başka bir makineden `curl http://<yerel-ag-ip-adresiniz>:8080/health` zaman aşımına uğramalı / reddedilmeli;
- Docker bridge içinden geri bağlantı hâlâ 200 döndürmeli (bkz. §2.3).

> `LocalSubnet` yalnızca aynı alt ağı engeller. Bu makine aynı zamanda genel ağlara / güvenilmeyen Wi-Fi ağlarına bağlanacaksa kuralı
> `-RemoteAddress Any` olarak değiştirip yerel makine ve bridge erişiminin sürdüğünü yeniden test edin ya da 8080 portunu bu tür ağlarda hiç açmayın.

> **Neden yalnızca `127.0.0.1` adresine bağlanamıyor**: Yerel makinede `127.0.0.1:8080` denendi; yerel ağ gerçekten giremiyor ancak sandbox içindeki execd
> `172.17.0.1:8080` üzerinden geri bağlanırken `Connection refused` hatası alıyor ve üç adımlı sağlık kontrolünün 2. adımı geçilemiyor. Bu nedenle `0.0.0.0` + güvenlik duvarı zorunludur.

### 2.5 Arka Ucu Yerel Server'a Yönlendirme

Arka ucu başlatmadan önce şunları ayarlayın (kaynak koduna yazmayın):

```bash
SMARTDOCK_RUNTIME_SANDBOX_URL=http://127.0.0.1:8080
SMARTDOCK_RUNTIME_SANDBOX_API_KEY=<config.toml-icindeki-api_key-ile-ayni>
SMARTDOCK_RUNTIME_SANDBOX_IMAGE=sha256:<yerel-docker-image-inspect-ciktisi>
SMARTDOCK_RUNTIME_SANDBOX_HOST_WORKSPACE=E:\smartdock-sandbox
ASSISTANT_COMPACTION_WORKSPACE_DIR=E:\smartdock-sandbox
```

Üç yol da aynı dizini göstermelidir:

1. Arka ucun kendi oturum klasörü kök dizini `assistant.compaction.workspace-dir`;
2. Arka ucun server'a bildirdiği ana makine dizini `SMARTDOCK_RUNTIME_SANDBOX_HOST_WORKSPACE`;
3. Server'ın `allowed_host_paths` ayarı.

Son ikisi ayrıca **karakter karakter aynı** olmalıdır (`HOST_WORKSPACE` ile `allowed_host_paths` içindeki kayıt). Arka ucu başlattıktan sonra
"Yönetim → Çalışma Ortamı ve Depolama" sayfasını açın ve "Yeniden Denetle" düğmesine tıklayın:

- Adım 1: Sandbox servisine bağlanılabiliyor;
- Adım 2: Sabitlenmiş imajla sandbox odası başlatılabiliyor;
- Adım 3: Sandbox odası sorunsuz çalışıyor, dosya giriş-çıkışı yapılabiliyor.

Üç adım da yeşile döndükten sonra "Asistanın betik çalıştırmasına izin ver" seçeneğini açın.

### 2.6 İlk Betiği Çalıştırma

Çalışma Alanında asistana şunu söyleyin:

> Betik kullanarak `echo hello-from-sandbox` çalıştır

Beklenen sonuç: araç kartı işlemin sandbox içinde yürütüldüğünü gösterir; çıktı `hello-from-sandbox` olur; oturum dosyaları dizininde bu göreve ait geçici dosyalar görünür.
Ardından oturum dizinine bir dosya yazmasını isteyin ve `E:\smartdock-sandbox` altında dosyanın gerçekten geri geldiğini doğrulayın.

### 2.7 Yerel Makinede Ölçülen Altı Koruma Duvarı (OpenSandbox Servis Yolu, 2026-12-10)

| Duvar | Sonuç | Nasıl Ölçüldü |
|---|---|---|
| Root olmayan kullanıcı | ✓ | Sandbox odası içinde `id` = `uid=65534(nobody)` |
| Sistem yetkileri sıfırlanmış | ✓ | `/proc/self/status` içinde `CapEff: 0000000000000000` |
| Bellek sınırı | ✓ | cgroup `memory.max` = 536870912 (512 MiB) |
| İşlem sayısı sınırı | ✓ | cgroup `pids.max` = 4096 |
| Ağ kesme | ✗ | Sandbox odası dış ağları çözümleyip bağlanabiliyor (`www.baidu.com:80` erişilebilir) |
| Salt okunur kök dizin | ✗ | `/proc/mounts` içinde `/` bağlama modu `rw` |

> Yukarıdaki tablo OpenSandbox servis yolunun gerçek ölçüm sonuçlarıdır; Yerel Docker yolunda ağ kesme, salt okunur kök dizin ve 128 işlem sınırı, `RuntimeExecTool` içindeki `docker run` parametreleriyle garanti edilir.
>
> **Ağ kesme duvarı 2026-12-17 yeniden testini geçemedi**: OpenSandbox 1.1.0 resmi egress yapılandırmasına göre (`[egress]` sidecar + oluşturma sırasında `networkPolicy` varsayılan reddetme) 3.10 çekirdekli CentOS 7 test makinesinde yapılan denemede, egress sidecar ağ kurallarını yükleyemedi ve `networkPolicy` ile sandbox oluşturma isteği 500 döndürdü; yapılandırma eski haline alındı, ağ kesme ve salt okunur kök dizin olduğu gibi ✗ olarak işaretlenmeye devam ediyor. Q4 yedek planı uyarınca "tespit et + varsayılan olarak engelle + zorla açıldığında iz bırak" güvenlik ağı çözümüne geri dönülmüştür (ileride uygulanacak); duvarın kapatıldığı iddia edilmemektedir. Kodda varsayılan olarak kapalı tutulan `assistant.runtime.sandbox-network-policy` yapılandırma alanı korunmuştur; açılması mevcut durum raporlamasını değiştirmez.

Ayrıca, "Arka uç işlemi Docker kontrol kanalına erişemiyor" maddesi yerel makinede **✗** durumundadır: native arka ucun çalıştığı kullanıcı doğrudan `docker` çalıştırabilir.
Bu, yerel geliştirme biçiminin bilinen bir farkıdır; üretim ortamında arka ucun konteyner içinde ve docker istemcisi kurulmadan çalıştırılması önerilir. Sayfa bu durumu olduğu gibi işaretler.

### 2.8 Sorun Giderme

| Belirti | Olası Neden | Çözüm |
|---|---|---|
| `curl 127.0.0.1:8080/health` erişilemiyor | Server başlamamış / port çakışması | `docker ps`, `docker logs smartdock-opensandbox` kontrol edin; `docker compose ... down` sonrası yeniden başlatın |
| Adım 1 geçiyor, Adım 2'de "Sandbox health check timed out" | Native arka uç, server'ın bildirdiği uç noktaya ulaşamıyor | `[server] eip = "127.0.0.1"` ayarını doğrulayın; `host_ip` değerinin `docker network inspect bridge` için Gateway olduğunu doğrulayın |
| Adım 2'de "Araç imajı sunucuda değil" | `SMARTDOCK_RUNTIME_SANDBOX_IMAGE` yerel makinedeki gerçek ID değil | Yeniden `docker image inspect --format '{{.Id}}' smartdock-tools:1.0` çalıştırıp çıktısını girin |
| Adım 2'de "Digest ile sabitlenmemiş" | Tag girilmiş | Mutlaka `sha256:<64-onaltılık-karakter>` veya `repo@sha256:<64-onaltılık-karakter>` olmalıdır |
| Adım 3'te "Dosya olduğu gibi geri dönmedi" | Üç yerdeki dizin birbiriyle uyuşmuyor | `workspace-dir`, `HOST_WORKSPACE` ve `allowed_host_paths` yollarını eşitleyin |
| Yerel ağdan 8080 portuna erişilebiliyor | Güvenlik duvarı kuralı devreye girmemiş | Yönetici PowerShell ile §2.4'teki kuralı yeniden ekleyin; başka makineden tekrar test edin |
| 8080 portu kullanımda | Eski konteyner / eski işlem | `docker ps -a` ve `netstat -ano` (8080 satırını bulun) ile önce eski örnekleri temizleyin |

## 3. Linux Sunucusu: Docker Compose

Linux üzerinde arka ucun da compose içine konulması önerilir; arka uç konteyner içinde olduğundan varsayılan bridge ağ geçidine ulaşabilir, dolayısıyla `eip` ayarına **gerek yoktur**.
Test makinesinde doğrulanan yapı şöyledir:

- Server konteyneri varsayılan **bridge** ağındadır ve `0.0.0.0:8080` yayınlar;
- Arka uç konteyneri de bridge ağındadır, `SMARTDOCK_RUNTIME_SANDBOX_URL=http://172.17.0.1:8080`;
- `config.toml` içinde `[docker] host_ip = "172.17.0.1"`; `allowed_host_paths` ana makine dizinidir;
- Araç imajı digest değeri arka uç ortam değişkenlerine girilir.

> **Depodaki varsayılan `opensandbox` servisini doğrudan kopyalamayın**: `internal: true` olarak `tools_net` üzerindedir ve port yayınlamaz;
> arka uç ona bağlanabilir ancak server'ın bildirdiği sandbox uç noktası `host_ip:port` olduğundan arka uç / sandbox tarafı buna ulaşamaz ve üç adımlı sağlık kontrolünün 2. adımı zaman aşımına uğrar.
> Tek makineli Linux kurulumunda da `deploy/docker-compose.local-sandbox.yml` override dosyasını (bridge + 8080) kullanmanız
> veya server'ı yukarıdaki yapıyla ayrı başlatmanız önerilir. Üretimde çok makineli / özel ağ kurulumuna geçmeden önce arka uç konteyneri içinde
> `curl http://172.17.0.1:8080/health` ile geri bağlantıyı doğrulayın.

### 3.1 Adımlar

```bash
cd deploy
cp opensandbox/config.toml.example opensandbox/config.toml
# api_key ve allowed_host_paths alanlarını güncelleyin; host_ip için `docker network inspect bridge` Gateway değerini kullanın;
# arka uç konteyner içinde çalışıyorsa eip ayarlamayın (172.17.0.1 bildirmesine izin verin)
```

```bash
# Gerekli üç imaj
docker pull opensandbox/server:release-1.1.0
docker pull sandbox-registry.cn-zhangjiakou.cr.aliyuncs.com/opensandbox/execd:release-1.3.0
docker compose --profile tools build tools
docker image inspect --format '{{.Id}}' smartdock-tools:1.0
```

```bash
# Sunucuyu başlat (bridge ağı + 8080 portu)
docker compose --profile tools -f docker-compose.yml -f docker-compose.local-sandbox.yml up -d opensandbox
```

`deploy/.env` içine şunları girin:

```bash
SMARTDOCK_RUNTIME_SANDBOX_URL=http://172.17.0.1:8080
SMARTDOCK_RUNTIME_SANDBOX_API_KEY=<config.toml-ile-ayni>
SMARTDOCK_RUNTIME_SANDBOX_IMAGE=sha256:<arac-imaji-id>
SMARTDOCK_RUNTIME_SANDBOX_HOST_WORKSPACE=/srv/smartdock/assistant-workspace
ASSISTANT_COMPACTION_WORKSPACE_DIR=/srv/smartdock/assistant-workspace
```

Ardından `docker compose up -d backend` çalıştırın, "Yönetim → Çalışma Ortamı ve Depolama" sayfasına gidip "Yeniden Denetle" düğmesine tıklayın.

### 3.2 Linux'a Özgü Üç Konu

1. **Dizin izinleri**: Sandbox odası `65534` olarak çalışır; ana makine dizini onun tarafından yazılabilir olmalıdır:

   ```bash
   mkdir -p /srv/smartdock/assistant-workspace
   chown -R 65534:65534 /srv/smartdock/assistant-workspace
   ```

   Arka uç konteyner kullanıcısı da bu dizine yazabilmelidir. Compose varsayılan olarak arka ucu root ile çalıştırdığından sorun olmaz; root olmayan bir kullanıcıya değiştirirseniz
   onu `65534` ile aynı gruba ekleyin veya dizine ACL tanımlayın.

2. **SELinux** (CentOS/RHEL/Fedora): Dizin SELinux enforcing modundaysa bağlama (mount) reddedilir; dizine konteyner etiketi verin:

   ```bash
   chcon -Rt container_file_t /srv/smartdock/assistant-workspace
   # Veya compose içindeki volume tanımının sonuna :z ekleyin
   ```

3. **Güvenlik duvarı**: 8080 portuna yalnızca yerel makinenin, Docker bridge ağının (`172.17.0.0/16`) ve arka ucun erişmesine izin verin; genel internete açmayın.
   `ufw` örneği:

   ```bash
   # UYARI (GÜVENLİK DUVARI): Gelen trafiği varsayılan olarak reddedin ve yalnızca gerekli kurallara izin verin. 8080 daha önce açıldıysa önce kaldırın: ufw delete allow 8080/tcp
   ufw allow from 172.17.0.0/16 to any port 8080 proto tcp
   ufw allow from 127.0.0.1 to any port 8080 proto tcp
   ```

   `firewalld` için de aynı mantıkla rich rule kullanın. Ekledikten sonra başka bir makineden erişilemediğini yeniden test edin.

> Rootless Docker bu kılavuz kapsamında test edilmemiştir; bridge ağ geçidini, port yayınlamayı ve `docker.sock` yolunu değiştirebilir.
> Rootless kullanırken önce §3.1'e göre server'ı başlatın, ardından arka uç konteyneri içinden `curl http://172.17.0.1:8080/health` erişimini doğrulayın;
> bağlanamazsa `host_ip` değerini rootless ağının gerçek ağ geçidiyle değiştirin ve `allowed_host_paths` izinlerini kontrol edin.

## 4. Güncelleme ve Kaldırma

**Güncelleme**:

1. Yeni server / execd imajlarını çekin, tools imajını yeniden derleyin veya taşıyın;
2. Yeni `docker image inspect` çıktısıyla `SMARTDOCK_RUNTIME_SANDBOX_IMAGE` değişkenini güncelleyin;
3. `docker compose ... up -d --force-recreate opensandbox` çalıştırın ve arka ucu yeniden başlatın;
4. Çalışma Ortamı sayfasına gidip "Yeniden Denetle" düğmesine tıklayın; üç adım da yeşile döndükten sonra anahtarı açın.

**Kaldırma**:

```bash
cd deploy
docker compose --profile tools -f docker-compose.yml -f docker-compose.local-sandbox.yml down
# Veri birimlerini korumak için -v eklemeyin; veriye artık ihtiyacınız olmadığını doğrulamadan `down -v` çalıştırmayın
docker rmi smartdock-tools:1.0 opensandbox/server:release-1.1.0 \
  sandbox-registry.cn-zhangjiakou.cr.aliyuncs.com/opensandbox/execd:release-1.3.0
```

Ana makine dizinindeki oturum dosyaları otomatik olarak silinmez; artık gerekmediğinden emin olduktan sonra elle temizleyin. Gizli anahtar geçersiz kılındıktan sonra arka uç ortam değişkenini ve
`config.toml` değerini birlikte değiştirmeyi unutmayın.

## 5. Güvenlik Sınırları (Açmadan Önce Okuyun)

- **`docker.sock` = ana makinede root**: OpenSandbox server bu yığında bu soketi tutan tek servistir; bu soketi başka hiçbir konteynere bağlamayın.
- **8080 portunu genel internete açmayın**: API anahtarı yalnızca uç noktaları korur, health uç noktası anonim olarak okunabilir; güvenlik duvarıyla kaynakları kısıtlayın.
- **Ana makine dizinini yalnızca oturum klasörüne verin**: `allowed_host_paths` içine `/`, `/home` veya depo kök dizinini yazmayın; yalnızca sandbox'ın okuyup yazması gereken tek dizini yazın.
- **Ağ kesme / salt okunur kök dizin seçilen yola bağlıdır**: OpenSandbox servis yolunda şu anda ağ kesme ve salt okunur kök dizin yoktur; Yerel Docker yolunda `--network none --read-only` ve 128 işlem sınırı bulunur. Her iki yol da tamamen güvenilmeyen kodları çalıştırabilecek güçlü izolasyon olarak görülmemelidir; yüksek riskli betikler yine insan incelemesinden geçmelidir.
- **Sandbox'tan çıkan çıktılar güvenilmeyen veri sayılır**: Sandbox'tan çıkan dosya / betik / kanca (hook) / yapılandırmaların tamamı güvenilmeyen veri olarak işlenir—dosyalar yalnızca oturum klasörünün mevcut dosya türü izin listesine (beyaz liste) göre kabul edilir, sandbox'tan dönen betikler veya kancalar otomatik çalıştırılmaz ve yüklenen orijinal dosyaların üzerine yazılmaz; üç kademeli temel kuralların ve korumaların tamamı için bkz. [Tasarım Ödünleşimleri](design-decisions.tr.md) Madde 31.
- **Gözlemlenebilirlik**: Sandbox oluşturma hatası, zaman aşımı, çıkış kodu ve geri dönen dosya sayısı arka ucun yapılandırılmış günlüklerine (log) yazılır; günlüklere gizli anahtar ve ana makine yol ayrıntıları yazılmaz.
- **Anahtar yenileme (rotasyon)**: `config.toml` içindeki `api_key` değerini ve arka uç ortam değişkenini değiştirin, server ve arka ucu yeniden başlatın; eski anahtar geçersiz olur.

### 5.1 Açık Sınırlar (Bu Depoda Yapılmayanlar / Yalnızca Sınır Olarak Belirtilenler)

Aşağıdakiler OpenSandbox'ta bulunan ancak bu deponun şu anda **yapmadığı** veya entegre etmediği yeteneklerdir; kullanılabilir sanılmaması için sınır olarak açıkça yazılmıştır:

- **Çok kiracılı (multi-tenant) sandbox**: OpenSandbox'ın çok kiracılı yapısı (`[tenants]` + namespace izolasyonu) yalnızca Kubernetes üzerinde desteklenir ve Docker yolunda doğrudan reddedilir. Bu depo şu anda Docker yolunu + küresel tek bir çalışma ortamı ana şalterini kullanmaktadır; çok kiracılı sandbox istemek Kubernetes'e geçmek anlamına gelir ve mevcut kapsam dışındadır.
- **Kimlik bilgisi kasası / dış ağ kimlik bilgisi vekili (proxy)**: Mevcut sandbox içinde hiçbir gizli anahtar bulunmaz ve çalışma zamanında bağımlılık kurulmaz; bu depo bir kimlik bilgisi kasasına bağlanmaz ve dış ağ kimlik bilgilerini ortam değişkenlerine koymaz—ileride dış ağ kimlik bilgisi gerekirse yalnızca vekil (proxy) enjeksiyonu üzerinden sağlanacaktır.
- **Duraklatma / sürdürme / anlık görüntü / süre uzatma / ön ısıtma havuzu**: Bu depo her istekte bir kez çalışıp iş bitince hemen yok edilen kısa ömürlü komutlar yürütür, bellek ve disk durumunu korumaz; duraklatma, sürdürme, anlık görüntü (snapshot), otomatik süre uzatma veya kalıcı ön ısıtma havuzu yapılmaz (önce soğuk başlatma süresi ölçülecek, ölçülmeden kalıcı sandbox eklenmeyecektir).
- **Sürüm hattı**: Şu anda OpenSandbox server `release-1.1.0` + execd `release-1.3.0` sürümlerine sabitlenmiştir; sürüm yükseltmek gerektiğinde başka değişikliklerin arasına sıkıştırılmaz, ayrı bir konu açılıp değerlendirilir.

## 6. Kabul Kontrol Listesi

| Kontrol | Komut | Beklenen |
|---|---|---|
| Server ayakta | `curl http://127.0.0.1:8080/health` | `{"status":"healthy"}` |
| Sandbox tarafı geri bağlantısı | Bridge konteynerinden `http://172.17.0.1:8080/health` erişimi | 200 |
| Yerel ağ engelli | Başka bir makineden `http://<ip-adresiniz>:8080/health` erişimi | Zaman aşımı / reddedildi |
| İmaj sabitlenmiş | Çalışma Ortamı sayfası "Sabitlenmiş İmaj" | `sha256:...` |
| Ana makine dizini | Çalışma Ortamı sayfası "Ana Makine Dizini" | `HOST_WORKSPACE` ile aynı |
| Üç adımlı sağlık kontrolü | Çalışma Ortamı sayfası "Yeniden Denetle" | Üç adım da yeşil, durum "Kullanılabilir" |
| Dosya gidiş-dönüşü | Asistana oturum dizininde dosya yazdırın, ana makine dizininde görünmeli | Dosya mevcut ve içeriği aynı |

## 7. Doğrulama Sınırları (Test Edilmeyeni Test Edilmiş Gibi Yazmayın)

- **2026-12-10 Yerel Windows doğrulaması**: server `release-1.1.0` + execd `release-1.3.0` + tools `smartdock-tools:1.0`;
  `eip=127.0.0.1`, `host_ip=172.17.0.1`, `0.0.0.0:8080` + Windows Güvenlik Duvarı; native arka uç 8090; üç adımlı sağlık kontrolü tamamen yeşil;
  altı koruma duvarı yukarıdaki tablodaki gibi; dosya gidiş-dönüşü başarılı.
- **2026-12-09 Test makinesi Linux referansı**: server + execd + tools aynı sürüm, server bridge ağında ve `0.0.0.0:8080`,
  arka uç konteyneri `http://172.17.0.1:8080` kullanıyor; altı koruma duvarı yukarıdakiyle aynı.
- **Ayrı olarak test edilmeyenler**: Linux native arka ucu (teorik olarak Windows gibi `eip=127.0.0.1` eklenir), rootless Docker,
  SELinux dağıtım farklılıkları, tam compose dosyasındaki `tools_net` iç ağ yapısı (bu belgede doğrudan kopyalanmaması açıkça önerilir).
  Bu senaryolarda önce yukarıdaki doğrulama komutlarıyla durumu yoklayın, ardından `host_ip` / `eip` / ağ ayarlarının değiştirilip değiştirilmeyeceğine karar verin.
