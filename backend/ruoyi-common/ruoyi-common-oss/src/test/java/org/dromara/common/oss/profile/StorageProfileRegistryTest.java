package org.dromara.common.oss.profile;

import org.dromara.common.oss.capability.StorageBackendType;
import org.dromara.common.oss.capability.StorageCapabilityRegistry;
import org.dromara.common.oss.capability.StorageProperties;
import org.dromara.common.oss.config.StorageAutoConfiguration;
import org.dromara.common.oss.enums.AccessPolicyType;
import org.dromara.common.oss.exception.OssException;
import org.dromara.common.oss.port.HealthStatus;
import org.dromara.common.oss.port.ObjectRef;
import org.dromara.common.oss.port.ObjectStoragePort;
import org.dromara.common.oss.port.ObjectStream;
import org.dromara.common.oss.port.StorageCapabilities;
import org.dromara.common.oss.port.StorageCapability;
import org.dromara.common.oss.port.UnsupportedCapabilityException;
import org.dromara.common.oss.properties.OssProperties;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.boot.DefaultApplicationArguments;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * Unit and contract tests for SMD-51 (Storage Migration G: per-bucket &amp; per-purpose profile registry,
 * startup validation E12–E15, legacy sys_oss_config synthesis, and /oss/ public routing).
 */
@Tag("local")
class StorageProfileRegistryTest {

    private static CredentialRefResolver mockCredResolver(Map<String, String> envVars, Map<String, StorageCredentials> legacy) {
        return new CredentialRefResolver(envVars::get, legacy::get);
    }

    private static ObjectStoragePort stubPort(String profileName, StorageCapabilities caps, AccessPolicyType policy, boolean healthy) {
        ObjectStoragePort port = mock(ObjectStoragePort.class);
        when(port.profileName()).thenReturn(profileName);
        when(port.capabilities()).thenReturn(caps);
        when(port.accessPolicy()).thenReturn(policy);
        when(port.health()).thenReturn(healthy
            ? HealthStatus.up(profileName, "s3:HeadBucket", "ok", caps)
            : HealthStatus.down(profileName, "s3:HeadBucket", "connection refused", caps));
        when(port.get(any(ObjectRef.class))).thenAnswer(inv -> {
            ObjectRef ref = inv.getArgument(0);
            byte[] data = ("from-" + profileName + ":" + ref.key()).getBytes(StandardCharsets.UTF_8);
            return new ObjectStream(ref, new ByteArrayInputStream(data), data.length, "text/plain", "\"etag\"");
        });
        return port;
    }

    @Test
    void multiBackendProfilesResolveSimultaneouslyAndShareAdaptersPerProfileAndBucket() {
        Map<String, String> env = Map.of(
            "SMARTDOCK_MAIN_CREDS", "ak-main:sk-main",
            "SMARTDOCK_MEDIA_CREDS_ACCESS_KEY", "ak-media",
            "SMARTDOCK_MEDIA_CREDS_SECRET_KEY", "sk-media",
            "AWS_ACCESS_KEY_ID", "ak-aws",
            "AWS_SECRET_ACCESS_KEY", "sk-aws"
        );
        StorageCapabilityRegistry capRegistry = new StorageCapabilityRegistry();
        CredentialRefResolver credResolver = mockCredResolver(env, Map.of());
        AtomicInteger createdAdapters = new AtomicInteger();

        StorageProfileRegistry profileRegistry = new StorageProfileRegistry(
            capRegistry,
            credResolver,
            (def, props) -> {
                createdAdapters.incrementAndGet();
                return stubPort(def.name(), capRegistry.capabilitiesFor(def.backend()), def.accessPolicy(), true);
            }
        );

        List<StorageProfileDefinition> profiles = List.of(
            new StorageProfileDefinition(
                "000000", "main", StorageBackendType.SEAWEEDFS, "http://seaweedfs:8333",
                "env:SMARTDOCK_MAIN_CREDS", "us-east-1", true,
                EnumSet.of(StorageCapability.PRESIGN_GET, StorageCapability.MULTIPART),
                "http://127.0.0.1/oss", AccessPolicyType.PUBLIC, false
            ),
            new StorageProfileDefinition(
                "000000", "media", StorageBackendType.RUSTFS, "http://rustfs:9000",
                "env:SMARTDOCK_MEDIA_CREDS", "us-east-1", true,
                EnumSet.of(StorageCapability.PRESIGN_GET),
                "http://127.0.0.1/oss", AccessPolicyType.PUBLIC, false
            ),
            new StorageProfileDefinition(
                "000000", "backup-secure", StorageBackendType.AWS_S3, "",
                "aws:default-chain", "eu-central-1", false,
                EnumSet.of(StorageCapability.OBJECT_LOCK, StorageCapability.VERSIONING),
                "", AccessPolicyType.PRIVATE, true
            )
        );
        List<StorageBindingDefinition> bindings = List.of(
            new StorageBindingDefinition("000000", "attachments", "main", "smartdock", null, true),
            new StorageBindingDefinition("000000", "avatars", "media", "smartdock-avatars", null, false),
            new StorageBindingDefinition("000000", "backups", "backup-secure", "smartdock-backups", null, false)
        );

        long rev1 = profileRegistry.applySnapshot(profiles, bindings);
        assertThat(rev1).isEqualTo(1L);
        // Re-applying identical snapshot is idempotent
        assertThat(profileRegistry.applySnapshot(profiles, bindings)).isEqualTo(1L);

        StorageBindingRegistry bindingRegistry = new StorageBindingRegistry(profileRegistry);
        assertThat(bindingRegistry.resolveForBizSource("000000", "OTHER").profile().backend())
            .isEqualTo(StorageBackendType.SEAWEEDFS);
        assertThat(bindingRegistry.resolveForBizSource("000000", "AVATAR").profile().backend())
            .isEqualTo(StorageBackendType.RUSTFS);
        assertThat(bindingRegistry.resolveForBizSource("000000", "BACKUP").profile().backend())
            .isEqualTo(StorageBackendType.AWS_S3);
        // Unmapped purpose in tenant 000000 falls back to tenant 000000's defaultBinding ("attachments" -> "main")
        assertThat(bindingRegistry.resolve("000000", "custom-purpose").profile().name()).isEqualTo("main");

        // Adapter sharing: calling portForProfile twice returns exact same instance
        ObjectStoragePort p1 = profileRegistry.portForProfile("000000", "main");
        ObjectStoragePort p2 = profileRegistry.portForProfile("000000", "main");
        assertThat(p1).isSameAs(p2);

        // Deleting in-use profile fails closed
        assertThatThrownBy(() -> profileRegistry.removeProfile("000000", "main", Set.of()))
            .isInstanceOf(OssException.class)
            .hasMessageContaining("actively referenced");

        // Add an unbound profile, verify it cannot be deleted if referenced by sys_oss records, then delete when free
        List<StorageProfileDefinition> withExtra = List.of(
            profiles.get(0),
            profiles.get(1),
            profiles.get(2),
            new StorageProfileDefinition(
                "000000", "temp-archive", StorageBackendType.SILO, "http://silo:9000",
                "env:SMARTDOCK_MAIN_CREDS", "us-east-1", true, Set.of(), "", AccessPolicyType.PRIVATE, false
            )
        );
        long rev2 = profileRegistry.applySnapshot(withExtra, bindings);
        assertThat(rev2).isEqualTo(2L);
        assertThatThrownBy(() -> profileRegistry.removeProfile("000000", "temp-archive", Set.of("temp-archive")))
            .isInstanceOf(OssException.class)
            .hasMessageContaining("sys_oss");
        long rev3 = profileRegistry.removeProfile("000000", "temp-archive", Set.of());
        assertThat(rev3).isEqualTo(3L);
        assertThat(profileRegistry.findProfile("000000", "temp-archive")).isEmpty();
    }

    @Test
    void exceptionsE12E13AndE14FailClosedWithoutLeakingSecretsOrCrossingTenants() {
        String topSecret = "SUPER_SECRET_DO_NOT_LOG_999";
        Map<String, String> env = new HashMap<>();
        env.put("GOOD_CREDS", "ak:" + topSecret);
        env.put("MALFORMED_CREDS", topSecret); // missing colon separator!

        StorageCapabilityRegistry capRegistry = new StorageCapabilityRegistry();
        CredentialRefResolver credResolver = mockCredResolver(env, Map.of());
        StorageProfileRegistry profileRegistry = new StorageProfileRegistry(
            capRegistry,
            credResolver,
            (def, props) -> stubPort(def.name(), capRegistry.capabilitiesFor(def.backend()), def.accessPolicy(), true)
        );

        // Seed a valid initial snapshot so we can prove failed runtime reloads preserve the active snapshot (E12)
        StorageProfileDefinition validMain = new StorageProfileDefinition(
            "tenant-a", "main", StorageBackendType.SEAWEEDFS, "http://seaweedfs:8333",
            "env:GOOD_CREDS", "us-east-1", true, Set.of(), "http://127.0.0.1/oss", AccessPolicyType.PUBLIC, false
        );
        StorageBindingDefinition validBind = new StorageBindingDefinition(
            "tenant-a", "attachments", "main", "bucket-a", null, false
        );
        assertThat(profileRegistry.applySnapshot(List.of(validMain), List.of(validBind))).isEqualTo(1L);

        // E12a: Unresolvable credentialRef fails closed without exposing any secret
        StorageProfileDefinition missingCredProfile = new StorageProfileDefinition(
            "tenant-a", "bad-cred", StorageBackendType.SEAWEEDFS, "http://seaweedfs:8333",
            "env:DOES_NOT_EXIST", "us-east-1", true, Set.of(), "", AccessPolicyType.PUBLIC, false
        );
        assertThatThrownBy(() -> profileRegistry.applySnapshot(List.of(missingCredProfile), List.of()))
            .isInstanceOf(OssException.class)
            .hasMessageContaining("env:DOES_NOT_EXIST")
            .satisfies(ex -> assertThat(ex.getMessage()).doesNotContain(topSecret));

        // E12b: Malformed credential format never prints the raw secret value!
        StorageProfileDefinition malformedCredProfile = new StorageProfileDefinition(
            "tenant-a", "malformed", StorageBackendType.SEAWEEDFS, "http://seaweedfs:8333",
            "env:MALFORMED_CREDS", "us-east-1", true, Set.of(), "", AccessPolicyType.PUBLIC, false
        );
        assertThatThrownBy(() -> profileRegistry.applySnapshot(List.of(malformedCredProfile), List.of()))
            .isInstanceOf(OssException.class)
            .hasMessageContaining("env:MALFORMED_CREDS")
            .satisfies(ex -> assertThat(ex.getMessage()).doesNotContain(topSecret));
        assertThat(credResolver.resolve("env:GOOD_CREDS").toString()).doesNotContain(topSecret);

        // E12c: Unknown profile or migration target in binding fails closed; active snapshot remains at revision 1
        StorageBindingDefinition unknownTarget = new StorageBindingDefinition(
            "tenant-a", "attachments", "main", "bucket-a", "nonexistent-target", true
        );
        assertThatThrownBy(() -> profileRegistry.applySnapshot(List.of(validMain), List.of(unknownTarget)))
            .isInstanceOf(OssException.class)
            .hasMessageContaining("nonexistent-target");
        assertThat(profileRegistry.currentRevision()).isEqualTo(1L);

        // E13a: Garage profile requiring Object Lock & versioning fails closed with profile name & missing caps
        StorageProfileDefinition invalidGarage = new StorageProfileDefinition(
            "tenant-a", "garage-immutable", StorageBackendType.GARAGE, "http://garage:3900",
            "env:GOOD_CREDS", "us-east-1", true,
            EnumSet.of(StorageCapability.OBJECT_LOCK, StorageCapability.VERSIONING),
            "", AccessPolicyType.PRIVATE, false
        );
        assertThatThrownBy(() -> profileRegistry.applySnapshot(List.of(invalidGarage), List.of()))
            .isInstanceOf(UnsupportedCapabilityException.class)
            .hasMessageContaining("garage-immutable")
            .hasMessageContaining("objectLock")
            .hasMessageContaining("versioning");

        // E13b: Binding "backups" to Garage (or migrating "backups" to Garage) fails closed even if profile didn't list them
        StorageProfileDefinition plainGarage = new StorageProfileDefinition(
            "tenant-a", "garage-plain", StorageBackendType.GARAGE, "http://garage:3900",
            "env:GOOD_CREDS", "us-east-1", true, Set.of(), "", AccessPolicyType.PRIVATE, false
        );
        StorageBindingDefinition backupsToGarage = new StorageBindingDefinition(
            "tenant-a", "backups", "main", "backups-bucket", "garage-plain", false
        );
        assertThatThrownBy(() -> profileRegistry.applySnapshot(
            List.of(validMain, plainGarage),
            List.of(validBind, backupsToGarage)
        )).isInstanceOf(UnsupportedCapabilityException.class)
            .hasMessageContaining("backups")
            .hasMessageContaining("garage-plain");

        // E14: Tenant isolation — tenant-b cannot fall back to tenant-a's profile, and tenant-a without default rejects unknown purpose
        StorageBindingRegistry bindingRegistry = new StorageBindingRegistry(profileRegistry);
        assertThatThrownBy(() -> bindingRegistry.resolve("tenant-b", "attachments"))
            .isInstanceOf(OssException.class)
            .hasMessageContaining("tenant-b")
            .hasMessageContaining("E14");
        assertThatThrownBy(() -> bindingRegistry.resolve("tenant-a", "unmapped-bucket"))
            .isInstanceOf(OssException.class)
            .hasMessageContaining("unmapped-bucket")
            .hasMessageContaining("E14");
        assertThatThrownBy(() -> bindingRegistry.resolve(" ", "attachments"))
            .isInstanceOf(OssException.class);
    }

    @Test
    void legacySysOssConfigSynthesisPublicOssReadRoutingAndExceptionE15DegradedProbeWork() throws Exception {
        OssProperties legacyMinio = new OssProperties();
        legacyMinio.setTenantId("000000");
        legacyMinio.setEndpoint("minio:9000");
        legacyMinio.setDomain("http://127.0.0.1/oss");
        legacyMinio.setBucketName("smartdock");
        legacyMinio.setAccessKey("legacy-ak");
        legacyMinio.setSecretKey("legacy-sk");
        legacyMinio.setAccessPolicy("1");
        legacyMinio.setIsHttps("N");

        StorageCapabilityRegistry capRegistry = new StorageCapabilityRegistry();
        CredentialRefResolver credResolver = mockCredResolver(
            Map.of("ARCHIVE_CREDS", "arc-ak:arc-sk"),
            Map.of("minio", new StorageCredentials("legacy:sys_oss_config:minio", "legacy-ak", "legacy-sk"))
        );

        AtomicBoolean archiveReachable = new AtomicBoolean(false);
        StorageProfileRegistry profileRegistry = new StorageProfileRegistry(
            capRegistry,
            credResolver,
            (def, props) -> {
                ObjectStoragePort port = mock(ObjectStoragePort.class);
                StorageCapabilities caps = capRegistry.capabilitiesFor(def.backend());
                when(port.profileName()).thenReturn(def.name());
                when(port.capabilities()).thenReturn(caps);
                when(port.accessPolicy()).thenReturn(def.accessPolicy());
                when(port.health()).thenAnswer(inv -> {
                    boolean up = !"archive".equals(def.name()) || archiveReachable.get();
                    return up
                        ? HealthStatus.up(def.backend().id(), "s3:HeadBucket", "ok", caps)
                        : HealthStatus.down(def.backend().id(), "s3:HeadBucket", "unreachable", caps);
                });
                when(port.get(any(ObjectRef.class))).thenAnswer(inv -> {
                    ObjectRef ref = inv.getArgument(0);
                    byte[] bytes = ("legacy-ok:" + ref.key()).getBytes(StandardCharsets.UTF_8);
                    return new ObjectStream(ref, new ByteArrayInputStream(bytes), bytes.length, "text/plain", "\"e1\"");
                });
                return port;
            }
        );

        // Existing installation fallback from sys_oss_config ("minio")
        long rev = profileRegistry.initializeFromLegacyConfig("000000", "minio", legacyMinio, null);
        assertThat(rev).isEqualTo(1L);
        assertThat(profileRegistry.findProfile("000000", "minio")).isPresent();
        assertThat(profileRegistry.findProfile("000000", "minio").get().backend()).isEqualTo(StorageBackendType.MINIO);

        StorageBindingRegistry bindingRegistry = new StorageBindingRegistry(profileRegistry);
        PublicOssReadRouter router = new PublicOssReadRouter(
            bindingRegistry,
            (bucket, key) -> !key.contains("blocked")
        );

        try (PublicOssReadRouter.RoutedOssObject routed =
                 router.routePublicRead("000000", "/oss/smartdock/2027/01/02/hello.txt")) {
            assertThat(routed.profileName()).isEqualTo("minio");
            assertThat(new String(routed.stream().readAllBytes(), StandardCharsets.UTF_8))
                .isEqualTo("legacy-ok:2027/01/02/hello.txt");
        }

        // Blocked by review gate or path traversal fails closed
        assertThatThrownBy(() -> router.routePublicRead("000000", "/oss/smartdock/blocked.txt"))
            .isInstanceOf(OssException.class)
            .hasMessageContaining("blocked");
        assertThatThrownBy(() -> PublicOssReadRouter.parseOssPath("/oss/smartdock/../etc/passwd"))
            .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> PublicOssReadRouter.parseOssPath("/oss/onlybucket"))
            .isInstanceOf(IllegalArgumentException.class);

        // Exception E15 + Private bucket /oss/ denial
        StorageProfileDefinition mainUp = profileRegistry.findProfile("000000", "minio").orElseThrow();
        StorageProfileDefinition archiveDown = new StorageProfileDefinition(
            "000000", "archive", StorageBackendType.CEPH, "http://ceph:8000",
            "env:ARCHIVE_CREDS", "us-east-1", true, Set.of(), "", AccessPolicyType.PRIVATE, false
        );
        profileRegistry.applySnapshot(
            List.of(mainUp, archiveDown),
            List.of(
                new StorageBindingDefinition("000000", "smartdock", "minio", "smartdock", null, true),
                new StorageBindingDefinition("000000", "archive-bucket", "archive", "archive-raw", null, false)
            )
        );

        Map<String, HealthStatus> firstProbe = profileRegistry.probeAllProfiles();
        assertThat(firstProbe.get("000000:minio").status()).isEqualTo(HealthStatus.Status.UP);
        assertThat(firstProbe.get("000000:archive").status()).isEqualTo(HealthStatus.Status.DEGRADED);

        // Reconnects later -> re-probe transitions DEGRADED -> UP
        archiveReachable.set(true);
        Map<String, HealthStatus> secondProbe = profileRegistry.probeAllProfiles();
        assertThat(secondProbe.get("000000:archive").status()).isEqualTo(HealthStatus.Status.UP);

        // Private profile denies anonymous /oss/ read
        assertThatThrownBy(() -> router.routePublicRead("000000", "/oss/archive-bucket/secret.pdf"))
            .isInstanceOf(OssException.class)
            .hasMessageContaining("Anonymous /oss/ read is not allowed");
    }

    @Test
    void declarativeStoragePropertiesAndAutoConfigurationLoadSnapshotAtStartup() throws Exception {
        StorageProperties props = new StorageProperties();
        props.setBackend("minio");
        props.setDefaultTenantId("000000");

        StorageProfileProperties.ProfileEntry entry = new StorageProfileProperties.ProfileEntry();
        entry.setBackend("seaweedfs");
        entry.setEndpoint("http://127.0.0.1:8333");
        entry.setCredentialRef("aws:default-chain");
        entry.setRequiredCapabilities(List.of("presignGet, multipart"));
        props.getProfiles().put("main", entry);

        StorageProfileProperties.BindingEntry bind = new StorageProfileProperties.BindingEntry();
        bind.setProfile("main");
        bind.setBucket("smartdock");
        props.getBindings().put("attachments", bind);

        StorageAutoConfiguration autoCfg = new StorageAutoConfiguration();
        StorageCapabilityRegistry capReg = autoCfg.storageCapabilityRegistry();
        CredentialRefResolver resolver = mockCredResolver(
            Map.of("STORAGE_ACCESS_KEY", "ak", "STORAGE_SECRET_KEY", "sk"),
            Map.of()
        );
        StorageProfileRegistry reg = autoCfg.storageProfileRegistry(capReg, resolver);
        StorageBindingRegistry bindReg = autoCfg.storageBindingRegistry(reg);
        assertThat(autoCfg.publicOssReadRouter(bindReg)).isNotNull();

        autoCfg.storageProfileRegistryStartupValidator(props, reg).run(new DefaultApplicationArguments());
        assertThat(reg.currentRevision()).isEqualTo(1L);
        assertThat(bindReg.resolveForBizSource("000000", "OTHER").profile().name()).isEqualTo("main");
    }
}
