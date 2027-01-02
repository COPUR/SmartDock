package org.dromara.common.oss.address;

import org.dromara.common.oss.capability.StorageBackendType;
import org.dromara.common.oss.capability.StorageCapabilityRegistry;
import org.dromara.common.oss.config.StorageAutoConfiguration;
import org.dromara.common.oss.core.OssClient;
import org.dromara.common.oss.enums.AccessPolicyType;
import org.dromara.common.oss.exception.OssException;
import org.dromara.common.oss.port.HealthStatus;
import org.dromara.common.oss.port.ObjectRef;
import org.dromara.common.oss.port.ObjectStoragePort;
import org.dromara.common.oss.port.ObjectStream;
import org.dromara.common.oss.port.PresignedUrl;
import org.dromara.common.oss.port.PutObjectCommand;
import org.dromara.common.oss.port.StorageCapabilities;
import org.dromara.common.oss.port.StoredObject;
import org.dromara.common.oss.profile.CredentialRefResolver;
import org.dromara.common.oss.profile.StorageBindingDefinition;
import org.dromara.common.oss.profile.StorageBindingRegistry;
import org.dromara.common.oss.profile.StorageCredentials;
import org.dromara.common.oss.profile.StorageProfileDefinition;
import org.dromara.common.oss.profile.StorageProfileRegistry;
import org.dromara.common.oss.properties.OssProperties;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Unit &amp; acceptance tests for Card I address-independent object references and one-time URL normalization
 * ({@code v_sketch.md} §12.3, Exceptions E9, E23–E26 / SMD-53).
 */
@Tag("local")
class OssAddressMigrationTest {

    private static final String TENANT = "000000";

    @Test
    void removeBaseUrlIsRemovedAndOssClientRejectsFullUrlDeleteUnderE9() {
        List<String> methodNames = Arrays.stream(OssClient.class.getDeclaredMethods())
            .map(Method::getName)
            .toList();
        assertThat(methodNames).doesNotContain("removeBaseUrl");

        OssProperties props = new OssProperties();
        props.setEndpoint("127.0.0.1:9000");
        props.setBucketName("smartdock");
        StubProfilePort port = new StubProfilePort("main", "https://cdn-v2.smartdock.local/oss/smartdock", AccessPolicyType.PUBLIC);
        OssClient facade = new OssClient("main", props, port);

        assertThatThrownBy(() -> facade.delete("https://old.smartdock.local/oss/smartdock/2027/01/doc.pdf"))
            .isInstanceOf(OssException.class)
            .hasMessageContaining("E9");

        port.seed("2027/01/doc.pdf");
        facade.delete("2027/01/doc.pdf");
        assertThat(port.exists(ObjectRef.of("main", "2027/01/doc.pdf"))).isFalse();
    }

    @Test
    void normalizerDryRunKeysetResumeIdempotencyPresignedScrubbingQuarantineExternalAndContractLifecycle() {
        OssAddressNormalizer normalizer = new OssAddressNormalizer(
            Map.of("minio", "main", "media-svc", "media"),
            List.of(
                new OssAddressNormalizer.KnownEndpointRule("main", "https://app.smartdock.local/oss/smartdock", null),
                new OssAddressNormalizer.KnownEndpointRule("main", "https://old-domain.smartdock.local/oss/smartdock", null),
                new OssAddressNormalizer.KnownEndpointRule("main", "/oss/attachments", null),
                new OssAddressNormalizer.KnownEndpointRule("main", "http://minio:9000", "smartdock"),
                new OssAddressNormalizer.KnownEndpointRule("media", "https://smartdock-avatars.s3.us-east-1.amazonaws.com", null)
            )
        );

        // Validate KnownEndpointRule guardrails & URL search resolution
        assertThatThrownBy(() -> new OssAddressNormalizer.KnownEndpointRule("", "https://x", null))
            .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new OssAddressNormalizer.KnownEndpointRule("main", " ", null))
            .isInstanceOf(IllegalArgumentException.class);

        assertThat(normalizer.tryResolveUrl(
            "https://old-domain.smartdock.local/oss/smartdock/2026/12/a%20b%2B1.pdf?X-Amz-Signature=deadbeef&X-Amz-Expires=120",
            null
        )).contains(ObjectRef.of("main", "2026/12/a b+1.pdf"));

        // Percent-decoded ONCE: %2520 becomes %20 (NOT space)
        assertThat(OssAddressNormalizer.decodeOnce("2026/12/literal%2520pct.txt"))
            .isEqualTo("2026/12/literal%20pct.txt");

        // Set up profile + binding registry & dynamic URL service
        StubProfilePort mainPort = new StubProfilePort("main", "https://cdn-new.smartdock.local/oss/attachments", AccessPolicyType.PUBLIC);
        StubProfilePort mediaPort = new StubProfilePort("media", "https://media.smartdock.local", AccessPolicyType.PRIVATE);
        Set<String> mainKeys = Set.of(
            "2026/12/doc one.pdf",
            "2026/11/path-style.png",
            "2026/10/recovered-via-filename.docx"
        );
        Set<String> mediaKeys = Set.of("avatars/u1.webp");
        mainKeys.forEach(mainPort::seed);
        mediaKeys.forEach(mediaPort::seed);

        StorageCapabilityRegistry capReg = new StorageCapabilityRegistry();
        CredentialRefResolver credResolver = new CredentialRefResolver(
            Map.of("MAIN_CRED", "ak:sk", "MEDIA_CRED", "ak2:sk2")::get,
            k -> new StorageCredentials("legacy:sys_oss_config:" + k, "lak", "lsk")
        );
        StorageProfileRegistry profileRegistry = new StorageProfileRegistry(
            capReg,
            credResolver,
            (def, p) -> "media".equals(def.name()) ? mediaPort : mainPort
        );
        profileRegistry.applySnapshot(
            List.of(
                new StorageProfileDefinition(
                    TENANT, "main", StorageBackendType.SEAWEEDFS, "http://objectstore:8333",
                    "env:MAIN_CRED", "us-east-1", true, Set.of(), "https://cdn-new.smartdock.local/oss/attachments",
                    AccessPolicyType.PUBLIC, true
                ),
                new StorageProfileDefinition(
                    TENANT, "media", StorageBackendType.AWS_S3, "",
                    "env:MEDIA_CRED", "us-east-1", false, Set.of(), "",
                    AccessPolicyType.PRIVATE, true
                )
            ),
            List.of(
                new StorageBindingDefinition(TENANT, "attachments", "main", "smartdock", null, true),
                new StorageBindingDefinition(TENANT, "avatars", "media", "smartdock-avatars", null, false)
            )
        );
        StorageBindingRegistry bindingRegistry = new StorageBindingRegistry(profileRegistry);
        StorageAutoConfiguration autoCfg = new StorageAutoConfiguration();
        OssDynamicUrlService urlService = autoCfg.ossDynamicUrlService(profileRegistry, bindingRegistry);

        // Seed 7 legacy rows covering all §12.3 + E23–E26 cases
        OssAddressMigrationEngine.InMemoryAddressRecordStore store = new OssAddressMigrationEngine.InMemoryAddressRecordStore();
        // 1) Historical public base URL + percent-encoded space + presigned query secret
        store.putRow(new OssAddressNormalizer.LegacyOssRecord(
            101L, TENANT, "minio", "2026/12/doc one.pdf",
            "https://old-domain.smartdock.local/oss/smartdock/2026/12/doc%20one.pdf?X-Amz-Credential=AKIASECRET&X-Amz-Signature=sig123",
            null, null, null, null
        ));
        // 2) Path-style internal endpoint
        store.putRow(new OssAddressNormalizer.LegacyOssRecord(
            102L, TENANT, "minio", "2026/11/path-style.png",
            "http://minio:9000/smartdock/2026/11/path-style.png",
            null, null, null, null
        ));
        // 3) Virtual-host AWS S3 endpoint (private profile)
        store.putRow(new OssAddressNormalizer.LegacyOssRecord(
            103L, TENANT, "media-svc", "avatars/u1.webp",
            "https://smartdock-avatars.s3.us-east-1.amazonaws.com/avatars/u1.webp?X-Amz-Signature=expired999",
            null, null, null, null
        ));
        // 4) Unknown historical prefix on managed /oss/ route, but reliable file_name exists in mainPort (§12.3 rule 4)
        store.putRow(new OssAddressNormalizer.LegacyOssRecord(
            104L, TENANT, "minio", "2026/10/recovered-via-filename.docx",
            "https://ancient-intranet.local/oss/legacy-bucket/2026/10/recovered-via-filename.docx",
            null, null, null, null
        ));
        // 5) External third-party URL (E25)
        store.putRow(new OssAddressNormalizer.LegacyOssRecord(
            105L, TENANT, "minio", "",
            "https://docs.example.com/public/whitepaper.pdf",
            null, null, null, null
        ));
        // 6) Conflicting URL vs file_name -> QUARANTINED (E24)
        store.putRow(new OssAddressNormalizer.LegacyOssRecord(
            106L, TENANT, "minio", "2026/12/completely-different.pdf",
            "https://app.smartdock.local/oss/smartdock/2026/12/doc%20one.pdf",
            null, null, null, null
        ));
        // 7) Unrecognized /oss/ URL whose key does not exist -> QUARANTINED (E23)
        store.putRow(new OssAddressNormalizer.LegacyOssRecord(
            107L, TENANT, "minio", "",
            "https://mystery-host.local/oss/unknown/missing.bin",
            null, null, null, null
        ));

        OssAddressMigrationEngine engine = new OssAddressMigrationEngine(
            normalizer,
            store,
            (profile, key) -> ("main".equals(profile) && mainPort.exists(ObjectRef.of("main", key)))
                || ("media".equals(profile) && mediaPort.exists(ObjectRef.of("media", key)))
        );

        // Step 2: Dry-run + rich-text URL scan mutates 0 rows
        OssAddressMigrationEngine.MigrationRunReport dry = engine.dryRun(
            3,
            Map.of("notice.content#1", "See <img src=\"https://old-domain.smartdock.local/oss/smartdock/2026/12/doc%20one.pdf\">")
        );
        assertThat(dry.dryRun()).isTrue();
        assertThat(dry.totalInspected()).isEqualTo(7);
        assertThat(dry.convertedCount()).isEqualTo(4);
        assertThat(dry.externalCount()).isEqualTo(1);
        assertThat(dry.quarantinedCount()).isEqualTo(2);
        assertThat(dry.fileNameFallbackCount()).isEqualTo(1);
        assertThat(dry.richTextInventory()).hasSize(1);
        assertThat(store.getRow(101L).objectKey()).isNull();
        assertThat(store.listRollbackMappings()).isEmpty();

        // Step 3 (E26): Simulate interruption after 1 batch of size 3, then resume remaining batches
        OssAddressMigrationEngine.MigrationRunReport partial = engine.migrate(3, 1);
        assertThat(partial.batchesProcessed()).isEqualTo(1);
        assertThat(partial.totalInspected()).isEqualTo(3);
        assertThat(partial.lastProcessedOssId()).isEqualTo(103L);
        assertThat(store.getRow(101L).storageProfile()).isEqualTo("main");
        assertThat(store.getRow(101L).objectKey()).isEqualTo("2026/12/doc one.pdf");
        assertThat(store.getRow(104L).objectKey()).isNull(); // not yet processed

        // Resume -> processes only rows 104..107
        OssAddressMigrationEngine.MigrationRunReport resumed = engine.migrate(3, 10);
        assertThat(resumed.totalInspected()).isEqualTo(4);

        // Re-running again is strictly idempotent (0 rows inspected or changed)
        OssAddressMigrationEngine.MigrationRunReport idempotentRerun = engine.migrate(10, 10);
        assertThat(idempotentRerun.totalInspected()).isZero();

        // Rollback mapping table MUST NOT contain presigned query secrets
        for (OssAddressMigrationEngine.RollbackMappingEntry mapping : store.listRollbackMappings()) {
            assertThat(mapping.sanitizedOriginalUrl()).doesNotContain("AKIASECRET", "sig123", "expired999", "X-Amz-");
        }

        // Quarantined row keeps original url / fileName / service untouched (E24)
        OssAddressNormalizer.LegacyOssRecord q106 = store.getRow(106L);
        assertThat(q106.addressState()).isEqualTo(AddressMigrationState.QUARANTINED);
        assertThat(q106.quarantineReason()).contains("E24");
        assertThat(q106.fileName()).isEqualTo("2026/12/completely-different.pdf");
        assertThat(q106.url()).isEqualTo("https://app.smartdock.local/oss/smartdock/2026/12/doc%20one.pdf");

        // External row preserved verbatim (E25)
        OssAddressNormalizer.LegacyOssRecord ext105 = store.getRow(105L);
        assertThat(ext105.addressState()).isEqualTo(AddressMigrationState.EXTERNAL);
        assertThat(urlService.renderUrl(TENANT, ext105.storageProfile(), ext105.objectKey(), ext105.service(), ext105.url(), ext105.addressState()))
            .isEqualTo("https://docs.example.com/public/whitepaper.pdf");

        // Dynamic URL generation reflects NEW CDN domain on public profile & 120s presigned GET on private profile
        OssAddressNormalizer.LegacyOssRecord mig101 = store.getRow(101L);
        assertThat(urlService.renderUrl(TENANT, mig101.storageProfile(), mig101.objectKey(), mig101.service(), mig101.url(), mig101.addressState()))
            .isEqualTo("https://cdn-new.smartdock.local/oss/attachments/2026/12/doc one.pdf");
        OssAddressNormalizer.LegacyOssRecord mig103 = store.getRow(103L);
        assertThat(urlService.renderUrl(TENANT, mig103.storageProfile(), mig103.objectKey(), mig103.service(), mig103.url(), mig103.addressState()))
            .contains("X-Amz-Expires=120");

        // Step 4 & Step 6: Verify accounting is exact, and Contract is BLOCKED while 2 quarantined rows exist
        OssAddressMigrationEngine.VerificationReport verifyWithQuarantine = engine.verifyAll(urlService);
        assertThat(verifyWithQuarantine.passed()).isTrue();
        assertThat(verifyWithQuarantine.totalRows()).isEqualTo(7);
        assertThat(verifyWithQuarantine.migratedRows()).isEqualTo(4);
        assertThat(verifyWithQuarantine.externalRows()).isEqualTo(1);
        assertThat(verifyWithQuarantine.quarantinedRows()).isEqualTo(2);
        assertThat(verifyWithQuarantine.contractEligible()).isFalse();

        assertThatThrownBy(() -> engine.executeContractPhase(urlService))
            .isInstanceOf(OssException.class)
            .hasMessageContaining("Contract step blocked");

        // Operator resolves the 2 quarantined rows -> Contract succeeds and clears managed legacy URLs while keeping EXTERNAL URL
        mainPort.seed("2026/12/completely-different.pdf");
        mainPort.seed("unknown/missing.bin");
        store.updateRecordAddress(106L, "main", "2026/12/completely-different.pdf", AddressMigrationState.MIGRATED, null);
        store.updateRecordAddress(107L, "main", "unknown/missing.bin", AddressMigrationState.MIGRATED, null);

        int cleared = engine.executeContractPhase(urlService);
        assertThat(cleared).isEqualTo(6);
        assertThat(store.getRow(101L).url()).isNull();
        assertThat(store.getRow(105L).url()).isEqualTo("https://docs.example.com/public/whitepaper.pdf");
    }

    static final class StubProfilePort implements ObjectStoragePort {
        private final String name;
        private final String publicBase;
        private final AccessPolicyType policy;
        private final Set<String> keys = ConcurrentHashMap.newKeySet();

        StubProfilePort(String name, String publicBase, AccessPolicyType policy) {
            this.name = name;
            this.publicBase = publicBase;
            this.policy = policy;
        }

        void seed(String key) {
            keys.add(key);
        }

        @Override
        public StoredObject put(PutObjectCommand cmd) {
            keys.add(cmd.ref().key());
            return new StoredObject(cmd.ref(), "\"etag\"", publicUrl(cmd.ref()), cmd.contentLength(), cmd.contentType());
        }

        @Override
        public ObjectStream get(ObjectRef ref) {
            return new ObjectStream(ref, new ByteArrayInputStream("ok".getBytes(StandardCharsets.UTF_8)), 2L, "text/plain", "\"e\"");
        }

        @Override
        public void delete(ObjectRef ref) {
            keys.remove(ref.key());
        }

        @Override
        public boolean exists(ObjectRef ref) {
            return keys.contains(ref.key());
        }

        @Override
        public PresignedUrl presignGet(ObjectRef ref, Duration ttl) {
            return new PresignedUrl(
                "https://" + name + ".s3.local/" + ref.key() + "?X-Amz-Expires=" + ttl.toSeconds(),
                ttl,
                Instant.now().plus(ttl)
            );
        }

        @Override
        public PresignedUrl presignPut(ObjectRef ref, Duration ttl, Map<String, String> metadata) {
            return new PresignedUrl("https://" + name + ".s3.local/" + ref.key(), ttl, Instant.now().plus(ttl));
        }

        @Override
        public String publicUrl(ObjectRef ref) {
            return publicBase + "/" + ref.key();
        }

        @Override
        public StorageCapabilities capabilities() {
            return StorageCapabilities.allSupported();
        }

        @Override
        public HealthStatus health() {
            return HealthStatus.up(name, "stub", "ok", capabilities());
        }

        @Override
        public String profileName() {
            return name;
        }

        @Override
        public AccessPolicyType accessPolicy() {
            return policy;
        }

        @Override
        public String generateKey(String suffix) {
            return "2027/01/02/gen" + (suffix == null ? "" : suffix);
        }

        @Override
        public String resolveKey(String pathOrUrl) {
            return pathOrUrl != null && pathOrUrl.startsWith(publicBase + "/")
                ? pathOrUrl.substring(publicBase.length() + 1)
                : pathOrUrl;
        }
    }
}
