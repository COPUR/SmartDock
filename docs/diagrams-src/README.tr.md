[中文](README.md) | [English](README.en.md) | **Türkçe**

# Mimari Diyagram Kaynak Dosyaları

`docs/images/` içinde iki set mimari diyagram bulunur; tümünün kaynak dosyaları buradadır:

- **Resmi diyagramlar (5 adet PNG, README'de şu an kullanılan set)**: `architecture-system`, `capability-map`, `request-flow`, `project-tree`, `sandbox-scenario`; `formal/*.html` + `poster.css` kaynaklarından `build-formal.mjs` aracılığıyla headless Chrome ekran görüntüsü (2x) alınarak dışa aktarılır.
- **SVG diyagramları (9 adet, her biri `-dark` sürümüne sahip)**: `panorama` (elle yerleşimli) + 8 Mermaid diyagramı; `build.mjs` tarafından üretilir ve `docs/diagrams.html` galerisinde tutulmaya devam eder (eski `sandbox-flow` artık galeride referans alınmaz, doğru sürüm olarak `sandbox-scenario.png` esas alınmalıdır).

README, `docs/architecture.md` vb. belgeler yalnızca üretilmiş görsellere referans verir; doğrudan `.mmd` veya `formal/*.html` dosyalarına referans vermez.

## Dışa Aktarma Sonrası Neden "Düzleştirme" Yapılıyor

Gitee'nin raw dosya servisi, **`<style>` / `<foreignObject>` içeren SVG'leri** `text/plain` olarak döndürür
(2026-12-11 test sonucu: aynı `.svg` için Mermaid çıktısı = `text/plain`, elle çizilmiş = `image/svg+xml`).
Tarayıcı, `<img>` içinde `text/plain` aldığında görseli görüntülemez ve README'de gri bir yer tutucu görsel belirir.

Bu nedenle `build.mjs`, mmdc dışa aktarımının ardından `flatten-svg.mjs` çağrısı yapar:

1. Chrome kullanarak her öğenin gerçek stillerini hesaplar ve bunları `fill` / `stroke` / `font-*` gibi SVG öznitelikleri olarak yazar;
2. `<style>`, `<foreignObject>` ve boş `style` öğelerini siler; açık `width` / `height` değerleri ile arka plan dikdörtgenini ekler.

Bedeli: Mermaid'in CSS gölgeleri (neo görünümündeki drop-shadow) kaldırılır ve diyagram yüzeyi düzleşir. **Gölgeler için `<style>` öğesini geri eklemeyin**,
aksi halde Gitee tekrar gri yer tutucu görsel gösterir. Düzleştirilmiş dosyaların boyutu büyür (tek dosyada yaklaşık 3,3–6,2 kat; 16 dosya toplamda yaklaşık 360 KB → 1,65 MB, yaklaşık 4,7 kat); bu beklenen bir durumdur.

## Derleme

Node ≥ 20.19 ve yerel Chrome kurulumu gerektirir.

```bash
cd docs/diagrams-src
npm install
cp puppeteer.json.example puppeteer.json   # executablePath değerini yerel Chrome ikilinizle değiştirin
node build.mjs
```

Ardından depo kök dizinine dönüp kalite kapısını çalıştırın:

```bash
node scripts/check-readme-visuals.mjs
```

Kalite kapısı, README'nin referans verdiği SVG'lerde `<style>` / `<foreignObject>` / `<script>` bulunmadığını ve açık `width`/`height` yer aldığını denetler;
ileride birisi ham Mermaid çıktısını doğrudan üzerine yazarsa bu kontrol anında kırmızıya döner.

## Yeni Bir Diyagram Ekleme

1. Bu dizine `xxx.mmd` ekleyin (Mermaid flowchart; etiketler için `["Etiket<br/>İkinci satır"]` kullanın).
2. `node build.mjs` komutunu çalıştırın; bu işlem `docs/images/xxx.svg` ve `xxx-dark.svg` çıktısını üretir.
3. README içinde `<picture>` + `<source media="(prefers-color-scheme: dark)" srcset="...-dark.svg">` kullanarak referans verin;
   `docs/diagrams.html` içine bir kart ekleyin (`data-w` / `data-h` alanlarına dışa aktarılan viewBox genişlik ve yüksekliğini tam sayıya yuvarlayarak girin).
4. `node scripts/check-readme-visuals.mjs` komutunu çalıştırın.

## Açık ve Koyu Temalar

- `theme-light.json` / `theme-dark.json`: aynı `.mmd` üzerinden yalnızca tema yapılandırması değiştirilerek üretilir;
- Kök düzeyinde `htmlLabels: false` (diyagram yapılandırmasında da ayrıca belirtilir) zorunludur: etiketlerin `<text>` ile oluşturulmasını sağlar (`<foreignObject>` yerine),
  aksi halde düzleştirme sonrasında bile Gitee tarafından HTML olarak algılanabilir;
- Yalnızca "mercan rengi genişletme noktaları" ve "kesikli çizgiler" için `classDef` kullanın; koyu temada renklerin karışmaması için diğer tüm renkleri tema değişkenlerine bırakın.

## Panorama Diyagramı

`panorama.svg` elle yerleştirilmiştir (Mermaid'in otomatik yerleşimi bu "üst erişim / orta çift motor / alt temel" yapısında okları üst üste bindirir);
`build-panorama.mjs` aynı koordinatları kullanarak açık ve koyu iki sürümü de üretir, düzleştirmeye gerek yoktur.


## Resmi Diyagramlar (PNG, 2x)

`formal/` altındaki her diyagram elle yerleştirilmiş bir HTML dosyasıdır (`formal/poster.css` dosyasını ortak kullanır) ve `build-formal.mjs` tarafından ekran görüntüsü alınarak `docs/images/<name>.png` konumuna aktarılır (1440px mantıksal genişlik, 2x çıktıda 2880px genişlik):

| Dosya | Çıktı | İçerik |
|---|---|---|
| `formal/architecture-system.html` | `docs/images/architecture-system.png` | Sistem mimarisi: Giriş → Ön uç → Arka uç bileşim kökü → Veri ve dış sistemler; alt kısımda port / bağlantı türü / bileşen açıklamaları |
| `formal/capability-map.html` | `docs/images/capability-map.png` | Yetenek panoraması ve teknoloji ekosistemi: Çift motorlu katmanlı yetenekler + platform temel çizgisi + dış ekosistem |
| `formal/request-flow.html` | `docs/images/request-flow.png` | Ajan istek zinciri: Kimlik doğrulama ve kurulum, altı katmanlı model dekoratörü, ReAct araç döngüsü ve onay kartı, AGUI/SSE yeniden oynatma ve hesap kaydı |
| `formal/project-tree.html` | `docs/images/project-tree.png` | Proje yapısı dizin ağacı, satır bazında kısa sorumluluk notları ve katı bağımlılık kuralları |
| `formal/sandbox-scenario.html` | `docs/images/sandbox-scenario.png` | Betik çalıştırma sandbox senaryosu: Dört adımlı akış, iki rota arasındaki izolasyon farkları, varsayılan olarak kapalı olma ve güçlü izolasyon sorumluluk reddi |

```bash
cd docs/diagrams-src
# build.mjs ile aynı puppeteer.json dosyasını kullanır; ortam değişkeniyle de belirtilebilir:
PUPPETEER_CONFIG=./puppeteer.json node build-formal.mjs
# Yalnızca tek bir diyagramı yeniden üret:
node build-formal.mjs request-flow
```

- Çıktı PNG formatında olduğundan Gitee'nin SVG beyaz listesine takılmaz ve README içinde doğrudan `<img>` ile referans verilebilir; tıklandığında orijinal görseli açmak için README'de dış katmanı `<a href="...png">` ile sarın.
- Yazı tipleri `Segoe UI / Microsoft YaHei` düzenine göre dizilir; başka bir makinede yeniden oluştururken Çince yazı tipleri eksikse yedek yazı tipine geçilir (sayfa düzeni bozulmaz ancak harf biçimleri değişir), bu nedenle Windows üzerinde yeniden oluşturup görselleri doğrudan inceleyerek doğrulamanız önerilir.
- `docs/images/opensandbox-logo.svg`, açık kaynaklı [OpenSandbox](https://github.com/opensandbox-group/OpenSandbox) projesinin resmi logosudur (Apache-2.0) ve README / sandbox posteri / sandbox belgelerindeki atıflarda kullanılır; rengini değiştirmeyin veya kırpmayın.
- Diyagramları güncellerken yalnızca `formal/*.html` ve `formal/poster.css` dosyalarını değiştirin, PNG'leri doğrudan düzenlemeyin; değişiklikten sonra yeni PNG'leri birlikte commit edin ve README görsel kalite kapısı ile 1440 / 390 render kabul kontrollerini çalıştırın.
