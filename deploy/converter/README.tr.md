[中文](README.md) | [English](README.en.md) | **Türkçe**

# Belge Dönüştürme İşçisi (1. Aşama)

Her kapsayıcı aynı anda yalnızca bir dönüştürme yapar: arka uçtan iş al → kaynak dosyayı indir → LibreOffice ile başsız modda PDF'e dönüştür → sonucu geri gönder.
Arka uçta varsayılan olarak devre dışıdır (`assistant.conversion.enabled=false`); işçiyi başlatmadan önce `docs/deploy.md`
içindeki "Belge Dönüştürme (İsteğe Bağlı)" bölümüne bakın.

```bash
cd deploy
docker compose --profile conversion up -d --build
docker compose --profile conversion up -d --scale converter=2
```

Kaynak ve güvenlik sınırlarının tamamı `docker-compose.yml` içindeki `converter` servisinde tanımlıdır: 3 GB bellek / 1.25 CPU /
pids 256 / shm 512 MB / salt okunur kök dosya sistemi / tmpfs 1 GB / UID 10001 / yetenekler kaldırılmış / yetki yükseltme engelli / yalnızca
`converter_net` ağına bağlı (`internal: true`, dış ağ yok).

İşçi protokolü (arka uç dahili arayüzü, `SMARTDOCK_CONVERTER_TOKEN` gerektirir; `tests/test_protocol_guard.py` arka uç denetleyici kaynak koduyla tek tek karşılaştırarak doğrular):

| Yöntem | Yol | İşlev |
|---|---|---|
| GET | `/assistant/conversion/internal/claim?workerId=&wait=25` | İş almak için uzun yoklama; iş yoksa `{"task":null}` döndürür |
| POST | `/assistant/conversion/internal/heartbeat` | 10 saniyelik kalp atışı (bellek / CPU / bugünkü iş sayısını içerir ve kiralamayı yeniler) |
| GET | `/assistant/conversion/internal/{id}/source?workerId=` | Kaynak dosyayı akış halinde indirir |
| POST | `/assistant/conversion/internal/{id}/complete?workerId=` | PDF'i multipart olarak geri gönderir (alan adı `file`) |
| POST | `/assistant/conversion/internal/{id}/fail` | Başarısızlığı bildirir `{workerId, code, message}` (deneme hakkı kaldıysa yeniden kuyruğa alınır) |

Ortam değişkenleri (tamamı `docker-compose.yml` içindeki `converter` servisinde tanımlanır):

| Değişken | Varsayılan | Açıklama |
|---|---|---|
| `BACKEND_URL` | `http://backend:8080` | Arka uç dahili adresi |
| `SMARTDOCK_CONVERTER_TOKEN` | Yok (zorunlu) | Arka uçla paylaşılan dahili belirteç; eksikse çıkış kodu 2, geçersizse çıkış kodu 3 |
| `CONVERTER_WORKER_ID` | Kapsayıcı ana bilgisayar adı | İşçi kimliği; aynı zamanda iş kiralamasının sahibidir |
| `CONVERTER_JOBS_PER_LIFE` | `20` | Temiz kapsayıcıya geçmek için çıkmadan önce tamamlanacak iş sayısı; `0` = yenileme yok |
| `CONVERTER_TMP_DIR` | `/tmp` | Geçici dizin (imajda tmpfs); yalnızca birim testleri değiştirir |

Birim testleri (ağ başlatmaz, LibreOffice gerektirmez):

```bash
cd deploy/converter
python -m unittest discover -s tests -v
```
