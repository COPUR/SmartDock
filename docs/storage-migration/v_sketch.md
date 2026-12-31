# SmartDock Storage Migration — v_sketch

Durum: **v_sketch** (owner lifecycle: v_sketch → v_draft → v0.1). Bu belge tasarım taslağıdır; kod, compose veya çalışan servis değiştirilmez.
Dil: Türkçe metin, teknik terimler İngilizce.
Kapsam değişikliği (owner): listedeki tüm hedefler first-class, seçilebilir backend olur. Tek bir hexagonal storage port korunur.
Son genişletme: bucket / purpose başına profile registry, bucket başına geçici migration port ve profile + key ile adres bağımsızlığı (bölüm 12).

## 0. Yönetici özeti

- SmartDock uygulama kodu MinIO SDK kullanmaz. Nesne depolama, AWS SDK for Java v2 S3 client üzerinden yapılır. Kod tarafındaki bağ zayıftır; "MinIO" adı çoğunlukla yorumlarda ve yapılandırma anahtarlarında geçer.
- Asıl MinIO bağımlılığı **operasyon katmanındadır**: compose servisi ve `pgsty/minio` image, `MINIO_*` env değişkenleri, `/minio/health/live` healthcheck, bucket oluşturma ve anonim okuma için `mc` istemcisi, `sys_oss_config.config_key = 'minio'` ve `sys_oss.service` varsayılanı `'minio'`.
- MinIO community edition upstream'i arşivlenmiştir (bakım modu Aralık 2025, Şubat 2026'da "no longer maintained", 25 Nisan 2026'da arşiv). Bu yüzden depolama backend'i değiştirilebilir olmalıdır.
- Öneri: tek `ObjectStoragePort`, tek S3-compatible adapter (AWS SDK v2), backend seçimi yapılandırma ile. **Varsayılan self-hosted backend: SeaweedFS.** RustFS, Garage, Ceph RGW, Silo (MinIO fork), MinIO ELS ve AWS S3 first-class seçeneklerdir. Geçiş süresince mevcut MinIO çalışmaya devam eder.
- Her backend için capability matrix tutulur (Object Lock, versioning, presign, multipart, bucket notifications, bucket policy / anonim okuma). Desteklenmeyen özellik graceful degrade edilir ve startup'ta WARN loglanır; mevcut SmartDock akışları bu özelliklerin hiçbirini zorunlu kullanmadığı için eksik capability startup'ı durdurmaz.

- Farklı bucket veya purpose'lar, isimli profile registry üzerinden aynı anda farklı backend'lerde yaşar. Bucket başına geçici migration decorator dual-write, read-through fallback, backfill ve tek ayarla rollback sağlar. Nesneler DB'de tam URL yerine profile + key olarak saklanır; mevcut full-URL kayıtları tek seferlik veri migrasyonuyla dönüştürülür (bölüm 12).

## 1. Denetim (audit)

Denetlenen kaynak: COPUR/SmartDock, `master` (commit b2a294b9).

### 1.1 Sayılar

| Ölçüm | Değer |
|---|---|
| "minio" geçen toplam satır (büyük/küçük harf duyarsız) | 281 |
| "minio" geçen dosya | 62 |
| Kod, deploy, script ve SQL içindeki "minio" geçişi | 166 |
| Doküman, README, diyagram ve NOTICE içindeki "minio" geçişi | 115 |
| MinIO SDK (`io.minio`) importu | 0 |
| MinIO Admin API çağrısı | 0 |
| Bucket notification, Object Lock, versioning kullanımı | 0 |

### 1.2 Kullanım envanteri ve sınıflandırma

| # | Yer | Kullanım | Sınıf |
|---|---|---|---|
| 1 | `backend/ruoyi-common/ruoyi-common-oss/.../core/OssClient.java` | `S3AsyncClient`, `S3TransferManager`, `S3Presigner`; upload (PutObject, büyük dosyada TransferManager multipart), download (GetObject), delete (DeleteObject), presigned GET/PUT, opsiyonel `Content-MD5`, path-style | Plain S3 API |
| 2 | Aynı dosya, 4 yorum | "MinIO" path-style ve URL üretimi açıklaması; davranış cloud olmayan her endpoint için genel | MinIO adlı, davranışı plain S3 |
| 3 | `OssFactory.java` | Yorum: configKey ile local/aliyun/MinIO seçimi, Redis cache | Yorum |
| 4 | `SysOssServiceImpl`, `FileGuardChecker*`, `FileGuardLog` | Yorum: "nesne MinIO'ya yazılmadan önce" | Yorum |
| 5 | `SysOssServiceImpl.matchingUrl` | `access_policy = private` ise 120 saniyelik presigned GET | Plain S3 API |
| 6 | `AccessPolicyType` | Canned ACL enum'ları; ACL satırları OssClient içinde yorum satırında, kullanılmıyor | Plain S3, pasif |
| 7 | `deploy/docker-compose.yml` | `minio` servisi, `pgsty/minio` digest-pinned image, `MINIO_ROOT_USER/PASSWORD`, 9000/9001 loopback portları, `./data/minio` volume | MinIO-specific (deploy) |
| 8 | `deploy/docker-compose.yml` healthcheck | `curl /minio/health/live` | MinIO-specific |
| 9 | `backend/script/docker/docker-compose.yml` | Geliştirme compose: `pgsty/minio`, `MINIO_COMPRESS*`, `MINIO_SERVER_URL`, `/root/.minio/` | MinIO-specific (deploy) |
| 10 | `deploy/.env.example` | `MINIO_IMAGE`, `MINIO_USER`, `MINIO_PASSWORD` | MinIO-specific (config) |
| 11 | `deploy/scripts/install.sh` | `mc alias set`, `mc mb --ignore-existing`, `mc anonymous set download`; `sys_oss_config` satırını `endpoint=minio:9000` ile günceller; `config_key='minio'` seed satırını bekler | `mc` MinIO-specific; bucket işlemleri S3 karşılığına çevrilebilir |
| 12 | `deploy/scripts/verify.sh` | `/minio/health/live`, `mc ls`, `mc cp` probe, `mc rm` cleanup, `config_key='minio'` sorgusu, `smartdock-minio` container adı | MinIO-specific |
| 13 | `deploy/scripts/deploy.sh` | `data/minio` dizini | MinIO adlı dizin |
| 14 | `deploy/frontend/nginx.conf` | `location /oss/` → `proxy_pass http://minio:9000/`, yalnız GET/HEAD/OPTIONS | Plain S3 (HTTP GET); upstream adı MinIO |
| 15 | `deploy/sql/initdb/01_schema.sql`, `backend/script/sql/baseline/01_schema.sql` | `sys_oss.service DEFAULT 'minio'` | MinIO adlı veri |
| 16 | `03_identity.sql` (iki kopya) | `sys_oss_config` seed: `config_key='minio'` | MinIO adlı veri |
| 17 | `scripts/test_check_container_digests.py` | Test fixture içinde minio image satırı | Test fixture |
| 18 | Frontend | "minio" geçen UI metni yok | — |
| 19 | Dokümanlar ve diyagramlar | README (tr/en/zh), deploy README, deploy kılavuzu, mimari diyagramlar | Doküman |

### 1.3 Bağlılık değerlendirmesi

- **Kod bağlılığı: düşük.** Domain ve servis katmanı `OssFactory` → `OssClient` üzerinden S3 API çağırır. `OssClient` zaten bir vendor SDK'sı değil, AWS S3 SDK kullanır; ancak kendisi somut sınıftır ve port arkasında değildir.
- **Operasyon bağlılığı: yüksek.** Kurulum, doğrulama, healthcheck ve bucket policy `mc` ve MinIO health endpoint'ine bağlıdır.
- **Veri bağlılığı: orta.** `sys_oss.service` ve `sys_oss_config.config_key` değeri `'minio'`dur; `sys_oss.url` tam URL olarak saklanır (`getUrl() + "/" + key`) ve silme sırasında `removeBaseUrl` bu URL'den base'i çıkarır. Public URL prefix'i değişirse eski kayıtların silinmesi bozulabilir.

### 1.4 Ana engeller

1. `mc` ile bucket oluşturma ve anonim okuma politikası: backend-neutral bir bootstrap gerekir (S3 `CreateBucket` + `PutBucketPolicy`). Garage bucket policy desteklemez.
2. `/minio/health/live` healthcheck: backend başına health endpoint gerekir; genel fallback olarak imzalı `HeadBucket` kullanılır; `/minio/health/live` yalnız MinIO uyumlu backend'lerde kullanılır.
3. Saklanan tam URL ve `config_key='minio'`: tek seferlik adres migrasyonu kayıtları profile + key'e dönüştürene kadar URL prefix'i (`/oss`) sabit tutulmalı; key adı geriye dönük uyumluluk için alias olarak kalmalı.
4. `pgsty/minio` image'ı MinIO fork soyundandır; geçiş boyunca desteklenir ama varsayılan olmaktan çıkar.
5. `backup.sh` varsayılan olarak yalnız veritabanını yedekler; nesne verisi ayrıca ele alınmalı.

## 2. Hedef mimari (HLD)

### 2.1 Hexagonal storage port

```mermaid
flowchart LR
  subgraph Domain
    SVC[SysOssService / Assistant / FileGuard]
  end
  SVC --> PORT[ObjectStoragePort]
  PORT --> ADP[S3CompatibleAdapter - AWS SDK v2]
  ADP --> CAP[StorageCapabilityRegistry]
  ADP --> SW[SeaweedFS - default]
  ADP --> RF[RustFS]
  ADP --> GA[Garage]
  ADP --> CE[Ceph RGW]
  ADP --> SI[Silo / MinIO fork]
  ADP --> ELS[MinIO ELS]
  ADP --> MI[MinIO - transition]
  ADP --> AWS[AWS S3]
```

Kurallar:
- Domain, servis ve controller katmanı AWS SDK veya vendor tiplerini import etmez. `software.amazon.awssdk` yalnız adapter paketinde bulunur.
- Tek port, tek S3 adapter. Backend farkları adapter içinde **capability profile** ve küçük bootstrap stratejileri ile çözülür; backend başına ayrı SDK eklenmez.
- ArchUnit kuralı: `..domain..` ve `..service..` paketleri `software.amazon.awssdk..` paketine bağımlı olamaz.

### 2.2 Port taslağı

```java
public interface ObjectStoragePort {
    StoredObject put(PutObjectCommand cmd);          // stream, length, contentType, optional md5
    ObjectStream get(ObjectRef ref);
    void delete(ObjectRef ref);
    boolean exists(ObjectRef ref);
    PresignedUrl presignGet(ObjectRef ref, Duration ttl);
    PresignedUrl presignPut(ObjectRef ref, Duration ttl, Map<String, String> metadata);
    String publicUrl(ObjectRef ref);
    StorageCapabilities capabilities();
    HealthStatus health();
}
```

`ObjectRef` = profile + key (+ opsiyonel versionId); adapter fiziksel bucket'ı binding'den çözer. DB'de tam URL saklanmaz (bölüm 12.3).

### 2.3 Backend seçimi (Twelve-Factor config)

| Anahtar | Anlam | Varsayılan |
|---|---|---|
| `SMARTDOCK_STORAGE_BACKEND` | `seaweedfs`, `rustfs`, `garage`, `ceph`, `silo`, `minio-els`, `minio`, `aws-s3` | `seaweedfs` (yeni kurulum); mevcut kurulumda `minio` |
| `sys_oss_config.endpoint`, `domain`, `bucket_name`, `access_key`, `secret_key`, `region`, `is_https` | Mevcut tablo; backend bağlantısı | değişmez |
| `SMARTDOCK_STORAGE_PATH_STYLE` | path-style erişim | `true` (AWS S3 hariç) |
| `SMARTDOCK_STORAGE_REQUIRED_CAPABILITIES` | Zorunlu capability listesi | boş |

Mevcut `config_key='minio'` satırı korunur ve seçilen backend'e işaret eder; yeni kurulumda ek olarak `storage` anahtarı eklenebilir, `minio` alias olarak kalır.

Bu anahtarlar varsayılan profile'ı tanımlar. Birden fazla bucket veya purpose için bölüm 12.1'deki profile registry kullanılır.

### 2.4 Capability modeli ve graceful degradation

`StorageCapabilities`: `objectLock`, `versioning`, `presignGet`, `presignPut`, `multipart`, `bucketNotifications`, `bucketPolicy`, `anonymousRead`.

- Startup'ta adapter seçilen backend'in profilini yükler ve mümkünse canlı probe yapar (ör. `GetBucketVersioning`, `GetObjectLockConfiguration`).
- Desteklenmeyen ve **kullanılmayan** özellik: WARN log + health/info çıktısında capability listesi.
- Desteklenmeyen ve **istenen** özellik (`SMARTDOCK_STORAGE_REQUIRED_CAPABILITIES` içinde): startup fail-fast, açık hata mesajı.
- Runtime çağrısı desteklenmeyen özelliği isterse `UnsupportedCapabilityException` döner; çağıran taraf tanımlı fallback uygular.
- Örnek: Garage seçiliyse startup "Garage: Object Lock ve versioning desteklenmiyor; bucket policy yok" WARN verir. `access_policy=private` ise presigned GET kullanılır; public anonim okuma istenirse bootstrap bucket policy yerine Garage'ın website/anonim erişim yöntemi veya backend üzerinden proxy okuma önerilir (v_draft'ta karar).
- `multipart` desteklenmiyorsa tek parça PutObject'e düşülür (boyut sınırı backend'e göre).

## 3. Backend ve capability matrix

Kaynaklar: proje dokümantasyonu ve lisans dosyaları (web ile hızlı doğrulama, 31 Aralık 2026). Benchmark sayısı verilmez; performans karşılaştırması yapılmadı.

| Backend | Lisans | Rol | Object Lock | Versioning | Presign | Multipart | Bucket notifications | Bucket policy / anonim okuma |
|---|---|---|---|---|---|---|---|---|
| SeaweedFS | Apache-2.0 (GitHub license API) | **Varsayılan self-hosted** | Var (S3 Object Lock API) | Var | Var | Var | Var (4.57+; webhook, Kafka, SQS, Pub/Sub hedefleri) | Var (bucket policy; anonim Read/List) |
| RustFS | Apache-2.0 (GitHub license API) | Alternatif self-hosted | Var (dokümante) | Var (dokümante) | Doğrulanmadı (contract test) | Doğrulanmadı (contract test) | Var (webhook, Kafka vb.; SNS/Lambda yok) | Var (anonim indirme için bucket policy) |
| Garage | AGPL-3.0 | First-class, hafif | Yok | Yok | Var | Var | Yok | Yok (kendi key-başına-bucket izin modeli) |
| Ceph RGW | LGPL-2.1 / LGPL-3.0 (COPYING) | First-class, çok düğümlü kurumsal; işletim maliyeti yüksek | Var | Var | Var | Var | Var | Var |
| Silo (MinIO fork, pgsty) | AGPL-3.0 | First-class, MinIO semantiği isteyenler | MinIO ile aynı beklenir; doğrulanmadı | MinIO ile aynı beklenir; doğrulanmadı | Beklenir | Beklenir | Beklenir | Beklenir |
| MinIO ELS (TuxCare, Docker ELS) | AGPL-3.0 tabanlı, ticari destek | First-class, kısa vadeli köprü | MinIO ile aynı beklenir | MinIO ile aynı beklenir | Beklenir | Beklenir | Beklenir | Beklenir |
| MinIO (mevcut `pgsty/minio`) | AGPL-3.0 | Geçiş süresince desteklenir | Var | Var | Var | Var | Var | Var |
| AWS S3 | Ticari servis | First-class bulut | Var | Var | Var | Var | Var | Var (Block Public Access ayarlarına bağlı) |

SmartDock'un bugün gerçekten kullandığı özellikler: PutObject, GetObject, DeleteObject, presigned GET (yalnız private policy), path-style, anonim GET (public policy, nginx `/oss/` üzerinden), bucket oluşturma ve anonim okuma politikası. Object Lock, versioning ve bucket notifications bugün kullanılmıyor; bu yüzden Garage eksikleri mevcut akışları bozmaz, yalnız gelecekteki immutable backup / audit senaryolarını sınırlar.

### 3.1 Neden SeaweedFS varsayılan

- Apache-2.0, aktif upstream.
- SmartDock'un kullandığı tüm S3 işlemleri ve anonim okuma için bucket policy dokümante.
- Object Lock, versioning ve bucket notifications mevcut; ileride immutable saklama gerekirse backend değişmeden açılabilir.
- Tek düğüm başlangıç seçeneği var; mevcut tek sunuculu compose yığınına uyar.
- RustFS Apache-2.0 ve güçlü alternatif; 1.0 GA duyurulmuş olsa da bazı presign/multipart ayrıntıları bu taslakta doğrulanmadı, bu yüzden alternatif olarak konumlanır.

## 4. Veri taşıma yolu (migration)

Varsayılan yöntem bölüm 12.2'deki bucket başına geçici migration port'tur. Aşağıdaki bakım pencereli akış alternatif olarak korunur.

1. **Hazırlık:** hedef backend compose profile ile ayağa kaldırılır; bucket oluşturulur; capability probe çalışır.
2. **İlk kopya (yazma açık):** `rclone sync source:smartdock target:smartdock --checksum --transfers N`. Kaynak ve hedef rclone S3 remote olarak tanımlanır (`provider = Other` veya uygun provider).
3. **Artımlı kopya:** kesme öncesi tekrar `rclone sync` ile fark kapatılır.
4. **Kısa yazma dondurma:** yükleme endpoint'i bakım moduna alınır veya yazmalar geçici reddedilir; son `rclone sync`.
5. **Doğrulama:**
   - nesne sayısı ve toplam boyut eşitliği,
   - `rclone check source:smartdock target:smartdock --checksum` farkı 0,
   - `sys_oss` kayıtlarındaki her key hedefte var (DB ↔ bucket mutabakatı),
   - örneklem SHA-256 karşılaştırması,
   - uygulama smoke: yükleme, indirme, `/oss/` anonim okuma, private presigned GET, silme, AI assistant metin çıkarma.
6. **Cutover:** `sys_oss_config.endpoint` hedefe çevrilir, Redis OSS config cache temizlenir, nginx `/oss/` upstream hedefe çevrilir. Public URL prefix `/oss` değişmez.
7. **Gözlem penceresi:** kaynak salt okunur tutulur (öneri: en az 7 gün).
8. **Rollback:** `sys_oss_config.endpoint` ve nginx upstream kaynağa geri alınır, cache temizlenir. Gözlem penceresinde hedefe yazılan yeni nesneler `rclone copy target: source:` ile geri taşınır ve `rclone check` ile doğrulanır. Kaynak veri gözlem penceresi bitmeden silinmez.

## 5. Test kapsamı planı

| Katman | Ne zaman | Kapsam |
|---|---|---|
| Unit | Her PR | Port sözleşmesi, capability registry, degradation kararları, URL üretimi |
| ArchUnit | Her PR | Domain/service → AWS SDK bağımlılığı yok |
| Compose profile | Yerel ve nightly | Backend başına profile: `storage-seaweedfs` (default), `storage-rustfs`, `storage-garage`, `storage-ceph`, `storage-silo`, `storage-minio-els`, `storage-minio`, `storage-aws-s3` (AWS için gerçek hesap yerine yalnız config doğrulaması veya S3 mock; maliyet oluşturmaz) |
| Per-PR contract | Her PR | Ucuz S3 contract test suite, yalnız **SeaweedFS** container'ına karşı: put/get/delete, presigned GET, multipart, path-style, anonim okuma, Content-MD5 |
| Nightly contract matrix | Gecelik | Aynı contract suite tüm backend'lere karşı; Ceph tek düğümlü demo container ile (`ceph/demo` benzeri) |
| Capability tests | Gecelik | Matrix'teki her capability için beklenen destek/eksik; eksik capability'nin WARN ve fallback davranışı |
| Migration tests | Gecelik | MinIO → SeaweedFS rclone sync, check, rollback tatbikatı, küçük veri seti |
| Esneklik testleri | Her PR (unit + SeaweedFS) ve nightly matrix | Aynı anda birden fazla profile; startup capability validation; dual-write hata politikaları; tombstone yarışları; read fallback ve copy-on-read; rclone ve internal backfill; per-bucket cutover ve rollback; nginx üzerinden migration okuması; adres migrasyonunun tekrar çalıştırılması ve karantina |
| Journey | Nightly / release | Gerçek UI üzerinden yükleme, indirme, silme; Türkçe arayüz dahil |

Tüm image'lar digest ile sabitlenir (mevcut digest lint gate). CI ücretsiz ve public repo uyumlu kalır; per-PR contract suite yalnız SeaweedFS'e karşı çalışır; diğer backend'ler nightly matrix'te test edilir.

## 6. Gherkin senaryoları

```gherkin
Feature: Vendor-neutral object storage for SmartDock

  Scenario: Default backend is SeaweedFS on a new installation
    Given a new SmartDock installation without SMARTDOCK_STORAGE_BACKEND
    When the stack starts with the default storage profile
    Then the object storage backend is SeaweedFS
    And attachment upload, download and delete succeed

  Scenario Outline: Every listed backend is selectable
    Given SMARTDOCK_STORAGE_BACKEND is "<backend>"
    When the storage contract suite runs
    Then put, get, delete and presigned GET succeed
    And the domain layer has no dependency on a vendor SDK

    Examples:
      | backend   |
      | seaweedfs |
      | rustfs    |
      | garage    |
      | ceph      |
      | silo      |
      | minio-els |
      | minio     |
      | aws-s3    |

  Scenario: Existing MinIO deployment keeps working during transition
    Given an existing installation with config_key "minio" and MinIO data
    When SmartDock is upgraded with the storage port
    Then SMARTDOCK_STORAGE_BACKEND resolves to "minio"
    And existing attachment URLs under "/oss" still open

  Scenario: Unsupported capability degrades with a startup warning
    Given SMARTDOCK_STORAGE_BACKEND is "garage"
    And Object Lock is not listed in SMARTDOCK_STORAGE_REQUIRED_CAPABILITIES
    When the backend starts
    Then a WARN log states that Object Lock and versioning are unsupported
    And startup succeeds

  Scenario: Required unsupported capability fails fast
    Given SMARTDOCK_STORAGE_BACKEND is "garage"
    And SMARTDOCK_STORAGE_REQUIRED_CAPABILITIES contains "objectLock"
    When the backend starts
    Then startup fails with an explicit unsupported capability error

  Scenario: Private bucket uses presigned GET on every backend
    Given sys_oss_config access_policy is private
    When an attachment URL is returned
    Then the URL is a presigned GET URL valid for 120 seconds

  Scenario: Anonymous read through the nginx proxy
    Given sys_oss_config access_policy is public
    And the backend supports anonymous read
    When a browser requests "/oss/smartdock/<key>"
    Then the object is returned without credentials

  Scenario: Bootstrap does not depend on the mc client
    Given any selectable backend
    When the install script provisions the bucket
    Then the bucket is created through the S3 API or a backend-neutral tool
    And the anonymous read policy is applied only if the backend supports bucket policies

  Scenario: Health check is backend-neutral
    Given any selectable backend
    When verify runs
    Then storage health is checked without calling "/minio/health/live" unless the backend is MinIO-compatible

  Scenario: Migration with verification
    Given MinIO holds the smartdock bucket and SeaweedFS is the target
    When rclone sync and the final sync after write freeze complete
    Then rclone check reports zero differences
    And every key referenced by sys_oss exists on the target

  Scenario: Rollback after cutover
    Given cutover to SeaweedFS happened and new objects were written
    When rollback is executed within the observation window
    Then endpoint and nginx upstream point back to the source
    And objects written after cutover are copied back and verified

  Scenario: Per-PR contract test stays cheap
    Given a pull request that changes storage code
    When PR CI runs
    Then the S3 contract suite runs only against SeaweedFS

  Scenario: Nightly matrix covers all backends
    Given the nightly schedule
    When the contract matrix runs
    Then every selectable backend is tested
    And Ceph runs on a single-node demo container
```

```gherkin
Feature: Per-bucket storage profiles

  Scenario: Different buckets use different backends at the same time
    Given the profile "main" uses SeaweedFS and the profile "media" uses RustFS
    And the profile "backup-secure" uses AWS S3
    And "attachments" maps to "main", "avatars" maps to "media" and "backups" maps to "backup-secure"
    When a user uploads an attachment and an avatar and a backup is written
    Then the attachment is stored in SeaweedFS
    And the avatar is stored in RustFS
    And the backup is stored in AWS S3

  Scenario: Profile validation fails when a required capability is missing
    Given a Garage profile requires Object Lock and versioning
    When SmartDock starts
    Then startup fails with the profile name and the missing capabilities

  Scenario: Existing installation gets a default profile
    Given an existing installation with only the "minio" sys_oss_config row and no profile registry
    When SmartDock starts
    Then a default profile is created from that row
    And existing attachments, avatars and their URLs keep working

  Scenario: Unresolvable credential reference stops startup
    Given a profile refers to a credential reference that cannot be resolved
    When SmartDock starts
    Then startup fails without exposing any secret in the logs

  Scenario: Unknown purpose does not cross tenants
    Given a tenant has no binding for a bucket and no default binding
    When that tenant writes to the bucket
    Then the write is rejected
    And no other tenant's profile is used
```

```gherkin
Feature: Temporary migration port per bucket

  Background:
    Given the "attachments" bucket has a migration port from the old profile to the new profile
    And the "avatars" bucket uses its own profile without migration

  Scenario: Dual-write reaches both profiles
    When a user uploads an object to "attachments"
    Then the object is written to the old profile and the new profile
    And the "avatars" bucket is unchanged

  Scenario: Secondary write failure is repaired asynchronously
    Given the secondary failure policy is "async-repair"
    And the new profile rejects writes
    When a user uploads an object to "attachments"
    Then the upload succeeds on the old profile
    And a repair entry is recorded
    And cutover of "attachments" is blocked until the repair succeeds

  Scenario: Strict secondary write failure is reported
    Given the secondary failure policy is "strict"
    And the new profile rejects writes
    When a user uploads an object to "attachments"
    Then the user receives an error
    And the journal records the incomplete operation for reconciliation

  Scenario: Read-through fallback optionally copies on read
    Given an object exists only in the old profile
    And copy on read is enabled
    When the object is read
    Then the new profile is tried first
    And the object is returned from the old profile
    And the object is copied to the new profile after checksum verification

  Scenario: Deleted objects do not reappear
    Given an object exists in the old profile and the new profile
    When the object is deleted during dual-write
    Then a tombstone is recorded and the object is deleted from both profiles
    And a later backfill, retry or copy on read does not recreate the object
    And reading the object returns not found

  Scenario: Repeated and stale operations are idempotent
    Given a put operation with an operation id has been applied
    When the same operation is retried
    Then both profiles still contain exactly one current object
    And an older generation does not overwrite a newer one

  Scenario Outline: Background backfill verifies checksums
    Given objects exist in the old profile
    When the background backfill runs with "<copier>"
    Then the objects are copied to the new profile
    And every copied object is verified with SHA-256
    And the operation resumes from its checkpoint after an interruption

    Examples:
      | copier          |
      | rclone          |
      | internal copier |

  Scenario: Cutover happens per bucket after green verification
    Given verification for "attachments" has zero checksum differences and zero pending repairs
    When the operator cuts over "attachments"
    Then new writes for "attachments" use the new profile as primary
    And the old profile remains a secondary mirror during the observation window
    And after the observation window the migration port is removed
    And "attachments" uses only the new profile

  Scenario: Cutover is blocked by a checksum mismatch
    Given verification for "attachments" finds a checksum mismatch
    When the operator requests cutover
    Then cutover is rejected
    And the old profile remains primary

  Scenario: One setting rolls back a bucket migration
    Given "attachments" has been cut over and new objects were written and others deleted
    When the operator sets the migration direction of "attachments" to "rollback"
    Then reads and writes for "attachments" use the old profile as primary
    And objects written after cutover are still readable
    And deleted objects remain deleted
```

```gherkin
Feature: Address-independent object references

  Scenario: New objects are stored as profile and key
    When a user uploads a file
    Then the record stores the profile name and the object key
    And the API returns a URL generated from the active profile

  Scenario: Changing the public URL does not break deletion
    Given an object is stored as profile and key
    And the public base URL of the profile changes
    When the user deletes the object
    Then the object is deleted from storage by its profile and key

  Scenario: One-time migration converts existing full URLs
    Given sys_oss contains records with full URLs under current and previous public base URLs
    When the one-time address migration runs
    Then every recognized record stores the matching profile and object key
    And running the migration again changes no record
    And existing API responses still return working URLs

  Scenario: Unrecognized or conflicting URLs are quarantined
    Given a record whose stored URL conflicts with its file name
    When the one-time address migration runs
    Then the record is quarantined with its original values unchanged
    And deleting that record is refused until it is resolved
    And the legacy URL column is not cleared

  Scenario: External URLs are preserved
    Given a record contains an external URL that does not belong to SmartDock storage
    When the one-time address migration runs
    Then the external URL is preserved and marked as external
```

## 7. Uygulama tasarımı (implementation design)

### 7.1 Modüller

- `ruoyi-common-oss` içinde yeni paketler:
  - `...oss.port`: `ObjectStoragePort`, `ObjectRef`, `StoredObject`, `StorageCapabilities`.
  - `...oss.adapter.s3`: `S3CompatibleAdapter` (mevcut `OssClient` mantığı buraya taşınır), `S3ClientFactory`.
  - `...oss.capability`: `StorageCapabilityRegistry`, backend profilleri (statik tablo + opsiyonel canlı probe), startup reporter.
  - `...oss.profile`: `StorageProfileRegistry`, `StorageBindingRegistry`, credential referansı çözümü ve startup validation.
  - `...oss.migration`: `MigratingObjectStorage` decorator, journal, tombstone, backfill, cutover ve rollback.
  - `...oss.address`: profile + key çözümleme, dinamik URL üretimi ve tek seferlik adres migrasyonu.
  - `...oss.bootstrap`: bucket oluşturma ve policy uygulama; `mc` yerine S3 API.
- `OssFactory` port döndürür; mevcut çağıranlar (`SysOssServiceImpl`, `OssTextExtractor`) kademeli olarak porta geçer. Geçişte `OssClient` facade olarak kalabilir.

### 7.2 Deploy

- `deploy/docker-compose.yml`: storage servisi profile'lara ayrılır; `objectstore` ortak servis adı ve network alias, nginx upstream `objectstore:9000` (backend portları farklıysa profile içinde eşlenir).
- Backend-neutral bootstrap container veya script: S3 `CreateBucket`, gerekiyorsa `PutBucketPolicy` (anonim `s3:GetObject`).
- Healthcheck backend profilinden gelir.
- Env adları: `MINIO_USER/PASSWORD` geriye dönük okunur, yeni adlar `STORAGE_ACCESS_KEY/SECRET_KEY`.

### 7.3 Veri uyumluluğu

- `sys_oss.service` ve `config_key='minio'` değerleri legacy alias olarak kalır; canonical adres `sys_oss.storage_profile` + `sys_oss.object_key` olur.
- Eski `/oss/smartdock/<key>` public URL'leri korunur; yeni URL'ler request anında aktif profile'dan üretilir.
- Mevcut full-URL kayıtları bölüm 12.3'teki tek seferlik veri migrasyonuyla dönüştürülür. Silme yalnız profile + key ile yapılır; `removeBaseUrl` kaldırılır.

### 7.4 İş bölümü (SMD kartları)

| Kart | İçerik |
|---|---|
| A | Hexagonal `ObjectStoragePort` + S3-compatible adapter + capability registry + ArchUnit |
| B | SeaweedFS (default) ve RustFS backend profilleri, compose profile, bootstrap |
| C | Garage ve Ceph RGW backend profilleri, degradation ve startup uyarıları |
| D | MinIO geçiş profili, Silo ve MinIO ELS profilleri, AWS S3 profili |
| E | Migration tooling: rclone sync, doğrulama, cutover, rollback |
| F | Test matrix: per-PR SeaweedFS contract, nightly tüm backend matrix, Ceph demo container |
| G | Storage profile registry ve bucket / purpose binding (12.1); A'ya bağlı |
| H | Bucket başına geçici migration port (12.2); G'ye bağlı; E'nin ortak rclone ve doğrulama araçlarını kullanır |
| I | Profile + key adresleme ve tek seferlik full-URL migrasyonu (12.3); G'ye bağlı |

G, H ve I kendi acceptance testlerini içerir; F mevcut ortak contract matrix'i sağlar ve bu testleri yeniden yazmaz. Kartlar stalled backlog önceliklerinin arkasında sırada bekler.

## 8. İstisna listesi (exception list)

| # | İstisna | Etki | Plan |
|---|---|---|---|
| E1 | Garage bucket policy ve ACL desteklemez | Public anonim `/oss/` okuma doğrudan kurulamaz | Private policy + presigned GET veya backend üzerinden kimlikli proxy; v_draft'ta karar |
| E2 | Garage Object Lock ve versioning yok | Immutable saklama yok | WARN; zorunlu ise fail-fast |
| E3 | Garage bucket notifications yok | Olay tabanlı işleme yok | Bugün kullanılmıyor; WARN |
| E4 | Ceph RGW tek düğümde işletim yükü | Kaynak tüketimi | Yalnız demo container ile test; üretim için çok düğüm önerilir |
| E5 | Silo / MinIO ELS capability ayrıntıları doğrulanmadı | Matrix hücreleri varsayım | Nightly matrix ile doğrulanır |
| E6 | RustFS presign ve multipart ayrıntıları doğrulanmadı | Matrix hücreleri eksik | Contract test ile doğrulanır |
| E7 | AWS S3 Block Public Access | Anonim okuma engellenebilir | CloudFront veya presigned GET; public bucket varsayılmaz |
| E8 | Presigned URL ve nginx `/oss/` Host başlığı | İmza uyuşmazlığı riski | Contract test'te proxy arkasında presign senaryosu |
| E9 | Saklanan tam URL | Domain değişirse silme bozulabilir | Bölüm 12.3'teki tek seferlik veri migrasyonu; sonrasında silme yalnız profile + key ile |
| E10 | AGPL lisanslı backend'ler (Garage, Silo, MinIO) | Ağ üzerinden servis lisans yükümlülüğü | Değiştirilmeden ayrı container olarak çalıştırılır; hukuk değerlendirmesi owner'a bırakılır |
| E11 | `Content-MD5` başlığı | Bazı backend'lerde farklı davranış | Contract test'e dahil |
| E12 | Registry'de bilinmeyen profile referansı, yinelenen ad veya çözülemeyen credential referansı | Yanlış backend'e yazma veya credential sızıntısı riski | Startup fail-fast; runtime değişikliğinde eski snapshot korunur; log'da yalnız referans adı |
| E13 | Profile'ın zorunlu capability'si capability matrix ile uyumsuz | Ör. Garage'a immutable backup yazılması | Startup fail-fast; isimsiz varsayılan profile'a sessiz düşme yok |
| E14 | Aynı binding'in iki tenant'ta çakışması veya eşleşmeyen binding | Tenant'lar arası veri erişimi riski | Tenant kapsamlı çözümleme; eşleşme yoksa istek reddedilir |
| E15 | Bir profile'ın backend'i startup'ta erişilemiyor | O profile'a bağlı bucket'lar kullanılamaz | Capability matrix ile statik doğrulama yapılır; health degraded olur, diğer bucket'lar çalışmaya devam eder; bağlanınca capability probe tekrarlanır |
| E16 | Dual-write sırasında secondary write hatası | İki profile arasında geçici fark | `async-repair` veya `strict`; repair bitmeden cutover yok |
| E17 | Delete ile backfill veya copy-on-read yarışı | Silinen nesnenin geri gelmesi | Tombstone ve generation kontrolü; son doğrulamada tombstone ihlali 0 |
| E18 | Migration sırasında presigned PUT | Yazma decorator'ı atlar | Migration süresince o bucket için presigned PUT kapalı |
| E19 | Migration sırasında nginx üzerinden doğrudan okuma | Henüz kopyalanmamış nesne 404 döner veya silinen nesne görünür | Migration aktif bucket'ta nginx okumayı decorator'a yönlendirir |
| E20 | Aynı mantıksal bucket için ikinci migration isteği | İç içe decorator ve tutarsızlık | Reddedilir; mevcut decorator kaldırılmadan yenisi açılmaz |
| E21 | Harici rclone kopyası ile canlı yazma yarışı | Eski içeriğin hedefe yazılması | `--ignore-existing`, journal reconciliation, cutover öncesi kısa write pause |
| E22 | Gözlem penceresi bittikten sonra geri dönüş isteği | Decorator kaldırıldığı için tek ayarla rollback mümkün değil | Bölüm 4'teki doğrulamalı ters kopya ile yeni bir migration başlatılır |
| E23 | Adres migrasyonunda tanınmayan veya belirsiz URL | Kayıt yanlış nesneye bağlanabilir | Karantina; operatör geçmiş base URL ekler ve migrasyonu tekrar çalıştırır |
| E24 | `sys_oss.url` ile `file_name` çelişkisi | Yanlış nesnenin silinmesi | Karantina; çözülene kadar silme reddedilir |
| E25 | SmartDock'a ait olmayan harici URL | Harici bağlantı kaybolabilir | Olduğu gibi korunur ve harici olarak işaretlenir |
| E26 | Adres migrasyonu yarıda kesilmesi | Kısmen dönüştürülmüş kayıtlar | Yalnız boş yeni kolonlar işlenir; kaldığı yerden devam eder |

## 9. Kurtarma (recovery)

- **Cutover hatası:** endpoint ve nginx upstream kaynağa döner; Redis OSS config cache temizlenir; smoke testi tekrarlanır.
- **Doğrulama farkı:** cutover yapılmaz; `rclone sync` tekrarlanır; fark kalan nesneler listelenir ve debt olarak kaydedilir.
- **Hedef backend arızası:** gözlem penceresinde kaynak salt okunur hazırdır; rollback uygulanır.
- **Yanlış capability profili:** profil statik tabloya döner; probe sonucu ile tablo çelişirse WARN ve tablo öncelikli, nightly matrix düzeltir.
- **Veri kaybı riski:** taşıma öncesi kaynak bucket yedeği (rclone veya volume snapshot) alınır; kaynak gözlem penceresi bitmeden silinmez.
- **Bootstrap hatası:** bucket yoksa uygulama startup'ta açık hata verir; yükleme sessizce kaybolmaz.

- **Geçersiz registry değişikliği:** yeni snapshot reddedilir; son geçerli snapshot kullanılmaya devam eder.
- **Migration sırasında primary arızası:** `direction=rollback` ile bucket eski profile'a döner; journal ve tombstone'lar korunur.
- **Backfill kesintisi:** checkpoint'ten devam edilir; dual-write açık kalır.
- **Adres migrasyonu hatası:** işlem durdurulur; legacy mapping tablosu veya DB yedeği ile orijinal değerler geri yüklenir. Contract adımından önce legacy `url` alanı korunur.

## 10. CoE eşikleri (Center of Excellence thresholds)

| Metrik | Eşik | Aşılırsa |
|---|---|---|
| Contract suite geçiş oranı (backend başına) | %100 | Backend "desteklenmiyor" işaretlenir, debt açılır |
| Per-PR SeaweedFS contract süresi | ≤ 5 dakika | Suite sadeleştirilir |
| Nightly matrix toplam süresi | ≤ 45 dakika | Paralellik veya Ceph demo ayarı gözden geçirilir |
| Migration `rclone check` farkı | 0 | Cutover engellenir |
| DB ↔ bucket mutabakat eksik key | 0 | Cutover engellenir |
| Cutover sonrası ek hata oranı (upload/download 5xx) | < %0,5 ve kaynak baseline'ından yüksek değil | Rollback değerlendirilir |
| Rollback süresi | ≤ 15 dakika | Runbook iyileştirilir |
| Domain/service → AWS SDK bağımlılığı (ArchUnit) | 0 | PR reddedilir |
| Desteklenmeyen capability için startup WARN | %100 görünür | Debt |
| Test coverage (değişen modül) | ≥ %85 | PR reddedilir |
| Registry'de startup validation'dan geçen profile ve binding | %100 | Startup fail-fast |
| Dual-write secondary hata oranı (bucket başına, 15 dk) | < %1 | Uyarı, debt; cutover engellenir |
| Bekleyen repair sayısı, cutover anında | 0 | Cutover engellenir |
| En eski bekleyen repair yaşı | ≤ 30 dakika | Operatör uyarısı |
| Dual-write ek yazma latency (p95) | baseline'a göre ≤ %50 artış | Backfill paralelliği azaltılır |
| Tombstone ihlali (silinen nesnenin yeniden görünmesi) | 0 | Cutover engellenir, rollback değerlendirilir |
| Final doğrulamada SHA-256 farkı | 0 | Cutover engellenir |
| Cutover sonrası 24 saatte fallback okuma oranı | < %0,1 | Reconciliation çalıştırılır |
| Tek ayarla migration rollback süresi | ≤ 1 dakika (repair kuyruğu boşsa) | Runbook iyileştirilir |
| Legacy full-URL ile kalan yönetilen kayıt (contract öncesi) | 0 | Contract adımı engellenir |
| Adres migrasyonu karantina kaydı | 0 | Contract adımı engellenir |

## 11. Doğrulanamayanlar

- Silo ve MinIO ELS için Object Lock, versioning, presign, multipart ve notification desteği ayrıca doğrulanmadı; MinIO ile aynı kabul edildi.
- RustFS presign ve multipart ayrıntıları doğrulanmadı.
- Hiçbir backend için performans ölçümü yapılmadı.
- Ceph tek düğümlü demo container'ın güncel image adı ve kaynak ihtiyacı doğrulanmadı.
- Canlı SmartDock kurulumundaki nesne sayısı ve veri boyutu ölçülmedi.

## 12. Esnek depolama: profile registry, geçici migration port ve adres bağımsızlığı

Bu bölüm owner'ın sonraki gereksinimini ekler. Çelişki durumunda bu bölüm önceki bölümlerden önceliklidir. Tek hexagonal `ObjectStoragePort` arayüzü ve tek S3-compatible adapter değişmez; her profile bu arayüzün ayrı bir instance'ıdır.

### 12.1 Bucket / purpose başına storage profile registry

`StorageProfileRegistry`, isimli ve tenant kapsamlı profile'ları tutar. Her profile şu alanları içerir:

| Alan | Açıklama |
|---|---|
| `name` | Tenant içinde değişmeyen benzersiz profile adı (ör. `main`, `media`, `backup-secure`) |
| `backend` | Bölüm 3'teki backend'lerden biri; varsayılan `seaweedfs` |
| `endpoint` | S3 endpoint; AWS S3 için region'dan türetilebilir |
| `credentialRef` | Secret store veya env değişkenine referans; credential'ın kendisi config dosyasına, DB'ye veya log'a yazılmaz |
| `region` | İmzalama region'ı |
| `pathStyle` | Self-hosted backend'lerde `true`, AWS S3'te varsayılan `false` |
| `requiredCapabilities` | Zorunlu capability listesi (ör. backups için `objectLock`, `versioning`) |
| `publicBaseUrl`, `accessPolicy` | URL üretimi ve erişim politikası |

`StorageBindingRegistry`, her bucket veya purpose'u bir profile ve o profile'daki fiziksel bucket'a eşler. Bir mantıksal bucket aynı anda tek bir binding'e bağlıdır. Farklı mantıksal bucket'lar aynı anda farklı backend'lerde yaşayabilir.

```yaml
smartdock:
  storage:
    profiles:
      main:
        backend: seaweedfs
        endpoint: http://objectstore:8333
        credentialRef: env:SMARTDOCK_STORAGE_MAIN_CREDENTIALS
        region: us-east-1
        pathStyle: true
        requiredCapabilities: [presignGet, multipart]
      media:
        backend: rustfs
        endpoint: http://rustfs:9000
        credentialRef: env:SMARTDOCK_STORAGE_MEDIA_CREDENTIALS
        region: us-east-1
        pathStyle: true
        requiredCapabilities: [presignGet]
      backup-secure:
        backend: aws-s3
        credentialRef: aws:default-chain
        region: <aws-region>
        pathStyle: false
        requiredCapabilities: [objectLock, versioning]
    bindings:
      attachments: { profile: main, bucket: smartdock }
      avatars: { profile: media, bucket: smartdock-avatars }
      backups: { profile: backup-secure, bucket: <backup-bucket> }
```

- Çözümleme sırası: tenant'a özel bucket binding → tenant'a özel purpose binding → tenant varsayılan binding. Eşleşme yoksa hata döner; başka tenant'ın profile'ına düşülmez. Mevcut upload akışındaki `AVATAR` iş kaynağı `avatars` purpose'una, diğer ekler `attachments` purpose'una eşlenir.
- Mevcut kurulumda registry boşsa `sys_oss_config` ve `SMARTDOCK_STORAGE_BACKEND` değerlerinden tek bir varsayılan profile üretilir. `config_key='minio'` legacy alias olarak kalır. Açık registry varsa o önceliklidir; çelişen global ayar startup'ta WARN üretir.
- Startup validation: her profile ve binding için isim benzersizliği, var olan profile referansı, credential referansının çözülebilirliği, endpoint/region ve path-style kontrol edilir. `requiredCapabilities`, backend capability matrix'i ve mümkünse canlı probe ile karşılaştırılır. Zorunlu capability eksikse startup, profile ve binding adını içeren hatayla durur; zorunlu olmayan eksikler WARN'dır. Backups binding'i Object Lock ve versioning gerektirir; bu yüzden Garage bir backup profile'ı olarak seçilemez.
- Migration decorator'ın iki ucu da aynı şekilde doğrulanır: hedefin capability'leri, binding'in zorunlu capability'lerini karşılamalıdır.
- Aynı profile için adapter instance'ları paylaşılır. Kullanımda olan veya kayıtların referans verdiği profile silinemez.
- Runtime'da registry değişikliği atomik snapshot olarak uygulanır: yeni snapshot önce tamamen doğrulanır, geçersizse eski snapshot kalır. Çoklu instance, PostgreSQL'deki registry revision'ını izler.

**Nginx ve doğrudan erişim.** Bugünkü nginx `/oss/` tek upstream'e gider. Birden fazla backend etkinken eski `/oss/smartdock/<key>` adresi korunur. `/oss/<logical-bucket>/<key>` istekleri, mantıksal bucket'a göre ilgili backend'e yönlendirilir. Migration aktif olan bucket'ta bu istekler backend'deki decorator üzerinden okunur; aksi halde doğrudan nginx erişimi fallback ve tombstone kontrolünü atlar. Her iki yolda da FileGuard ve review görünürlük kuralları korunur.

### 12.2 Bucket başına geçici migration port

`MigratingObjectStorage`, `ObjectStoragePort` arayüzünü uygulayan ve iki profile'ın port'unu saran bir decorator'dır. Domain bunu görmez. Her mantıksal bucket için en fazla bir migration decorator olur; diğer bucket'lar etkilenmez.

```mermaid
flowchart LR
  R[StorageBindingRegistry] -->|normal| A[Profile adapter]
  R -->|migration| M[MigratingObjectStorage]
  M --> O[Old profile]
  M --> N[New profile]
  M --> L[(PostgreSQL: object generations, tombstones, repair journal)]
```

Durumlar: `PREPARING` → `DUAL_WRITE` → `VERIFYING` → `VERIFIED` → `CUTOVER` → `FINALIZING` → `COMPLETED`. Rollback herhangi bir aktif durumdan `ROLLED_BACK` durumuna götürür. Durum PostgreSQL'de tutulur ve restart sonrası kaldığı yerden devam eder.

**Tek ayar.** Her bucket için bir ayar vardır: `smartdock.storage.bindings.<logical-bucket>.migration.direction` = `forward` | `rollback`. Ayar restart gerektirmeden registry revision'ı ile uygulanır.

1. **Başlangıç ve dual-write.** Decorator, backfill başlamadan önce açılır. `forward` yönünde cutover öncesi primary eski profile, secondary yeni profile'dır. Her put ve delete önce PostgreSQL journal'ına yazılır, sonra tekrar okunabilir içerikle (geçici spool dosyası) iki tarafa uygulanır; stream ikinci kez tüketilmez.
2. **Secondary-write hata politikası** (`secondaryFailurePolicy`):
   - `async-repair` (varsayılan): primary başarılıysa çağıran başarı alır; secondary hatası kalıcı repair journal'ına yazılır ve exponential backoff ile tekrar denenir. Journal'a yazılamıyorsa işlem başarılı sayılmaz.
   - `strict` (backups için varsayılan): secondary hatasında çağıran hata alır; işlem journal'da incomplete olarak işaretlenir ve idempotent repair ile aynı generation iki tarafta tamamlanır veya önceki duruma geri alınır.
   - Primary hata verirse secondary'ye yazılmaz ve çağıran hata alır. Journal'da kalan belirsiz kayıtlar reconciliation ile çözülür.
   - Bekleyen repair varken cutover yapılmaz.
3. **Read-through fallback.** Okuma önce yeni profile'da denenir. Yalnızca not-found durumunda eski profile'a düşülür; access denied, timeout veya integrity hatası sessiz fallback ile gizlenmez. `copyOnRead` opsiyoneldir (varsayılan kapalı); açıksa eski profile'dan okunan nesne, SHA-256 doğrulaması ve generation kontrolüyle yeni profile'a kopyalanır. Copy-on-read hatası okumayı bozmaz, WARN ve repair kaydı üretir.
4. **Background backfill.** Seçenek `rclone` veya internal copier'dır.
   - Migration'da her iki seçenek de yalnız eksik nesneleri kopyalar: `rclone copy` veya internal copier. Silme yapan `rclone sync`, migration decorator etkinken kullanılmaz; fazla nesneler raporlanır.
   - Harici rclone, canlı yazmalarla yarışabilir. Bu yüzden rclone yalnız hedefte olmayan nesneleri kopyalar (`--ignore-existing`), ardından internal reconciliation journal'daki değişen key'leri ve tombstone'ları yeniden uygular. Koşullu yazma (conditional write) desteklemeyen backend'lerde internal copier, key başına PostgreSQL advisory lock kullanır. Rclone ile canlı yazmanın aynı key'e denk gelme riski için son doğrulamadan önce o bucket'ta kısa bir write pause yapılır.
   - Checkpoint keyset üzerinden tutulur; kesilen backfill kaldığı yerden devam eder.
   - Doğrulama: her nesne için SHA-256 karşılaştırılır. Backend ortak checksum sunmuyorsa içerik okunarak SHA-256 hesaplanır; ETag tek başına doğruluk kanıtı sayılmaz, çünkü multipart upload'ta ETag içerik hash'i olmayabilir. Content-Type ve metadata da karşılaştırılır.
5. **Idempotency ve silme semantiği.**
   - Her put ve delete, benzersiz `operationId` alır. PostgreSQL'de `(tenant, logical bucket, key)` başına monoton artan `generation` tutulur. Aynı `operationId` ile tekrar gelen istek, ilk sonucu döndürür; aynı `operationId` farklı içerikle gelirse conflict hatası döner.
   - Uygulama sırasında yalnız daha yeni generation yazılır. Eski generation'lı backfill, copy-on-read veya retry işlemi yeni içeriğin üzerine yazamaz.
   - Delete önce tombstone yazar (generation + deleted flag), sonra iki taraftan siler. Olmayan nesneyi silmek başarı sayılır. Secondary delete başarısız olursa repair journal'a girer; tombstone sayesinde nesne okumada görünmez.
   - Tombstone olan key okunurken fallback yapılmaz ve not-found döner. Backfill ve copy-on-read, yazmadan önce ve sonra tombstone'u kontrol eder; eşzamanlı delete yarışında kopyalanan nesne temizlenir.
   - Silinen key yeniden oluşturulursa daha yüksek generation ile yeni kayıt açılır. Tombstone'lar decorator kaldırılana ve gözlem penceresi bitene kadar saklanır.
   - Presigned GET, nesnenin bulunduğu ve tombstone olmayan profile üzerinden üretilir. Presigned PUT decorator'ı atladığı için migration süresince o bucket'ta presigned PUT devre dışı bırakılır; upload backend üzerinden yapılır.
6. **Bucket başına cutover.** Doğrulama yeşilse (checksum farkı 0, DB mutabakatı eksik key 0, bekleyen repair 0, tombstone ihlali 0) yalnız o mantıksal bucket yeni profile'a geçer. Bu sırada o bucket'ta kısa write pause ile son delta doğrulanır. Binding yeni profile'ı primary yapar, epoch artırılır ve cache temizlenir.
7. **Gözlem ve decorator'ın kaldırılması.** Cutover sonrası gözlem penceresinde (varsayılan 7 gün) decorator kalır: primary yeni profile, secondary eski profile olur (reverse mirror). Böylece rollback veri kaybetmez. Gözlem bitince kayıtların `storage_profile` değerleri batch olarak yeni profile'a güncellenir, eski profile'a kalan referans olmadığı doğrulanır ve decorator kaldırılır. Eski veri kendiliğinden silinmez.
8. **Rollback.** `direction=rollback` tek ayarı okuma ve yazmayı eski profile'a döndürür. Cutover öncesinde de sonrasında da aynı ayar çalışır. Eski profile'da bekleyen repair varsa uygulama önce bu kısa kuyruğu boşaltır; boşaltılamazsa eksik veya silinmiş nesneler için journal referans alınır: henüz eski profile'a taşınmamış güncel nesne, rollback modunda da journal üzerinden yeni profile'dan okunur ve silinmiş nesne tombstone nedeniyle görünmez. Rollback sonrasında yeni profile'daki veri korunur.

**Metrikler** (low-cardinality label: tenant değil, yalnız logical bucket ve profile):
- `storage_migration_dual_write_total{bucket,side,operation,result}`
- `storage_migration_secondary_errors_total{bucket}`
- `storage_migration_repair_pending{bucket}` ve `storage_migration_repair_oldest_seconds{bucket}`
- `storage_migration_read_total{bucket,source}` (`new`, `fallback`, `not_found`, `tombstone`)
- `storage_migration_copy_on_read_total{bucket,result}`
- `storage_migration_backfill_objects{bucket,state}` ve backfill ilerlemesi
- `storage_migration_checksum_mismatch_total{bucket}`
- `storage_migration_tombstones{bucket}`
- `storage_migration_write_latency_seconds{bucket}`

Bölüm 4'teki bakım pencereli rclone taşıması, bakım modu tercih edilen kurulumlar için alternatif olarak kalır. Varsayılan yöntem bu bölümdeki decorator'dır.

### 12.3 Adres bağımsızlığı

Nesneler DB'de `profile + key` olarak saklanır. URL yalnız API yanıtı üretilirken aktif profile'dan oluşturulur.

- `sys_oss` tablosuna `storage_profile` (varchar 64) ve `object_key` (varchar 1024) eklenir. Mevcut `sys_oss.file_name` alanı zaten object key'i tutar ve geçişte uyumluluk için aynı key'i taşımaya devam eder. `service` alanı legacy alias olarak kalır; 20 karakter sınırı nedeniyle yeni profile adları `storage_profile` içinde tutulur.
- Okuma, indirme, önizleme, presign ve silme yalnız `ObjectRef(profile, key)` kullanır. Silme artık `removeBaseUrl` ile tam URL'den key çıkarmaz; bu, public URL prefix'i değiştiğinde yanlış key'i silme veya yetim nesne bırakma riskini ortadan kaldırır.
- API ve frontend sözleşmesi değişmez: yanıtta `url` alanı dinamik üretilir (public profile'da public URL, private profile'da presigned GET). URL ile arama ve filtreleme, gelen URL'yi profile + key'e çözerek yapılır.
- Domain, profile adını mantıksal bucket bağlantısıyla birlikte çözer: migration decorator aktifken eski veya yeni profile adına yapılan başvuru aynı decorator'a gider.

**Tek seferlik veri migrasyonu (expand / migrate / contract):**

1. **Expand:** yeni nullable kolonlar eklenir. Uygulama tüm yeni kayıtları ve güncellemeleri yeni kolonlara yazar; geçiş süresince eski uygulamaya dönüş için `url` alanına da yazar.
2. **Dry-run:** DB yedeği alınır. v0.1'de başka tablolarda ve rich-text içerikte saklanan depolama URL'leri envanterlenir; bulunan her kalıcı referans aynı migrasyona dahil edilir.
3. **Migrate:** `oss_id` keyset'i ile batch çalışır (ör. 1.000 satır). Yalnız `object_key IS NULL` olan satırlar işlenir; tekrar çalıştırmak güvenlidir.
   - `sys_oss.service`, tenant'ın legacy alias tablosuyla bir profile'a eşlenir.
   - URL; güncel ve geçmiş public base URL'ler, `/oss/<bucket>/`, path-style ve virtual-host endpoint'leri listesiyle eşleştirilir. Presigned query parametreleri atılır; key bir kez percent-decode edilir.
   - `sys_oss.file_name` doluysa ve URL'den çıkarılan key ile uyuşuyorsa o key kullanılır.
   - URL bilinmeyen eski bir prefix taşıyor ancak `file_name` güvenilir bir key içeriyorsa ve nesne ilgili profile'da mevcutsa, `file_name` kullanılır ve raporlanır.
   - Tanınmayan, belirsiz veya `file_name` ile çelişen kayıtlar karantinaya alınır; orijinal değerleri değiştirilmez.
   - Harici URL'ler (SmartDock depolamasına ait olmayan) olduğu gibi kalır ve ayrı işaretlenir.
4. **Verify:** toplam satır = dönüştürülen + harici + karantina. Dönüştürülen her satırda profile ve key dolu olmalı; örneklem yerine tüm kayıtlar için üretilen URL'nin aynı nesneyi gösterdiği kontrol edilir (nesne varlığı için bucket bazında mutabakat). Karantina 0 değilse contract adımına geçilmez.
5. **Switch:** okuma ve silme yalnız yeni kolonlardan yapılır. Yeni kolonları boş olan bir kayıt silinmeye çalışılırsa işlem reddedilir; eski URL'den tahmin yürütülmez.
6. **Contract:** gözlem penceresinden sonra `sys_oss.url` içindeki yönetilen depolama URL'leri temizlenir ve kolon nullable olur; yeni yazımlar bu kolonu doldurmaz. Kolonun tamamen kaldırılması sonraki bir release'e bırakılır.

Rollback için orijinal `url` ve `service` değerleri, migrasyon öncesi yedekte ve geçici bir mapping tablosunda gözlem penceresi boyunca tutulur. Mapping tablosu secret içermez; süresi dolmuş presigned query parametreleri bu tabloya kopyalanmadan önce temizlenir.
