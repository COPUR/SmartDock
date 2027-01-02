package org.dromara.system.service;

import org.dromara.common.core.exception.ServiceException;
import org.dromara.system.domain.SysOss;
import org.dromara.system.mapper.SysOssMapper;
import org.dromara.system.service.impl.SysOssServiceImpl;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.transaction.support.TransactionTemplate;

import java.nio.charset.StandardCharsets;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Unit tests for {@link StorageWriteFreezeGuard} in {@code ruoyi-system} (SMD-49 JaCoCo >= 85% gate).
 */
@Tag("local")
class StorageWriteFreezeGuardTest {

    @AfterEach
    void resetSystemProperty() {
        System.clearProperty(StorageWriteFreezeGuard.PROPERTY_KEY);
    }

    @Test
    void evaluatesTruthyAndFalsyFreezeFlagsAcrossEnvironmentAndSystemProperties() {
        MockEnvironment env = new MockEnvironment();
        StorageWriteFreezeGuard guard = new StorageWriteFreezeGuard(env);

        assertThat(guard.isWriteFrozen()).isFalse();
        assertThatCode(() -> guard.assertWritable("upload")).doesNotThrowAnyException();

        for (String truthy : List.of("true", "1", "yes", "ON")) {
            env.setProperty(StorageWriteFreezeGuard.PROPERTY_KEY, truthy);
            assertThat(guard.isWriteFrozen()).isTrue();
            assertThatThrownBy(() -> guard.assertWritable("upload"))
                .isInstanceOf(ServiceException.class)
                .hasMessageContaining("维护写冻结");
        }

        env.setProperty(StorageWriteFreezeGuard.PROPERTY_KEY, "false");
        assertThat(guard.isWriteFrozen()).isFalse();

        System.setProperty(StorageWriteFreezeGuard.PROPERTY_KEY, "yes");
        assertThat(guard.isWriteFrozen()).isTrue();
        System.setProperty(StorageWriteFreezeGuard.PROPERTY_KEY, "0");
        assertThat(guard.isWriteFrozen()).isFalse();

        StorageWriteFreezeGuard nullEnvGuard = new StorageWriteFreezeGuard(null);
        assertThat(nullEnvGuard.isWriteFrozen()).isFalse();
    }

    @Test
    @SuppressWarnings("unchecked")
    void sysOssServiceBlocksWritesWhenFreezeGuardActive() {
        SysOssMapper mapper = mock(SysOssMapper.class);
        TransactionTemplate txTemplate = mock(TransactionTemplate.class);
        ApplicationEventPublisher publisher = mock(ApplicationEventPublisher.class);
        ObjectProvider<FileReviewGate> gateProvider = mock(ObjectProvider.class);
        ObjectProvider<FileGuardChecker> guardProvider = mock(ObjectProvider.class);
        ObjectProvider<StorageWriteFreezeGuard> freezeProvider = mock(ObjectProvider.class);

        MockEnvironment env = new MockEnvironment().withProperty(StorageWriteFreezeGuard.PROPERTY_KEY, "true");
        when(freezeProvider.getIfAvailable()).thenReturn(new StorageWriteFreezeGuard(env));

        SysOssServiceImpl service = new SysOssServiceImpl(
            mapper,
            txTemplate,
            publisher,
            gateProvider,
            guardProvider,
            freezeProvider
        );

        MockMultipartFile file = new MockMultipartFile(
            "file", "a.txt", "text/plain", "x".getBytes(StandardCharsets.UTF_8)
        );
        assertThatThrownBy(() -> service.upload(file))
            .isInstanceOf(ServiceException.class)
            .hasMessageContaining("维护写冻结");
        verify(mapper, never()).insert(any(SysOss.class));
    }
}
