# SmartDock Storage Migration — v_sketch

Durum: **v_sketch** (owner lifecycle: v_sketch → v_draft → v0.1). Bu belge tasarım taslağıdır; kod, compose veya çalışan servis değiştirilmez.
Dil: Türkçe metin, teknik terimler İngilizce.
Kapsam değişikliği (owner): listedeki tüm hedefler first-class, seçilebilir backend olur. Tek bir hexagonal storage port korunur.

## 0. Yönetici özeti

- SmartDock uygulama kodu MinIO SDK kullanmaz. Nesne depolama, AWS SDK for Java v2 S3 client üzerinden yapılır. Kod tarafındaki bağ zayıftır; "MinIO" adı çoğunlukla yorumlarda ve yapılandırma anahtarlarında geçer.
- Asıl MinIO bağımlılığı **operasyon katmanındadır**: compose servisi ve `pgsty/minio` image, `MINIO_*` env değişkenleri, `/minio/health/live` healthcheck, bucket oluşturma ve anonim okuma için `mc` istemcisi, `sys_oss_config.config_key = 'minio'` ve `sys_oss.service` varsayılanı `'minio'`.
- MinIO community edition upstream'i arşivlenmiştir (bakım modu Aralık 2025, Şubat 2026'da "no longer maintained", 25 Nisan 2026'da arşiv). Bu yüzden depolama backend'i değiştirilebilir olmalıdır.
- Öneri: tek `ObjectStoragePort`, tek S3-compatible adapter (AWS SDK v2), backend seçimi yapılandırma ile. **Varsayılan self-hosted backend: SeaweedFS.** RustFS, Garage, Ceph RGW, Silo (MinIO fork), MinIO ELS ve AWS S3 first-class seçeneklerdir. Geçiş süresince mevcut MinIO çalışmaya devam eder.
- Her backend için capability matrix tutulur (Object Lock, versioning, presign, multipart, bucket notifications, bucket policy / anonim okuma). Desteklenmeyen özellik graceful degrade edilir ve startup'ta WARN loglanır; mevcut SmartDock akışları bu özelliklerin hiçbirini zorunlu kullanmadığı için eksik capability startup'ı durdurmaz.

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
3. Saklanan tam URL ve `config_key='minio'`: geçişte URL prefix'i (`/oss`) sabit tutulmalı; key adı geriye dönük uyumluluk için alias olarak kalmalı.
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

`ObjectRef` = bucket + key (+ opsiyonel versionId). `sys_oss.url` yerine ileride key saklamak tercih edilir; geçişte mevcut URL biçimi korunur.

### 2.3 Backend seçimi (Twelve-Factor config)

| Anahtar | Anlam | Varsayılan |
|---|---|---|
| `SMARTDOCK_STORAGE_BACKEND` | `seaweedfs`, `rustfs`, `garage`, `ceph`, `silo`, `minio-els`, `minio`, `aws-s3` | `seaweedfs` (yeni kurulum); mevcut kurulumda `minio` |
| `sys_oss_config.endpoint`, `domain`, `bucket_name`, `access_key`, `secret_key`, `region`, `is_https` | Mevcut tablo; backend bağlantısı | değişmez |
| `SMARTDOCK_STORAGE_PATH_STYLE` | path-style erişim | `true` (AWS S3 hariç) |
| `SMARTDOCK_STORAGE_REQUIRED_CAPABILITIES` | Zorunlu capability listesi | boş |

Mevcut `config_key='minio'` satırı korunur ve seçilen backend'e işaret eder; yeni kurulumda ek olarak `storage` anahtarı eklenebilir, `minio` alias olarak kalır.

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

## 7. Uygulama tasarımı (implementation design)

### 7.1 Modüller

- `ruoyi-common-oss` içinde yeni paketler:
  - `...oss.port`: `ObjectStoragePort`, `ObjectRef`, `StoredObject`, `StorageCapabilities`.
  - `...oss.adapter.s3`: `S3CompatibleAdapter` (mevcut `OssClient` mantığı buraya taşınır), `S3ClientFactory`.
  - `...oss.capability`: `StorageCapabilityRegistry`, backend profilleri (statik tablo + opsiyonel canlı probe), startup reporter.
  - `...oss.bootstrap`: bucket oluşturma ve policy uygulama; `mc` yerine S3 API.
- `OssFactory` port döndürür; mevcut çağıranlar (`SysOssServiceImpl`, `OssTextExtractor`) kademeli olarak porta geçer. Geçişte `OssClient` facade olarak kalabilir.

### 7.2 Deploy

- `deploy/docker-compose.yml`: storage servisi profile'lara ayrılır; `objectstore` ortak servis adı ve network alias, nginx upstream `objectstore:9000` (backend portları farklıysa profile içinde eşlenir).
- Backend-neutral bootstrap container veya script: S3 `CreateBucket`, gerekiyorsa `PutBucketPolicy` (anonim `s3:GetObject`).
- Healthcheck backend profilinden gelir.
- Env adları: `MINIO_USER/PASSWORD` geriye dönük okunur, yeni adlar `STORAGE_ACCESS_KEY/SECRET_KEY`.

### 7.3 Veri uyumluluğu

- `sys_oss.service` ve `config_key='minio'` değerleri değiştirilmez; alias olarak kalır.
- `sys_oss.url` biçimi korunur; `/oss` prefix'i sabit.
- Silme yolunda `removeBaseUrl` başarısız olursa key `sys_oss.file_name` üzerinden çözülür (sağlamlaştırma).

### 7.4 İş bölümü (SMD kartları)

| Kart | İçerik |
|---|---|
| A | Hexagonal `ObjectStoragePort` + S3-compatible adapter + capability registry + ArchUnit |
| B | SeaweedFS (default) ve RustFS backend profilleri, compose profile, bootstrap |
| C | Garage ve Ceph RGW backend profilleri, degradation ve startup uyarıları |
| D | MinIO geçiş profili, Silo ve MinIO ELS profilleri, AWS S3 profili |
| E | Migration tooling: rclone sync, doğrulama, cutover, rollback |
| F | Test matrix: per-PR SeaweedFS contract, nightly tüm backend matrix, Ceph demo container |

Kartlar stalled backlog önceliklerinin arkasında sırada bekler.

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
| E9 | Saklanan tam URL | Domain değişirse silme bozulabilir | `file_name` fallback |
| E10 | AGPL lisanslı backend'ler (Garage, Silo, MinIO) | Ağ üzerinden servis lisans yükümlülüğü | Değiştirilmeden ayrı container olarak çalıştırılır; hukuk değerlendirmesi owner'a bırakılır |
| E11 | `Content-MD5` başlığı | Bazı backend'lerde farklı davranış | Contract test'e dahil |

## 9. Kurtarma (recovery)

- **Cutover hatası:** endpoint ve nginx upstream kaynağa döner; Redis OSS config cache temizlenir; smoke testi tekrarlanır.
- **Doğrulama farkı:** cutover yapılmaz; `rclone sync` tekrarlanır; fark kalan nesneler listelenir ve debt olarak kaydedilir.
- **Hedef backend arızası:** gözlem penceresinde kaynak salt okunur hazırdır; rollback uygulanır.
- **Yanlış capability profili:** profil statik tabloya döner; probe sonucu ile tablo çelişirse WARN ve tablo öncelikli, nightly matrix düzeltir.
- **Veri kaybı riski:** taşıma öncesi kaynak bucket yedeği (rclone veya volume snapshot) alınır; kaynak gözlem penceresi bitmeden silinmez.
- **Bootstrap hatası:** bucket yoksa uygulama startup'ta açık hata verir; yükleme sessizce kaybolmaz.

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

## 11. Doğrulanamayanlar

- Silo ve MinIO ELS için Object Lock, versioning, presign, multipart ve notification desteği ayrıca doğrulanmadı; MinIO ile aynı kabul edildi.
- RustFS presign ve multipart ayrıntıları doğrulanmadı.
- Hiçbir backend için performans ölçümü yapılmadı.
- Ceph tek düğümlü demo container'ın güncel image adı ve kaynak ihtiyacı doğrulanmadı.
- Canlı SmartDock kurulumundaki nesne sayısı ve veri boyutu ölçülmedi.
