package org.dromara.test.system;

import org.dromara.common.core.exception.ServiceException;
import org.dromara.system.domain.SysOss;
import org.dromara.system.mapper.SysOssMapper;
import org.dromara.system.service.FileGuardChecker;
import org.dromara.system.service.FileReviewGate;
import org.dromara.system.service.StorageWriteFreezeGuard;
import org.dromara.system.service.impl.SysOssServiceImpl;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.transaction.support.TransactionTemplate;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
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
 * Unit tests for SMD-49 short write-freeze enforcement across OSS write/delete paths.
 */
@Tag("local")
class StorageMigrationWriteFreezeTest {

    private static final String FREEZE_PROP = "smartdock.storage.write-freeze";

    @AfterEach
    void clearSystemProperty() {
        System.clearProperty(FREEZE_PROP);
    }

    @Test
    void writeFreezeGuardEvaluatesEnvironmentAndSystemPropertiesFailClosed() {
        MockEnvironment env = new MockEnvironment();
        StorageWriteFreezeGuard guard = new StorageWriteFreezeGuard(env);

        assertThat(guard.isWriteFrozen()).isFalse();
        assertThatCode(() -> guard.assertWritable("upload")).doesNotThrowAnyException();

        env.setProperty(FREEZE_PROP, "true");
        assertThat(guard.isWriteFrozen()).isTrue();
        assertThatThrownBy(() -> guard.assertWritable("upload"))
            .isInstanceOf(ServiceException.class)
            .hasMessageContaining("维护写冻结");

        env.setProperty(FREEZE_PROP, "false");
        System.setProperty(FREEZE_PROP, "1");
        assertThat(guard.isWriteFrozen()).isTrue();
        assertThatThrownBy(() -> guard.assertWritable("delete"))
            .isInstanceOf(ServiceException.class)
            .hasMessageContaining("delete");
    }

    @Test
    @SuppressWarnings("unchecked")
    void sysOssServiceRejectsMultipartFileUploadFileUploadAndDeleteDuringWriteFreeze() throws Exception {
        SysOssMapper mapper = mock(SysOssMapper.class);
        TransactionTemplate txTemplate = mock(TransactionTemplate.class);
        ApplicationEventPublisher publisher = mock(ApplicationEventPublisher.class);
        ObjectProvider<FileReviewGate> gateProvider = mock(ObjectProvider.class);
        ObjectProvider<FileGuardChecker> guardProvider = mock(ObjectProvider.class);
        ObjectProvider<StorageWriteFreezeGuard> freezeProvider = mock(ObjectProvider.class);

        MockEnvironment env = new MockEnvironment().withProperty(FREEZE_PROP, "true");
        StorageWriteFreezeGuard guard = new StorageWriteFreezeGuard(env);
        when(freezeProvider.getIfAvailable()).thenReturn(guard);

        SysOssServiceImpl service = new SysOssServiceImpl(
            mapper,
            txTemplate,
            publisher,
            gateProvider,
            guardProvider,
            freezeProvider
        );

        MockMultipartFile multipart = new MockMultipartFile(
            "file",
            "freeze-probe.txt",
            "text/plain",
            "frozen".getBytes(StandardCharsets.UTF_8)
        );
        assertThatThrownBy(() -> service.upload(multipart, "OTHER", null))
            .isInstanceOf(ServiceException.class)
            .hasMessageContaining("维护写冻结");

        Path tmp = Files.createTempFile("smd49-freeze-", ".txt");
        try {
            Files.writeString(tmp, "frozen-file");
            File file = tmp.toFile();
            assertThatThrownBy(() -> service.upload(file))
                .isInstanceOf(ServiceException.class)
                .hasMessageContaining("维护写冻结");
        } finally {
            Files.deleteIfExists(tmp);
        }

        assertThatThrownBy(() -> service.deleteWithValidByIds(List.of(101L), true))
            .isInstanceOf(ServiceException.class)
            .hasMessageContaining("维护写冻结");

        verify(mapper, never()).insert(any(SysOss.class));
        verify(mapper, never()).deleteByIds(any());
    }
}
