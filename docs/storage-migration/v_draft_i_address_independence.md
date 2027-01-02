# Storage Migration Card I — Profile + Key Addressing & One-Time URL Normalization (`v_draft` -> `MVP v0.1`, SMD-53)

## 1. Scope & Lifecycle
- **Card**: `SMD-53` (`UC-SMD-BACKLOG` / `SMD-FS-BACKLOG` / `SMD-F-53`)
- **Lifecycle**: `v_sketch` §12.3 & Exceptions `E9`, `E23`–`E26` -> `v_draft` -> `MVP v0.1`
- **Dependencies**: Builds on **Card G (`SMD-51`)** (`StorageProfileRegistry`, `StorageBindingRegistry`).

## 2. Canonical `profile + key` Addressing & Dynamic Read-Time URLs
- **Schema Expansion (`20270102_storage_address_independence.sql`)**:
  - Adds nullable `storage_profile` (`varchar(64)`, overcoming `sys_oss.service`'s 20-char legacy limit), `object_key` (`varchar(1024)`), `address_state` (`PENDING` / `MIGRATED` / `EXTERNAL` / `QUARANTINED`), and `quarantine_reason` (`varchar(500)`) to `public.sys_oss`, and relaxes `sys_oss.url` to nullable (`DROP NOT NULL`) for the post-observation Contract phase.
  - Adds `public.sys_oss_address_mapping` (tenant-scoped, Snowflake PK, no foreign keys) storing sanitized rollback URLs with **all presigned query parameters stripped** so expired/secret signatures never enter rollback storage.
- **Dynamic API URL Generation (`OssDynamicUrlService` + `SysOssServiceImpl.matchingUrl`)**:
  - Public profiles dynamically emit `port.publicUrl(ObjectRef(profile, key))` at response time; private or non-anonymous profiles dynamically emit 120-second `port.presignGet(...)` URLs.
  - `EXTERNAL` records return their preserved third-party URL verbatim (**E25**).
  - URL search/filtering in `SysOssServiceImpl.buildQueryWrapper` resolves incoming public/presigned URLs via `OssAddressNormalizer.tryResolveUrl` to `(storage_profile, object_key)`.
  - Profile resolution checks `StorageBindingRegistry.resolvePortForProfileName(tenantId, profileName)` so active migration decorators transparently intercept both old and new profile references.
- **Elimination of `removeBaseUrl` (`E9`, `E24`)**:
  - `OssClient.removeBaseUrl` is removed and `OssClient.delete` rejects full `http://` / `https://` URLs fail-closed under **E9**.
  - `SysOssServiceImpl.deleteWithValidByIds` deletes strictly via `ObjectRef(profile, key)`, refuses deletion of `QUARANTINED` or key-less records (**E24**), and deletes only the DB reference row for `EXTERNAL` URLs (**E25**).

## 3. Six-Phase One-Time Data Migration (`OssAddressMigrationEngine`)
1. **Expand**: Nullable `storage_profile`, `object_key`, `address_state`, `quarantine_reason` columns added; new uploads populate both canonical and transitional columns.
2. **Dry-Run**: Scans all unmigrated rows + rich-text URL samples (`scanRichTextManagedUrls`) with `0` DB mutations, reporting exact `converted`, `external`, `quarantined`, and `fileNameFallback` counts.
3. **Migrate (`E26` resumable & idempotent)**: Keyset-paginates by `oss_id ASC` (`batchSize <= 1000`), processing **only** `object_key IS NULL` rows (`PENDING`). Strips presigned query parameters, percent-decodes extracted keys **once**, reconciles `file_name` (quarantining conflicts under **E24** and unrecognized/ambiguous prefixes under **E23**), recovers unknown historical prefixes when `file_name` is reliable and verified in storage, and preserves external URLs (**E25**).
4. **Verify**: Full-table reconciliation (`total == migrated + external + quarantined + pending`), checking storage object existence and rendered URL validity on every migrated record.
5. **Switch**: Reads, previews, downloads, presigns, and deletes operate solely on canonical `ObjectRef(profile, key)`.
6. **Contract**: Blocked whenever `quarantined > 0` or `pending > 0` (§10 CoE threshold = `0`); once green after the observation window, clears managed legacy `sys_oss.url` values while keeping `EXTERNAL` URLs intact.
