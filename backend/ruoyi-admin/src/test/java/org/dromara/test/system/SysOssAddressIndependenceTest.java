package org.dromara.test.system;

import com.fasterxml.jackson.databind.ObjectMapper;
import io.github.linpeilie.Converter;
import org.dromara.common.core.exception.ServiceException;
import org.dromara.common.core.utils.SpringUtils;
import org.dromara.common.oss.address.AddressMigrationState;
import org.dromara.common.oss.address.OssAddressNormalizer;
import org.dromara.common.oss.capability.StorageBackendType;
import org.dromara.common.oss.capability.StorageCapabilityRegistry;
import org.dromara.common.oss.enums.AccessPolicyType;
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
import org.dromara.common.satoken.utils.LoginHelper;
import org.dromara.system.domain.SysOss;
import org.dromara.system.domain.vo.SysOssVo;
import org.dromara.system.mapper.SysOssMapper;
import org.dromara.system.service.FileGuardChecker;
import org.dromara.system.service.FileReviewGate;
import org.dromara.system.service.StorageWriteFreezeGuard;
import org.dromara.system.service.impl.SysOssServiceImpl;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.MockedStatic;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.context.ApplicationContext;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.support.StaticApplicationContext;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.transaction.support.TransactionCallback;
import org.springframework.transaction.support.TransactionTemplate;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Integration-level unit tests verifying {@link SysOssServiceImpl} profile+key persistence,
 * dynamic read-time URL generation across public base URL changes, deletion strictly via
 * {@link ObjectRef} without {@code removeBaseUrl}, and refusal to delete {@code QUARANTINED} records (SMD-53).
 */
@Tag("local")
class SysOssAddressIndependenceTest {

    private static final String TENANT = "000000";

    private ApplicationContext previousContext;
    private StaticApplicationContext ctx;

    @BeforeEach
    void setUpSpringContext() {
        previousContext = SpringUtils.getApplicationContext();
        ctx = new StaticApplicationContext();
        ctx.getEnvironment().getSystemProperties().put("tenant.enable", "true");
        ctx.getBeanFactory().registerSingleton("objectMapper", new ObjectMapper());
        ctx.getBeanFactory().registerSingleton("converter", mock(Converter.class));
        ctx.getBeanFactory().registerSingleton("storageWriteFreezeGuard", new StorageWriteFreezeGuard(new MockEnvironment()));
        ctx.refresh();
        new SpringUtils().setApplicationContext(ctx);
    }

    @AfterEach
    void restoreSpringContext() {
        if (previousContext != null) {
            new SpringUtils().setApplicationContext(previousContext);
        }
        if (ctx != null) {
            ctx.close();
        }
    }

    @Test
    void uploadStoresProfileAndKeyChangingPublicBaseUrlDoesNotBreakDeleteAndQuarantinedDeleteFailsClosed() {
        SysOssMapper mapper = mock(SysOssMapper.class);
        TransactionTemplate tx = mock(TransactionTemplate.class);
        when(tx.execute(any())).thenAnswer(inv -> {
            TransactionCallback<?> cb = inv.getArgument(0);
            return cb.doInTransaction(null);
        });
        ApplicationEventPublisher events = mock(ApplicationEventPublisher.class);

        AtomicReference<String> currentPublicBase = new AtomicReference<>("https://domain-v1.example.org/oss/attachments");
        List<ObjectRef> deletedRefs = new ArrayList<>();

        ObjectStoragePort trackingPort = new ObjectStoragePort() {
            @Override
            public StoredObject put(PutObjectCommand cmd) {
                return new StoredObject(cmd.ref(), "\"etag-1\"", publicUrl(cmd.ref()), cmd.contentLength(), cmd.contentType());
            }

            @Override
            public ObjectStream get(ObjectRef ref) {
                return new ObjectStream(ref, new ByteArrayInputStream("body".getBytes(StandardCharsets.UTF_8)), 4L, "text/plain", "\"e\"");
            }

            @Override
            public void delete(ObjectRef ref) {
                deletedRefs.add(ref);
            }

            @Override
            public boolean exists(ObjectRef ref) {
                return true;
            }

            @Override
            public PresignedUrl presignGet(ObjectRef ref, Duration ttl) {
                return new PresignedUrl("https://presigned.example.org/" + ref.key(), ttl, Instant.now().plus(ttl));
            }

            @Override
            public PresignedUrl presignPut(ObjectRef ref, Duration ttl, Map<String, String> metadata) {
                return new PresignedUrl("https://presigned.example.org/" + ref.key(), ttl, Instant.now().plus(ttl));
            }

            @Override
            public String publicUrl(ObjectRef ref) {
                return currentPublicBase.get() + "/" + ref.key();
            }

            @Override
            public StorageCapabilities capabilities() {
                return StorageCapabilities.allSupported();
            }

            @Override
            public HealthStatus health() {
                return HealthStatus.up("long-enterprise-profile-main", "test", "ok", capabilities());
            }

            @Override
            public String profileName() {
                return "long-enterprise-profile-main";
            }

            @Override
            public AccessPolicyType accessPolicy() {
                return AccessPolicyType.PUBLIC;
            }

            @Override
            public String generateKey(String suffix) {
                return "2027/01/02/notes" + suffix;
            }

            @Override
            public String resolveKey(String pathOrUrl) {
                throw new AssertionError("resolveKey / removeBaseUrl MUST NOT be called during profile+key deletion!");
            }
        };

        StorageCapabilityRegistry capReg = new StorageCapabilityRegistry();
        CredentialRefResolver credResolver = new CredentialRefResolver(
            Map.of("P_CRED", "ak:sk")::get,
            k -> new StorageCredentials("legacy:sys_oss_config:" + k, "ak", "sk")
        );
        StorageProfileRegistry profileRegistry = new StorageProfileRegistry(
            capReg,
            credResolver,
            (def, props) -> trackingPort
        );
        profileRegistry.applySnapshot(
            List.of(new StorageProfileDefinition(
                TENANT, "long-enterprise-profile-main", StorageBackendType.SEAWEEDFS, "http://objectstore:8333",
                "env:P_CRED", "us-east-1", true, Set.of(), "https://domain-v1.example.org/oss/attachments",
                AccessPolicyType.PUBLIC, true
            )),
            List.of(new StorageBindingDefinition(TENANT, "attachments", "long-enterprise-profile-main", "smartdock", null, true))
        );
        StorageBindingRegistry bindingRegistry = new StorageBindingRegistry(profileRegistry);
        OssAddressNormalizer normalizer = new OssAddressNormalizer(
            Map.of("minio", "long-enterprise-profile-main"),
            List.of(new OssAddressNormalizer.KnownEndpointRule("long-enterprise-profile-main", "https://domain-v2.example.org/oss/attachments", null))
        );

        ctx.getBeanFactory().registerSingleton("storageBindingRegistry", bindingRegistry);
        ctx.getBeanFactory().registerSingleton("ossAddressNormalizer", normalizer);

        ObjectProvider<FileReviewGate> emptyReview = ctx.getBeanProvider(FileReviewGate.class);
        ObjectProvider<FileGuardChecker> emptyGuard = ctx.getBeanProvider(FileGuardChecker.class);
        ObjectProvider<StorageWriteFreezeGuard> freezeProvider = ctx.getBeanProvider(StorageWriteFreezeGuard.class);
        ObjectProvider<StorageBindingRegistry> bindingProvider = ctx.getBeanProvider(StorageBindingRegistry.class);
        ObjectProvider<OssAddressNormalizer> normProvider = ctx.getBeanProvider(OssAddressNormalizer.class);

        SysOssServiceImpl service = new SysOssServiceImpl(
            mapper, tx, events, emptyReview, emptyGuard, freezeProvider, bindingProvider, normProvider
        );
        ctx.getBeanFactory().registerSingleton("sysOssServiceImpl", service);

        when(mapper.insert(any(SysOss.class))).thenAnswer(inv -> {
            SysOss row = inv.getArgument(0);
            row.setOssId(9001L);
            return 1;
        });

        MockMultipartFile uploadFile = new MockMultipartFile(
            "file", "notes.txt", "text/plain", "hello".getBytes(StandardCharsets.UTF_8)
        );
        SysOssVo uploaded;
        try (MockedStatic<LoginHelper> loginMock = mockStatic(LoginHelper.class)) {
            loginMock.when(LoginHelper::getUserId).thenReturn(1L);
            loginMock.when(LoginHelper::getTenantId).thenReturn(TENANT);
            uploaded = service.upload(uploadFile, "OTHER", null);
        }

        ArgumentCaptor<SysOss> insertedCaptor = ArgumentCaptor.forClass(SysOss.class);
        verify(mapper).insert(insertedCaptor.capture());
        SysOss persisted = insertedCaptor.getValue();
        assertThat(persisted.getStorageProfile()).isEqualTo("long-enterprise-profile-main");
        assertThat(persisted.getObjectKey()).isEqualTo("2027/01/02/notes.txt");
        assertThat(persisted.getService()).hasSize(20);
        assertThat(persisted.getAddressState()).isEqualTo(AddressMigrationState.MIGRATED.name());
        assertThat(uploaded.getUrl()).isEqualTo("https://domain-v1.example.org/oss/attachments/2027/01/02/notes.txt");

        // 2. Rotate public base URL to domain-v2 -> dynamic URL reflects v2 AND deletion deletes by ObjectRef(profile, key)
        currentPublicBase.set("https://domain-v2.example.org/oss/attachments");
        when(mapper.selectByIds(List.of(9001L))).thenReturn(List.of(persisted));
        when(mapper.deleteByIds(List.of(9001L))).thenReturn(1);

        Boolean deletedOk = service.deleteWithValidByIds(List.of(9001L), true);
        assertThat(deletedOk).isTrue();
        assertThat(deletedRefs).containsExactly(ObjectRef.of("long-enterprise-profile-main", "2027/01/02/notes.txt"));

        // 3. Quarantined row deletion MUST be refused without deleting anything from storage or DB (E24)
        deletedRefs.clear();
        SysOss quarantined = new SysOss();
        quarantined.setOssId(9002L);
        quarantined.setService("minio");
        quarantined.setFileName("wrong/key.txt");
        quarantined.setUrl("https://domain-v1.example.org/oss/attachments/other/key.txt");
        quarantined.setAddressState(AddressMigrationState.QUARANTINED.name());
        when(mapper.selectByIds(List.of(9002L))).thenReturn(List.of(quarantined));

        assertThatThrownBy(() -> service.deleteWithValidByIds(List.of(9002L), true))
            .isInstanceOf(ServiceException.class)
            .hasMessageContaining("E24");
        assertThat(deletedRefs).isEmpty();
        verify(mapper, never()).deleteByIds(List.of(9002L));

        // 4. External URL record deletes only DB row without calling storage.delete (E25)
        SysOss external = new SysOss();
        external.setOssId(9003L);
        external.setUrl("https://example.com/external.pdf");
        external.setAddressState(AddressMigrationState.EXTERNAL.name());
        when(mapper.selectByIds(List.of(9003L))).thenReturn(List.of(external));
        when(mapper.deleteByIds(List.of(9003L))).thenReturn(1);

        assertThat(service.deleteWithValidByIds(List.of(9003L), true)).isTrue();
        assertThat(deletedRefs).isEmpty();
    }
}
