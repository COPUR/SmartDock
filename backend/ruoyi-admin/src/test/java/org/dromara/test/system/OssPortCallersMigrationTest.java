package org.dromara.test.system;

import com.smartdock.assistant.support.OssTextExtractor;
import org.dromara.common.core.utils.SpringUtils;
import org.dromara.common.oss.enums.AccessPolicyType;
import org.dromara.common.oss.factory.OssFactory;
import org.dromara.common.oss.port.ObjectRef;
import org.dromara.common.oss.port.ObjectStoragePort;
import org.dromara.common.oss.port.ObjectStream;
import org.dromara.common.oss.port.PresignedUrl;
import org.dromara.common.oss.port.StorageCapabilities;
import org.dromara.common.oss.port.StorageCapability;
import org.dromara.system.domain.SysOss;
import org.dromara.system.domain.vo.SysOssVo;
import org.dromara.system.mapper.SysOssMapper;
import org.dromara.system.service.FileGuardChecker;
import org.dromara.system.service.FileReviewGate;
import org.dromara.system.service.impl.SysOssServiceImpl;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.transaction.support.TransactionTemplate;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.EnumSet;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Verifies SysOssServiceImpl and OssTextExtractor operate cleanly through {@link ObjectStoragePort}
 * across MinIO transition, Silo/ELS, and AWS S3 / private presigned degradation modes (SMD-48).
 */
@Tag("local")
class OssPortCallersMigrationTest {

    @Test
    @SuppressWarnings("unchecked")
    void sysOssServiceStreamsPreviewDownloadDeleteAndPresignedFallbackThroughPort() throws Exception {
        SysOssMapper mapper = mock(SysOssMapper.class);
        TransactionTemplate txTemplate = mock(TransactionTemplate.class);
        ApplicationEventPublisher publisher = mock(ApplicationEventPublisher.class);
        ObjectProvider<FileReviewGate> gateProvider = mock(ObjectProvider.class);
        ObjectProvider<FileGuardChecker> guardProvider = mock(ObjectProvider.class);

        SysOssServiceImpl service = new SysOssServiceImpl(
            mapper,
            txTemplate,
            publisher,
            gateProvider,
            guardProvider
        );

        SysOssVo vo = new SysOssVo();
        vo.setOssId(48L);
        vo.setService("aws-s3");
        vo.setFileName("2027/01/02/report.txt");
        vo.setOriginalName("report.txt");
        vo.setFileSuffix(".txt");
        vo.setUrl("https://smartdock.s3.eu-central-1.amazonaws.com/2027/01/02/report.txt");
        when(mapper.selectVoById(48L)).thenReturn(vo);

        SysOss entity = new SysOss();
        entity.setOssId(48L);
        entity.setService("aws-s3");
        entity.setFileName("2027/01/02/report.txt");
        when(mapper.selectByIds(List.of(48L))).thenReturn(List.of(entity));
        when(mapper.deleteByIds(List.of(48L))).thenReturn(1);

        ObjectStoragePort port = mock(ObjectStoragePort.class);
        when(port.accessPolicy()).thenReturn(AccessPolicyType.PRIVATE);
        when(port.capabilities()).thenReturn(StorageCapabilities.of(EnumSet.of(StorageCapability.PRESIGN_GET)));
        when(port.presignGet(any(ObjectRef.class), any(Duration.class))).thenReturn(
            new PresignedUrl("https://smartdock.s3.eu-central-1.amazonaws.com/2027/01/02/report.txt?X-Amz-Expires=120",
                Duration.ofSeconds(120),
                Instant.now().plusSeconds(120))
        );
        when(port.get(any(ObjectRef.class))).thenAnswer(inv -> new ObjectStream(
            inv.getArgument(0),
            new ByteArrayInputStream("hello-card-d".getBytes(StandardCharsets.UTF_8)),
            12L,
            "text/plain",
            "\"etag-48\""
        ));

        try (MockedStatic<OssFactory> ossFactoryMock = mockStatic(OssFactory.class);
             MockedStatic<SpringUtils> springUtilsMock = mockStatic(SpringUtils.class)) {
            ossFactoryMock.when(() -> OssFactory.port("aws-s3")).thenReturn(port);
            springUtilsMock.when(() -> SpringUtils.getAopProxy(service)).thenReturn(service);

            List<SysOssVo> listed = service.listByIds(List.of(48L));
            assertThat(listed).hasSize(1);
            assertThat(listed.get(0).getUrl()).contains("X-Amz-Expires=120");

            MockHttpServletResponse dlResp = new MockHttpServletResponse();
            service.download(48L, dlResp);
            assertThat(dlResp.getContentAsString()).isEqualTo("hello-card-d");

            MockHttpServletResponse previewResp = new MockHttpServletResponse();
            service.preview(48L, previewResp);
            assertThat(previewResp.getContentAsString()).isEqualTo("hello-card-d");

            assertThat(service.deleteWithValidByIds(List.of(48L), false)).isTrue();
            verify(port).delete(ObjectRef.of("aws-s3", "2027/01/02/report.txt"));
        }
    }

    @Test
    void ossTextExtractorExtractsContentThroughObjectStoragePort() {
        OssTextExtractor extractor = new OssTextExtractor();
        SysOssVo vo = new SysOssVo();
        vo.setOssId(4801L);
        vo.setService("silo");
        vo.setFileName("2027/01/02/notes.txt");
        vo.setFileSuffix("txt");

        ObjectStoragePort port = mock(ObjectStoragePort.class);
        when(port.get(ObjectRef.of("silo", "2027/01/02/notes.txt"))).thenAnswer(inv -> new ObjectStream(
            inv.getArgument(0),
            new ByteArrayInputStream("Silo and MinIO ELS verified".getBytes(StandardCharsets.UTF_8)),
            27L,
            "text/plain",
            "\"etag-silo\""
        ));

        try (MockedStatic<OssFactory> ossFactoryMock = mockStatic(OssFactory.class)) {
            ossFactoryMock.when(() -> OssFactory.port("silo")).thenReturn(port);

            Optional<String> extracted = extractor.tryExtract(vo, 1024L);
            assertThat(extracted).contains("Silo and MinIO ELS verified");

            String uncapped = extractor.extractUncapped(vo, 1024L);
            assertThat(uncapped).isEqualTo("Silo and MinIO ELS verified");
        }
    }
}
