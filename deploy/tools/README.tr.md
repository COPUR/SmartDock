[中文](README.md) | [English](README.en.md) | **Türkçe**

# SmartDock Araç İmajı (deploy/tools)

Asistanın betik çalıştırması için "araç odası": belge ve veri araçlarının hazır kurulu olduğu bir imaj. Güvenlik sınırı **imaja dayanmaz** —
root dışı çalıştırma, yetki düşürme, bellek sınırı ve süreç sayısı üst sınırı gibi duvarlar, sandbox servisi tek kullanımlık küçük odayı başlatırken eklenir (root dışı çalıştırma ve yetki düşürme imajdaki
`USER 65534` ile yerleşik gelir; bkz. `deploy/opensandbox/`); ağ bağlantısını kesme ve salt okunur kök dizin bu sürümde yoktur, yönetim konsolundaki "Sıkılaştırma Kontrol Listesi" bunları olduğu gibi ✗ olarak işaretler.
İmaj yalnızca "araçlar var mı ve düzgün çalışıyor mu" kısmından sorumludur.

## İmajda Neler Var

| Kategori | İçerik |
|---|---|
| Taban | `python:3.12-slim` (şu anda Debian 13 tabanlı; `--build-arg BASE_IMAGE=` ile kaynak değiştirilebilir). **Taban imajın ana sürümü değiştirildiğinde "tabanda yerleşik hangi komutların geldiği" yeniden ölçülmelidir**: `tests/test_whitelist_sync.py` içindeki `BASE_IMAGE_HAS`, tahmine değil, 2026-12-08 tarihinde gerçek imaj üzerinde tek tek `command -v` ile ölçülen 29 komuta dayanır |
| Office | LibreOffice üçlüsü (calc / writer / impress) + core |
| Yazı tipleri | Noto Sans CJK (Çince yazı tipi; eksikse dönüştürülen metinler kutucuk olarak çıkar), DejaVu |
| Belge araçları | pandoc, poppler-utils (pdftotext / pdfinfo), jq |
| Arşiv | zip, unzip (asistanın betik çalıştırırken paket açma / paketleme işlemleri için; arka uç izin listesinde de bu ikisi yer alır) |
| Diğer | git, ca-certificates |
| Python kütüphaneleri | pandas 3.1.2, openpyxl 3.1.5, python-docx 1.2.0, python-pptx 1.0.2 (sürümler sabitlenmiştir, 2026-12-08 tarihinde PyPI kararlı sürümleri kontrol edilmiştir) |
| Öz denetim | `/opt/smartdock/check_tools.py` — 13 öğenin bulunup bulunmadığını tek tek raporlar; herhangi biri eksikse genel sonuç `ok:false` ve çıkış kodu 1 olur, **asla istisna fırlatmaz** |
| Liste mutabakatı | `whitelist.txt` arka uç komut izin listesinden (`CommandScreening`) kopyalanmıştır, `tests/test_whitelist_sync.py` iki tarafın tekrarsız ve eksiksiz eşleşmesini denetler; arka uca komut eklenir de imaj güncellenmezse test kırmızıya döner |
| Senaryolar | `/opt/smartdock/scenarios/` — yedi altın senaryo ve toplu çalıştırma giriş noktası |
| Varsayılan kullanıcı | `65534:65534` (nobody); `WORKDIR /work`; `HOME=/tmp` |

## Nasıl Oluşturulur

```sh
# 推荐（随 compose 一起，默认不起、只在 --profile tools 时构建/启动）
cd deploy && docker compose --profile tools build tools

# 或直接构建
docker build -t smartdock-tools:1.0 ./tools

# 内网 / 官方源拉不动时换源
docker build -t smartdock-tools:1.0 \
  --build-arg BASE_IMAGE=<镜像源>/library/python:3.12-slim \
  --build-arg APT_MIRROR=<Debian镜像源，如 mirrors.aliyun.com/debian> \
  --build-arg PIP_INDEX_URL=<PyPI镜像> ./tools
```

## Öz Denetim

```sh
docker run --rm smartdock-tools:1.0            # 不带命令 → 默认打自检
# 管理台体检第 3 步也会对镜像跑一次 python3 /opt/smartdock/check_tools.py（结果进缺件卡）
```

Tek satırlık JSON çıktısı verir: `{"ok":true,"items":[{"key","label","present","version","impact"},...]}`.
13 öğe: python / pandas / openpyxl / python-docx / python-pptx / libreoffice /
cjk-fonts / pandoc / poppler / jq / git / zip / unzip. **Buna ek olarak**: `whitelist.txt` içindeki her bir
komut da tek tek kontrol edilir (eksik olan her biri için bir `cmd-<名字>` kaydı raporlanır) — izin listesi ile imaj uyuşmadığında sayfadaki eksik bileşen kartı bunları doğrudan ismen belirtir.

## Yedi Altın Senaryo Nasıl Çalıştırılır

Her senaryo için tek bir dizin (`scenarios/s0X_*/`) ve standart üç giriş noktası bulunur:

| Betik | Ne Yapar | Kurallar |
|---|---|---|
| `make.py <root>` | Girdi üretir (sabit rastgele tohum, tamamen deterministik veri) | `<root>/input/` yazar |
| `solve.py <root>` | Referans çözüm | `<root>/input/` okur, `<root>/out/` yazar; stdout son satırı JSON `{"rows":n,...}` |
| `verify.py <root>` | Çıktıları doğrular (kendisi yeniden hesaplar veya make ile üretilen expected.json ile karşılaştırır) | Tümü geçerse 0 ile çıkar ve stdout tam bir satır JSON olur; başarısızsa 1 ile çıkar ve stderr anlaşılır dilde neden yazar |

| Senaryo | İçerik | Doğrulama Noktaları |
|---|---|---|
| s04_merge_xlsx | Üç xlsx dosyasını tek tabloda birleştirme (1200+800+500 satır) | Satır sayısı = üç tablonun toplamı; sütun başlığı sırası değişmez; örneklenen 5 satır hücre hücre eşit |
| s05_docx_to_pdf | docx → PDF ve Çince karakterler düzgün | PDF >1 sayfa (pdfinfo); pdftotext iki orijinal Çince cümleyi çıkarabilir (kutucuk değil) |
| s06_clean_csv | 5000 satırlık CSV temizleme ve tekilleştirme (300 tekrar, 200 boş değerli satır, iki farklı tarih yazımı) | Satır sayısı = 4500; boş değer yok; tarihler YYYY-MM-DD olarak standartlaştırılmış; tam hücre hücre karşılaştırma |
| s07_chunk_aggregate | 100.000 satır × 6 sütun parçalı istatistiksel toplama | Toplamlar tek seferde okunup yapılan yeniden hesaplamayla tutarlı (tolerans 0,01 yuan); satır sayısı, süre ve tepe bellek (maxrss) rapora yazılır |
| s08_swap_pptx_image | pptx içinde bir görseli değiştirme | Yeni görsel baytları = yeni görsel dosyası; konum ve boyut eski görselle birebir aynı (tolerans 0 EMU) |
| s09_docx_table_to_xlsx | docx içindeki 6 satır × 4 sütunluk tabloyu xlsx dosyasına aktarma | Satır ve sütun sayısı tutarlı; hücre hücre eşit |
| s10_rename_zip | Çince adlı 12 dosyayı toplu yeniden adlandırma + zip olarak paketleme | zip içinde 12 öğe, adların tamamı yeni ad; açıldığında bayt bayt eşit |

Üç çalıştırma yönteminden biri:

```sh
# 1) 镜像里直接跑（/work 可写；GOLDEN_ROOT 默认 /work/golden）
docker run --rm -v "$PWD/evidence:/work" smartdock-tools:1.0 \
  python3 /opt/smartdock/scenarios/run_golden.py

# 2) 服务器上一条命令（用最严的一套加固参数起一次性容器；推荐）
./run-on-host.sh smartdock-tools:1.0 /tmp/golden-evidence

# 3) 本机开发（装了 pandas 等四个库就能跑大部分；s05 要 LibreOffice 只能在服务器跑）
GOLDEN_ROOT=/tmp/golden python scenarios/run_golden.py
```

Çalıştırma sonundaki rapor tek satırlık bir JSON'dur: `{"total":7,"passed":n,"failed":m,"items":[...]}` —
satır sayısı ve süre gerçek çalıştırmadan elde edilir; çıktılar `GOLDEN_ROOT/out/<场景>/` içinde kalır; başarısız öğelerin çalışma dosyaları sorun giderme için
`GOLDEN_ROOT/work/<场景>/` altında korunur.

## Arka Uç Birim Testleriyle İş Bölümü (1–3. Maddeler Nerede Doğrulanır)

Altın senaryolar yalnızca 4–10 arasındaki bu yedi maddeden oluşur. 1–3. maddeler (bir sütunu değiştirip farklı kaydetme / tam metin değiştirip farklı kaydetme / PDF'ten önemli noktaları çıkarıp Word olarak kaydetme)
**sabit belge eylemleridir**, arka uç birim testi `WorkspaceDocToolsTest` tarafından kapsanır ve burada yeniden yapılmaz —
araç imajı "betik yazma yolunu", sabit eylemler ise "betik yazmama yolunu" doğrular; bu iki hat birbirini tamamlar.

## Yerel Geliştirme ve Test

```sh
cd deploy/tools && python -m unittest discover -s tests -v
```

`tests/test_scenarios_local.py` (standart kütüphane unittest), 4 / 6 / 7 / 8 / 9 / 10 numaralı altı senaryonun
make → solve → verify adımlarını geçici bir dizinde birer kez çalıştırır ve her bir verify adımının tahrif edilmiş çıktıları reddettiğini doğrular;
5. madde LibreOffice gerektirir, yerelde yoksa → otomatik skip edilir (sunucuda çalıştırılacağı belirtilir); pandas vb. içe aktarılamadığında da
hata vermek yerine skip edilir. Yerelde bir kez çalıştırıldığında sonuç `Ran 21 tests … OK (skipped=5)` olmalıdır: 4 tanesi yerelde
pandas kurulu olmadığı için, 1 tanesi ise yerelde LibreOffice bulunmadığı içindir (`soffice`).

`tests/test_whitelist_sync.py`, liste ↔ imaj mutabakatıdır: izin listesi arka uçtaki `CommandScreening` ile madde madde aynı sırada,
tekrarsız ve eksiksizdir; her komut ya `BASE_IMAGE_HAS` (tabanda yerleşik, gerçek imajda ölçülmüş) ya da `APT_PACKAGE_OF`
(Dockerfile içindeki apt-get komutunda onu sağlayan paket mevcut) içindedir; eşleme tablosunda listeden çıkarılmış komut bırakılmaz; liste dosyası gerçekten imaja kopyalanır;
ve "listeye var olmayan bir komut konulduğunda öz denetim bunu mutlaka raporlamalı ve 1 ile çıkmalıdır" (öz denetimin kendisinin işlevsiz kalmasını önlemek için).
