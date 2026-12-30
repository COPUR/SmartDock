[中文](README.md) | [English](README.en.md) | **Türkçe**

# initdb (İlk Başlatmada Otomatik Veritabanı Oluşturma)

`docker-entrypoint-initdb.d` yalnızca **veri dizini boş olduğunda** dosya adı sırasına göre bir kez çalıştırılır. Çalıştırma sırası dosya ön eklerini izler:

| Dosya | Kaynak | Açıklama |
|------|------|------|
| `00_extensions.sql` | Yeni yazıldı | `pg_trgm` |
| `01_schema.sql` | `backend/script/sql/baseline/` birebir kopyası | İş tabloları + `agentscope` şeması |
| `02..04` | Yukarıdakiyle aynı | Referans verileri / kimlik blokları / rol menüleri |
| `05_demo_data.optional.sql` | Yukarıdakiyle aynı | İsteğe bağlı demo verileri: dört demo hesabı (varsayılan parolalarla birlikte) ve bir demo görevi; **varsayılan olarak initdb içine bağlanmaz** (Compose bunu yalnızca `/opt/smartdock/demo/` konumuna bağlar), demo gerektiğinde manuel olarak `psql -f` çalıştırın |
| `06/07` | Yukarıdakiyle aynı | Profil protokolü / Analitik Merkezi |
| `08_migrations.sql` | `backend/script/sql/migration/*.sql` dosyalarının dosya adı sırasına göre birleştirilmiş hali (her dosyanın önünde bir ayırıcı satırla) | **Çalıştırılması zorunlu** |

## Ana Kaynak SQL ile Tutarlılığı Koruma

Bu dizin kopyalanarak oluşturulmuştur: 01..07 temel şemayı (baseline) kopyalar, 08 ise migrasyon dizininin birleştirilmiş halidir. Kopyalama sonrasında doğrulama yapılmazsa geride kalır—2026-12-06 tarihli gerçek testte,
o zamanki dağıtım paketindeki temel şemada ana kaynak SQL'e kıyasla 1 tablo (`ai_search_service`) eksikti, 08 dosyasında ise 5 migrasyon eksikti ve 95 satırlık elle yazılmış bir bölüm vardı:
bu kılavuza göre kurulum yapanlar eksik tablolu bir veritabanıyla başlıyor ve hata ancak arka uç o tabloya eriştiğinde ortaya çıkıyordu.

Bu tutarlılık arka uç testi `DeploySqlSyncTest` (`backend/ruoyi-admin/src/test/java/org/dromara/test/deploy/`) ile
sabitlenmiştir ve `local` grubunda her seferinde çalıştırılır. Test kırmızıya dönerse dağıtım paketi `backend/script/sql/` kaynağının gerisinde kalmış demektir: hata mesajında hangi dosyanın uyuşmadığı yazılır (08 için uyuşmayan ilk satır numarası da belirtilir).
Aşağıdaki üç kurala göre yeniden üretin ve **bu dizindeki başka hiçbir şeyi elle değiştirmeyin**:

- 01..07 = `backend/script/sql/baseline/` içindeki aynı adlı dosyaların birebir kopyası;
- 08 = mevcut dosya başlığı (olduğu gibi korunur) + dosya adı sırasına göre `backend/script/sql/migration/*.sql`, her birinin önüne bir satır
  `-- ===================== <dosya-adı> =====================` eklenerek birebir içeriği; ilk ayırıcı satırdan sonra tek bir fazladan karakter bile olmamalıdır—
  iki migrasyon arasına elle yazılmış bir bölüm sıkıştırmak veya sona ekleme yapmak da testi kırmızıya düşürür;
- `../verify-schema.sql` içindeki beklenen tablo listesi = 01 + 07 temel dosyalarında oluşturulan tüm tablolar.

## 08 Neden Çalıştırılmalı

Parti 9 (2026-11-21) itibarıyla baseline 01..07 zaten **tam yeni dünya yapısındadır** (Analitik Merkezi / Profil /
Otomasyon / Bellek vb. tüm tablolar dahil); bu nedenle bu dosyanın sıfırdan kurulan bir veritabanında tamamen idempotent bir no-op olması beklenir, ancak yine de iki işlevi korur:
(1) artımlı arşiv kaydı—tabloların, sütunların ve indekslerin adım adım nasıl evrildiğinin izlenebilir olması; (2) yeni adlandırmalı veritabanlarında yeniden oynatma doğrulaması—yeni baseline ile oluşturulan veritabanlarında dosyanın tamamı yeniden çalıştırılabilir (idempotent no-op beklenir); **eski adlandırmaya sahip mevcut veritabanlarında (tablo adlarında hâlâ dcs_ bulunanlarda) bu dosyayı yeniden çalıştırmayın**, yükseltmeler her zaman `2026-11-21_b9_strip_dcs_prefix.sql` üzerinden yapılmalıdır. Geçmiş migrasyonlardaki `dcs_` ön ekleri, Parti 9 ile birlikte topluca yeni adlara dönüştürülmüştür (özgün metinler için
git geçmişine bakın) ve böylece "yeni baseline + bu dosya" yeniden çalıştırmasının kendi içinde tutarlı olması sağlanmıştır; mevcut eski veritabanlarının yükseltmesi bu dosya üzerinden değil,
`2026-11-21_b9_strip_dcs_prefix.sql` üzerinden yapılır.

## Öz Kontrol

```bash
# Konteyner zaten çalışıyorsa
../scripts/verify-schema.sh
# Veya elle
docker compose exec -T postgres psql -U postgres -d smartdock -f - < ../sql/verify-schema.sql
```

`verify-schema.sql` çıktısının 0 satır olması = listedeki tüm tablolar eksiksiz mevcuttur (tablo sayısı dokümanda sabitlenmemiştir; `verify-schema.sql` içindeki liste esas alınır).
Gerçek tablo sayısı listedekinden fazla olacaktır: migrasyonların kendi oluşturduğu yedek tablolar listede yer almaz.

## ✅ Doğrulama Kaydı (2026-12-06, Resmi PostgreSQL 17 İmajında Sıfır Veritabanı)

Kullanıldıktan hemen sonra silinen iki tek kullanımlık veritabanı (`pgvector/pgvector:pg17`, PostgreSQL 17.11, hiçbir port dışarı açılmadan), her birine birer veritabanı başlatma betiği seti bağlandı:

- **Düzeltmeden önce (depodaki o zamanki dağıtım paketi)**: veritabanı oluşturma başarılı oldu, ancak `ai_search_service` tablosu yoktu—public şemasında 117 tablo.
- **Yeniden üretimden sonra**: `00..08` sırasıyla çalıştırıldı ve tamamı başarılı oldu; public 118 + agentscope 8; `verify-schema.sql` 0 satır döndürdü.
  Bu turda gerçekte eklenen tek tablo `ai_search_service` oldu (117 → 118). Dönüşüm / çalışma ortamına ait 4 tablo
  (`assistant_conversion_task` / `assistant_conversion_worker` / `assistant_conversion_setting` / `assistant_runtime_setting`)
  düzeltmeden önce de veritabanında mevcuttu, düzeltmeden sonra da kaldı—bu 4 tabloyu "bu sefer yeni eklenenler" olarak yorumlamayın. Ayrıca 08 dosyası 66 bölümden 71 bölüme tamamlandı (migrasyon dizinindeki mevcut dosyaların tamamı).

Eksik kalan o tablo ve atlanan migrasyonlar, yukarıdaki "Ana Kaynak SQL ile Tutarlılığı Koruma" bölümünün yazılış nedenidir.

## ✅ Doğrulama Kaydı (2026-11-21 Parti 9 Yeniden Üretimi, Yerel PG Sıfır Veritabanı)

`00..08` sırasıyla çalıştırıldı ve **tamamı sıfır çakışmayla başarılı oldu** (08 içinde toplam 559 ifade). `verify-schema.sql`
0 eksik satır döndürdü: beklenen 120 tablonun tamamı oluşturuldu. Tablo adı kalıntı kontrolü: `dcs_` ön ekli tablolar yalnızca beyaz listedeki
`dcs_changelog` + migrasyonların kendi oluşturduğu `dcs_assistant_conversation_title_bak_*` yedek tablolarından ibaret;
`sys_menu` yetki dizgileri/bileşenler/rotalar içinde `dcs:`/`dcs/` kalıntısı 0; `dcs_` dizileri (sequence) 0.

## ✅ Doğrulama Kaydı (2026-11-08, Yerel PG 17.10 Sıfır Veritabanı, Geçmiş Arşiv Kaydı)

`00..08` sırasıyla çalıştırıldı ve **tamamı sıfır çakışmayla başarılı oldu**. O dönemde temel şema anlık görüntüsünde batch10'a ait 4 tablo
(analytics_rebuild_log / analytics_replay_task / analytics_visitor_first_seen /
profile_event_archive) eksikti ve 08 ile tamamlanıyordu—bu eksiklik Parti 9 tam temel şemasından itibaren artık mevcut değildir.

## 08 Çalışırken Yarıda Hata Verirse (Teorik Olarak Artık Olmamalı)

initdb bir hatayla karşılaştığında durur ve **bir daha çalışmaz** (veri dizini artık boş değildir). Çözüm:

```bash
docker compose down
rm -rf ../data/postgres          # UYARI (VERİ KAYBI): YALNIZCA yeni başlatılmış boş veritabanını temizleyin; verisi olan bir sunucuda ASLA çalıştırmayın
# 08_migrations.sql dosyasını açın, hata veren ifadeyi yorum satırına alın (-- ile başlatın) ve yeniden deneyin
./scripts/deploy.sh
```

Her bir migrasyon aslen canlı veritabanında çalıştırılmış birebir metindir; hatalar genellikle "temel şema anlık görüntüsünün bu değişikliği zaten içeriyor olması" nedeniyle oluşan
yinelenen işlemlerden kaynaklanır—yalnızca ilgili ifadeyi yorum satırı haline getirin ve diğer ifadelere dokunmayın.

**Yalnızca sunucudaki kopyayı değiştirin, bu değişikliği depoya geri taşımayın**: depodaki 08 dosyası migrasyon diziniyle harfi harfine aynı olmalıdır (satır sonu farkları hariç); değişiklikleri depoya geri getirirseniz
`DeploySqlSyncTest` kırmızıya döner. Kalıcı çözüm, soruna yol açan migrasyon dosyasını düzeltmek ve yukarıdaki "Ana Kaynak SQL ile Tutarlılığı Koruma" bölümüne göre yeniden üretmektir.
