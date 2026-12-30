[中文](README.md) | [English](README.en.md) | **Türkçe**

# Sandbox Servisi (OpenSandbox)

Çalışma ortamı ("Betik Çalıştır" aracı) için üretim yolu (Çalışma Ortamı ve Araç Zinciri panosu R16-2 / R13, 2026-12-09).

**Kim neyi çalıştırıyor**: Tüm sistemde ana makinedeki `docker.sock` erişimini yalnızca bu servis elinde tutar; arka uç Docker istemcisi kurmaz, kontrol kanalına bağlanmaz,
sağlık kontrolünü ve betik çalıştırmayı resmi Java SDK (`com.alibaba.opensandbox:sandbox:1.3.0`) üzerinden bu servise devreder.
İmaj, sıkılaştırma parametreleri (root olmama / bellek sınırı / süreç sayısı / yeteneklerin kaldırılması), hangi dizinin bağlanacağı ve görev zaman aşımı arka uç tarafından belirlenir;
bu servis yalnızca isteğe göre sandbox başlatmaktan, komut çalıştırmaktan, çıktıyı geri akıtmaktan ve iş bitince sandbox'ı kaldırmaktan sorumludur.

## Servisi Başlatma

```bash
cd deploy
cp opensandbox/config.toml.example opensandbox/config.toml
# Üç alanı düzenleyin: api_key / allowed_host_paths / (genellikle varsayılan bırakılır) max_sandbox_timeout_seconds
# .env içine aynı anahtarı, sabit imaj özetini (digest) ve ana makine çalışma dizinini girin:
#   SMARTDOCK_RUNTIME_SANDBOX_URL=http://172.17.0.1:8080
#   SMARTDOCK_RUNTIME_SANDBOX_API_KEY=<config.toml içindeki api_key ile aynı değer>
#   SMARTDOCK_RUNTIME_SANDBOX_IMAGE=sha256:<64-onaltılık-karakter>
#   SMARTDOCK_RUNTIME_SANDBOX_HOST_WORKSPACE=/mutlak-yol/assistant-workspace
docker compose --profile tools build tools
docker image inspect --format '{{.Id}}' smartdock-tools:1.0   # Bu çıktıyı digest olarak kullanın
docker compose --profile tools -f docker-compose.yml -f docker-compose.local-sandbox.yml up -d opensandbox
```

**2026-12-10 itibarıyla bridge yapısında başlatma**: server, `internal` içindeki `tools_net` üzerinden varsayılan bridge ağına taşınır ve `0.0.0.0:8080` yayınlar;
arka uç ise `http://172.17.0.1:8080` (bridge ağ geçidi) kullanır. Varsayılan compose yapılandırmasındaki `http://opensandbox:8080` yalnızca
"arka ucun da aynı internal ağda bulunduğu" eski yapı için uygundur; server tarafından arka uca bildirilen
sandbox endpoint adresi `host_ip:port` olduğundan, portlar yayınlanmadığında arka uç buna erişemez, bu yüzden doğrudan kopyalamayın. 8080 portunu genel internete açmayın;
yerel Windows arka ucu, `eip`, güvenlik duvarı ve kapsamlı sorun giderme için bkz. [`docs/sandbox.md`](../../docs/sandbox.tr.md).

## İmajlar Neden Digest ile Sabitlenmeli

Root olmama (`USER 65534`) ve yeteneklerin sıfırlanması (`CapEff=0`), server tarafından verilen değil, **imajın kendisine** ait özelliklerdir (araç imajının Dockerfile dosyasında tanımlanır).
Yalnızca `smartdock-tools:1.0` gibi bir ad yazılırsa bir sonraki derleme / çekme işleminde imaj bir başkasıyla değişebilir
ve bu iki koruma katmanı sessizce devre dışı kalır. Arka uç yalnızca `sha256:<64-onaltılık-karakter>` veya `<depo>@sha256:<64-onaltılık-karakter>` biçimlerini kabul eder;
yanlış yapılandırılırsa sağlık kontrolünün 2. adımı doğrudan başarısız olur ve nasıl düzeltileceğini belirtir.

## Sağlık Kontrolü Başarısız Olduğunda Nereye Bakılmalı

Yönetim konsolunda "Yönetim → Çalışma Ortamı ve Depolama" menüsünden "Yeniden Kontrol Et" düğmesine tıklayın:

| Adım | Sayfadaki Mesaj | Olası Neden |
|--------|-----------|-----------|
| 1 | Sandbox servisine bağlanılamıyor / bu anahtar tanınmıyor | Servis çalışmıyor, adres yanlış veya arka uç anahtarı ile `config.toml` içindeki `api_key` aynı değil |
| 2 | Araç imajı sunucuda yok | `docker compose --profile tools build tools` çalıştırılmamış veya imaj adı / digest yanlış girilmiş |
| 2 | İmaj digest ile sabitlenmemiş | `SMARTDOCK_RUNTIME_SANDBOX_IMAGE` bir tag olarak yazılmış |
| 2 | Oturum klasörünün ana makinedeki konumu yapılandırılmamış / bu ana makine dizinini bağlamaya izin verilmiyor | `SMARTDOCK_RUNTIME_SANDBOX_HOST_WORKSPACE` girilmemiş veya `allowed_host_paths` içinde yer almıyor |
| 3 | Sandbox çalıştı ancak dosya olduğu gibi geri dönmedi | Ana makine dizini ile arka uç konteynerindeki oturum klasörü aynı dizin değil (compose içindeki bind mount ayarına bakın) |

## Doğrulanmış Ölçümler (2026-12-09, Test Makinesi)

- Uyumlu sürüm seti: server `release-1.1.0` + execd `release-1.3.0` + Java SDK `1.3.0`;
- Sandbox içinde ölçülen altı koruma katmanı (2026-12-09 ölçümü): root olmama ✓ (araç imajındaki `USER 65534` sayesinde), yeteneklerin kaldırılması ✓ (aynı şekilde, CapEff tamamen 0),
  bellek sınırı ✓ (512 MiB, ancak bu sürüm ayrıca 1 GiB takas alanı veriyor), süreç sayısı sınırı ✓ (4096, 128 değil),
  ağ erişimini kesme ✗, salt okunur kök dizin ✗ — son ikisi bu sürümde bulunmadığından sayfadaki "Sıkılaştırma Listesi" bunları olduğu gibi ✗ olarak işaretler, var gibi göstermez;
- execd her 3 saniyede bir ping/pong gönderir; böylece çıktı üretmeyen uzun süreli komutlar okuma zaman aşımı nedeniyle yanlışlıkla bağlantı kopması olarak algılanmaz;
- Çıktı kırpma, eşzamanlılık yuvaları (2 adet), yol doğrulama ve yetim kaynak temizliği tamamen Java tarafındadır; eski çalıştırma aracısı bütünüyle silinmiştir.
