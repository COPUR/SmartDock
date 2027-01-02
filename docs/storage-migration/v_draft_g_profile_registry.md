# Storage Migration G (`v_draft` -> MVP `v0.1`): Tenant-Scoped Storage Profile Registry & Bucket/Purpose Bindings

- **Card / Traceability**: `SMD-51` / `UC-SMD-BACKLOG` / `SMD-FS-BACKLOG` / `SMD-F-51`
- **Upstream Sketch**: `docs/storage-migration/v_sketch.md` (§12.1 Bucket / Purpose Storage Profile Registry, §6 Feature "Per-bucket storage profiles", §8 Exceptions E12–E15)
- **Stage**: `v_sketch` -> `v_draft` -> MVP `v0.1`
- **Gherkin Specification**: `features/backlog/smd_51.feature`

---

## 1. Architecture & Invariants (`v_draft` Decisions)

1. **Tenant-Scoped Named Profile Registry (`StorageProfileRegistry`)**:
   - Each `StorageProfileDefinition` is keyed by `(tenantId, name)` and declares `backend` (`seaweedfs`, `rustfs`, `garage`, `ceph`, `silo`, `minio-els`, `minio`, `aws-s3`), `endpoint`, `credentialRef`, `region`, `pathStyle`, `requiredCapabilities`, `publicBaseUrl`, and `accessPolicy`.
   - `ObjectStoragePort` adapter instances are shared per `(tenantId, profileName, physicalBucket)` across unchanging snapshots.
   - Runtime snapshot changes execute atomically via `applySnapshot(profiles, bindings)`: a candidate snapshot is completely validated first; if validation fails, the previous valid snapshot remains active (`E12` / `E13`). Deleting an in-use profile (referenced by a binding or stored `sys_oss` records) is refused fail-closed.

2. **Per-Bucket & Per-Purpose Bindings (`StorageBindingRegistry`)**:
   - Maps logical buckets or business purposes (`attachments`, `avatars`, `backups`, or custom logical buckets) to `(profileName, physicalBucket, optional migrationTargetProfileName)` so different buckets can live simultaneously on different S3 backends.
   - Upload `bizSource` mapping: `AVATAR` -> `avatars`, `BACKUP` -> `backups`, all other attachments -> `attachments`.
   - **Strict Tenant Isolation (`E14`)**: Resolution order is `tenant explicit logical bucket` -> `tenant purpose binding` -> `tenant defaultBinding`. Cross-tenant fallback is strictly forbidden; if a tenant has neither a matching binding nor a tenant default binding, the operation fails closed.

3. **Zero-Secret Credential Reference Resolution (`CredentialRefResolver`, `E12`)**:
   - Credentials are referenced via `env:<VAR>` (`<accessKey>:<secretKey>` or `<VAR>_ACCESS_KEY` + `<VAR>_SECRET_KEY`), `aws:default-chain`, or `legacy:sys_oss_config:<key>`.
   - Failure messages and `StorageCredentials.toString()` log **only** the `credentialRef` identifier and never any raw secret value.

4. **Startup & Migration Endpoint Capability Validation (`StorageRegistryValidator`, `E13`)**:
   - Every profile's `requiredCapabilities`—plus mandatory `objectLock` + `versioning` for `backups` bindings—are checked against `StorageCapabilityRegistry` for **both** the primary profile and any configured `migrationTargetProfileName`.
   - Missing required capabilities fail fast with `UnsupportedCapabilityException` naming the profile and binding (for example, rejecting `Garage` as a `backups` primary or migration target); unsupported optional capabilities emit `WARN` summaries without blocking startup.

5. **Degraded Startup Health on Unreachable Profile Backend (`E15`)**:
   - When a profile passes static capability validation but its live `s3:HeadBucket` probe is unreachable at startup, `StorageProfileRegistry.probeAllProfiles()` marks that profile `DEGRADED` and logs a `WARN` without crashing unaffected buckets/profiles; subsequent probes automatically transition to `UP` once reconnected.

6. **Existing Installation Fallback & Public `/oss/` Routing (`PublicOssReadRouter` + `SysOssPublicReadController`)**:
   - When `smartdock.storage.profiles` is empty on an existing installation, `initializeFromLegacyConfig(...)` synthesizes a default profile and `attachments` / `avatars` / `<bucket>` bindings from `sys_oss_config` (`minio` preserved as legacy alias). When explicit profiles are configured, `StorageAutoConfiguration` logs a `WARN` noting that the profile registry takes precedence over global `smartdock.storage.backend`.
   - Public `/oss/<logical-bucket>/<key>` (including legacy `/oss/smartdock/<key>`) reads route through `PublicOssReadRouter` (`SysOssPublicReadController`) to the bound profile's `ObjectStoragePort`, blocking path traversal (`..`), review-blocked files, and private / non-anonymous profiles fail-closed.
