[中文](README.md) | [English](README.en.md) | **Türkçe**

# SmartDock Veritabanı Temel Yapısı

Çalışır durumda bir SmartDock örneğini sıfırdan kurmak için **PostgreSQL 17** gereklidir (temel yapı PG 17'den dışa aktarılmıştır; ayrıca `pg_trgm` uzantısı gerekir ve `deploy/sql/initdb/00_extensions.sql` tarafından oluşturulur).

> Windows altında psql ile SQL çalıştırmadan önce `set PGCLIENTENCODING=UTF8` komutunu (veya Git Bash içinde `export` komutunu) çalıştırın;
> aksi takdirde psql, UTF-8 dosyalarını GBK kod sayfasıyla okur ve Çince karakterlerde rastgele kodlama hataları verir.

## Kurulum (Boş Veritabanına Tek Seferde Kurulum)

Sıfırdan kurulumlarda öncelikle depo kök dizinindeki [README](../../../../README.tr.md) dosyasının "Hızlı Başlangıç" bölümünü izleyin: `deploy/sql/initdb/` altındaki `00` uzantısını, `01..04`, `06/07` ve `08_migrations.sql` betiklerini çalıştırın (05 demo verisi varsayılan olarak atlanır). Bu dizindeki `01..07` yetkili temel kaynak olup `deploy/sql/initdb/` içindeki aynı adlı dosyalarla tutarlı tutulur.

Bu dizinden manuel kurulum yapacaksanız sıra aşağıdaki gibidir:

```bash
# Önce pg_trgm eklentisini oluşturun (doğrudan deploy/sql/initdb/00_extensions.sql çalıştırılabilir)
psql -d smartdock -f ../../../../deploy/sql/initdb/00_extensions.sql
psql -d smartdock -f 01_schema.sql      # İş tabloları + bağımsız agentscope şeması
psql -d smartdock -f 02_reference.sql   # Çatı ve alan referans verileri (menüler/sözlükler/model kataloğu/profil boyutları/risk kuralları...)
psql -d smartdock -f 03_identity.sql    # Sentetik kimlik bloğu (kiracı/birim/kullanıcı/rol/OSS/cüzdan)
psql -d smartdock -f 04_role_menu.sql   # Rol-menü bağlamaları
psql -d smartdock -f 06_profile_protocol.sql     # Profil protokolü ve yerleşik olay şemaları (yeniden çalıştırılabilir)
psql -d smartdock -f 07_analytics.sql            # Analiz merkezi: oturumlar/günlük özetler/huniler (yeniden çalıştırılabilir)
# 05_demo_data.optional.sql YALNIZCA demo verisi gerektiğinde çalıştırılır: 4 demo hesabı + 1 demo görevi; üretimde atlayın
psql -v ON_ERROR_STOP=1 -d smartdock -f ../../../../deploy/sql/initdb/08_migrations.sql
```

Notlar:

- 9. Parti (2026-11-21) itibarıyla `01..07` tam şemayı içerir (Analiz Merkezi / Profil / Otomasyon / Bellek vb. tüm tablolar dahildir) ve tablo kümesi `deploy/sql/verify-schema.sql` içindeki listeyle uyumludur.
- `08_migrations.sql`, `backend/script/sql/migration/*.sql` dosyalarının dosya adı sırasına göre birleştirilmiş sürümüdür; yeni bir temel kurulum üzerinde şu an tamamının idempotent no-op olması beklenir, ancak ileride eklenecek artımlı migrasyonların atlanmaması için yine de sırasıyla çalıştırılmalıdır.
- Kurulumdan sonra doğrulama kontrolünü çalıştırın (depo kök dizininde):

```bash
psql -U postgres -d smartdock -f deploy/sql/verify-schema.sql
```

0 satır çıktı = listedeki tüm tablolar eksiksizdir (tablo sayısı için bu belgede sabit bir sayı yazılmaz, söz konusu liste esas alınır). Gerçek tablo sayısı listedekinden fazla olabilir: migrasyonlarda otomatik oluşturulan yedek tablolar listede yer almaz.

## Mevcut Veritabanını Yükseltme

**Halihazırda veri içeren bir veritabanında temel kurulumu yeniden çalıştırmayın.** Yedek aldıktan sonra, `../migration/` altında son yükseltmeden bu yana eklenen artımlı betikleri **dosya adı tarih sırasına** göre çalıştırın (betikler idempotenttir, sırayla yeniden çalıştırılmaları da güvenlidir):

```bash
# Örnek: daha önce hiç artımlı taşıma çalıştırmamış eski bir veritabanında migration/ altındaki tüm betikleri dosya adı sırasıyla çalıştırın
for f in ../migration/*.sql; do
  psql -v ON_ERROR_STOP=1 -d smartdock -f "$f" || break
done
```

Eski adlandırmaya sahip mevcut veritabanlarını (tablo adlarında hâlâ `dcs_` öneki bulunanları) yükseltirken birleştirilmiş sürümü yeniden çalıştırmayın; bunun yerine `2026-11-21_b9_strip_dcs_prefix.sql` yolunu izleyin, ayrıntılar için bkz. [initdb açıklamaları](../../../../deploy/sql/initdb/README.tr.md).

Yükseltme betiklerinin büyük çoğunluğu yalnızca sütun/tablo/dizin/yetki ekler; dikkat edilmesi gereken veri temizleme istisnaları şunlardır:

- `2026-10-23_drop_external_collect.sql`, harici web sitesi entegrasyonuna ait iki tabloyu siler
  (`analytics_site` / `analytics_collect_log`; ilgili özellik 2026-10-23 tarihinde kullanımdan kaldırılmıştır,
  çalıştırmadan önce harici entegrasyon verilerine artık ihtiyaç duyulmadığını doğrulayın).
- `2026-10-30_drop_legacy_sys_notice_seed.sql`, çatıyla birlikte gelen 2018 tarihli iki demo duyurusunu siler
  (eşleşme koşulu: id 1/2 + varsayılan kiracı + başlıkta `2018-07-01` bulunması; kendi oluşturduğunuz duyurular etkilenmez)
  ve ilgili duyurusu artık mevcut olmayan sahipsiz okundu kayıtlarını temizler.
- `2026-10-30_assistant_title_fragment_cleanup.sql`, AI oturum başlıklarındaki JSON kalıntılarını NULL yapar
  (çalıştırmadan önce eşleşen satırların tamamını `dcs_assistant_conversation_title_bak_20261030` tablosuna yedekler).

## İlk Kurulum Hesapları

Üretim temel yapısı **önceden tanımlanmış hiçbir hesap içermez**. Boş veritabanı kurulumu tamamlandıktan sonra `/bootstrap` adresini açın (giriş sayfasına ilk ziyarette otomatik olarak buraya yönlendirilir),
ilk başlatma parolası `smartdock.bootstrap.token` / `SMARTDOCK_BOOTSTRAP_TOKEN` (uzunluk ≥ 16) ile ilk sorumlu hesabı oluşturun;
bu hesabın ilk girişte parolasını değiştirmesi zorunludur.

Demo hesapları (`admin` / `user001~user003`, varsayılan parola `admin123`) `05_demo_data.optional.sql` içindedir
ve varsayılan olarak yüklenmez; demo başlangıç verisi betikleri bu dört hesaba bağımlıdır.

## Rol Kümesi

- `1` Süper Yönetici (superadmin)
- `5` Üye (member): Yapılacaklar/Mesajlar/Kanban + AI Asistan grubu
- `6` Kiracı Yöneticisi (tenant_admin): Tüm Üye yetkileri + Görev Yönetimi/İnceleme Kuyruğu/Kullanıcı Profilleri
- `7` Dosya İnceleyici (file_reviewer): Dosya Güvenlik İncelemesi grubu

## Notlar

- Tüm kurum, kişi ve iletişim bilgileri **sentetik demo verileridir**; OSS anahtarları yer tutucudur.
- AI sağlayıcı entegrasyonu (`ai_provider_access` / `ai_config`) **başlangıç verisi içermez**; kurulumdan sonra
  Kurumsal Yönetim Paneli'nde "Platform Operasyonları → Platform Ayarları → AI Modelleri ve Anahtarları" ekranından kendi API Key bilginizi girin; web araması Key ayarı da `sys_config` üzerinden aynı şekilde kurulum sonrasında yapılandırılır.
- Uygulama başlangıcı için veritabanına yönelik ek gereksinim: `agentscope` şeması (01 içinde halihazırda oluşturulmuştur).
- Dosya görev dağılımı: bu dizindeki `01..07` + `05_demo_data.optional.sql` yetkili ana kaynaklardır; `deploy/sql/initdb/` ise ilk başlatma dağıtım paketidir (ek olarak bir `00_extensions.sql` ve birleştirilmiş migrasyon sürümü `08_migrations.sql` içerir). Her iki taraftaki `01..07`, `DeploySqlSyncTest` tarafından tutarlı tutulur.
