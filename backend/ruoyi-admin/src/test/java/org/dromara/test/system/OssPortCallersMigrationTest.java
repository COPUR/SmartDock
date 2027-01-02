package org.dromara.test.system;

import com.smartdock.assistant.support.OssTextExtractor;
import org.dromara.common.core.utils.SpringUtils;
import org.dromara.common.oss.capability.StorageBackendType;
import org.dromara.common.oss.capability.StorageCapabilityRegistry;
import org.dromara.common.oss.enums.AccessPolicyType;
import org.dromara.common.oss.factory.OssFactory;
import org.dromara.common.oss.port.ObjectRef;
import org.dromara.common.oss.port.ObjectStoragePort;
import org.dromara.common.oss.port.ObjectStream;
import org.dromara.common.oss.port.PresignedUrl;
import org.dromara.common.oss.port.PutObjectCommand;
import org.dromara.common.oss.port.StoredObject;
import org.dromara.common.satoken.utils.LoginHelper;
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
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.transaction.support.TransactionCallback;
import org.springframework.transaction.support.TransactionTemplate;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Verifies existing callers ({@link SysOssServiceImpl} and {@link OssTextExtractor}) consume
 * {@link ObjectStoragePort} and enforce Garage public attachment URL degradation to 120s presigned GET
 * alongside authenticated backend proxy streaming, while preserving direct public URLs on Ceph RGW.
 */
@Tag("local")
class OssPortCallersMigrationTest {

    @Test
    @SuppressWarnings("unchecked")
    void garagePublicAttachmentsDegradeToPresignedGetAndProxyStreamWhileCephKeepsDirectPublicUrl() throws Exception {
        SysOssMapper mapper = mock(SysOssMapper.class);
        TransactionTemplate tx = mock(TransactionTemplate.class);
        ApplicationEventPublisher publisher = mock(ApplicationEventPublisher.class);
        ObjectProvider<FileReviewGate> reviewGate = mock(ObjectProvider.class);
        ObjectProvider<FileGuardChecker> guardChecker = mock(ObjectProvider.class);
        when(reviewGate.getIfAvailable()).thenReturn(null);
        when(guardChecker.getIfAvailable()).thenReturn(null);

        SysOssServiceImpl service = new SysOssServiceImpl(mapper, tx, publisher, reviewGate, guardChecker);
        StorageCapabilityRegistry registry = new StorageCapabilityRegistry();
        ObjectStoragePort garagePort = mock(ObjectStoragePort.class);
        ObjectStoragePort cephPort = mock(ObjectStoragePort.class);

        when(garagePort.accessPolicy()).thenReturn(AccessPolicyType.PUBLIC);
        when(garagePort.capabilities()).thenReturn(registry.capabilitiesFor(StorageBackendType.GARAGE));
        when(cephPort.accessPolicy()).thenReturn(AccessPolicyType.PUBLIC);
        when(cephPort.capabilities()).thenReturn(registry.capabilitiesFor(StorageBackendType.CEPH));

        try (MockedStatic<OssFactory> ossFactory = mockStatic(OssFactory.class);
             MockedStatic<SpringUtils> springUtils = mockStatic(SpringUtils.class);
             MockedStatic<LoginHelper> loginHelper = mockStatic(LoginHelper.class)) {

            ossFactory.when(OssFactory::port).thenReturn(garagePort);
            ossFactory.when(() -> OssFactory.port("garage")).thenReturn(garagePort);
            ossFactory.when(() -> OssFactory.port("ceph")).thenReturn(cephPort);
            springUtils.when(() -> SpringUtils.getAopProxy(service)).thenReturn(service);
            loginHelper.when(LoginHelper::getUserId).thenReturn(1L);

            // 1. Garage PUBLIC bucket degrades to 120s presigned GET URL because anonymousRead=false
            SysOssVo garageVo = new SysOssVo();
            garageVo.setOssId(10L);
            garageVo.setService("garage");
            garageVo.setFileName("docs/2026/01/report.txt");
            garageVo.setOriginalName("report.txt");
            garageVo.setFileSuffix(".txt");
            garageVo.setUrl("http://127.0.0.1/oss/smartdock/docs/2026/01/report.txt");
            when(mapper.selectVoById(10L)).thenReturn(garageVo);
            when(garagePort.presignGet(ObjectRef.of("garage", "docs/2026/01/report.txt"), Duration.ofSeconds(120)))
                .thenReturn(new PresignedUrl(
                    "http://127.0.0.1:3900/smartdock/docs/2026/01/report.txt?X-Amz-Expires=120",
                    Duration.ofSeconds(120),
                    Instant.now().plusSeconds(120)
                ));

            List<SysOssVo> garageListed = service.listByIds(List.of(10L));
            assertThat(garageListed).hasSize(1);
            assertThat(garageListed.get(0).getUrl()).contains("X-Amz-Expires=120");

            // 2. Ceph RGW PUBLIC bucket keeps direct public URL without presigning
            SysOssVo cephVo = new SysOssVo();
            cephVo.setOssId(20L);
            cephVo.setService("ceph");
            cephVo.setFileName("docs/2026/01/ceph.txt");
            cephVo.setOriginalName("ceph.txt");
            cephVo.setFileSuffix(".txt");
            cephVo.setUrl("http://127.0.0.1/oss/smartdock/docs/2026/01/ceph.txt");
            when(mapper.selectVoById(20L)).thenReturn(cephVo);

            List<SysOssVo> cephListed = service.listByIds(List.of(20L));
            assertThat(cephListed).hasSize(1);
            assertThat(cephListed.get(0).getUrl()).isEqualTo("http://127.0.0.1/oss/smartdock/docs/2026/01/ceph.txt");
            verify(cephPort, never()).presignGet(any(), any());

            // 3. Authenticated backend proxy streaming (download & preview) works on Garage via ObjectStoragePort.get
            when(garagePort.get(ObjectRef.of("garage", "docs/2026/01/report.txt"))).thenAnswer(inv ->
                new ObjectStream(
                    ObjectRef.of("garage", "docs/2026/01/report.txt"),
                    new ByteArrayInputStream("garage-proxy-body".getBytes(StandardCharsets.UTF_8)),
                    17L,
                    "text/plain",
                    "etag-g"
                )
            );
            MockHttpServletResponse downloadResp = new MockHttpServletResponse();
            service.download(10L, downloadResp);
            assertThat(downloadResp.getContentAsString(StandardCharsets.UTF_8)).isEqualTo("garage-proxy-body");

            MockHttpServletResponse previewResp = new MockHttpServletResponse();
            service.preview(10L, previewResp);
            assertThat(previewResp.getContentAsString(StandardCharsets.UTF_8)).isEqualTo("garage-proxy-body");

            // 4. Upload compensation deletes orphan object via ObjectStoragePort on DB tx failure
            when(garagePort.profileName()).thenReturn("garage");
            when(garagePort.generateKey(".txt")).thenReturn("docs/2026/01/orphan.txt");
            ObjectRef orphanRef = ObjectRef.of("garage", "docs/2026/01/orphan.txt");
            when(garagePort.put(any(PutObjectCommand.class))).thenReturn(
                new StoredObject(orphanRef, "etag-o", "http://127.0.0.1:3900/smartdock/docs/2026/01/orphan.txt", 4L, "text/plain")
            );
            when(tx.execute(any(TransactionCallback.class))).thenThrow(new IllegalStateException("tx failed"));
            MockMultipartFile multipart = new MockMultipartFile(
                "file", "note.txt", "text/plain", "data".getBytes(StandardCharsets.UTF_8));
            assertThatThrownBy(() -> service.upload(multipart, "OTHER", null))
                .isInstanceOf(IllegalStateException.class);
            verify(garagePort).delete(orphanRef);

            // 5. Delete removes object through ObjectStoragePort
            SysOss row = new SysOss();
            row.setOssId(11L);
            row.setService("garage");
            row.setFileName("docs/2026/01/old.txt");
            row.setUrl("http://127.0.0.1:3900/smartdock/docs/2026/01/old.txt");
            when(mapper.selectByIds(List.of(11L))).thenReturn(List.of(row));
            when(mapper.deleteByIds(List.of(11L))).thenReturn(1);
            assertThat(service.deleteWithValidByIds(List.of(11L), false)).isTrue();
            verify(garagePort).delete(ObjectRef.of("garage", "docs/2026/01/old.txt"));
        }
    }

    @Test
    void ossTextExtractorStreamsAttachmentContentThroughObjectStoragePort() {
        OssTextExtractor extractor = new OssTextExtractor();
        ObjectStoragePort port = mock(ObjectStoragePort.class);

        SysOssVo vo = new SysOssVo();
        vo.setOssId(301L);
        vo.setService("ceph");
        vo.setFileName("docs/2026/01/extract.txt");
        vo.setFileSuffix(".txt");

        try (MockedStatic<OssFactory> ossFactory = mockStatic(OssFactory.class)) {
            ossFactory.when(() -> OssFactory.port("ceph")).thenReturn(port);
            when(port.get(ObjectRef.of("ceph", "docs/2026/01/extract.txt"))).thenAnswer(inv ->
                new ObjectStream(
                    ObjectRef.of("ceph", "docs/2026/01/extract.txt"),
                    new ByteArrayInputStream("Ceph RGW text extraction".getBytes(StandardCharsets.UTF_8)),
                    24L,
                    "text/plain",
                    "etag-ceph"
                )
            );

            Optional<String> extracted = extractor.tryExtract(vo, 1024L);
            assertThat(extracted).contains("Ceph RGW text extraction");
            assertThat(extractor.extractUncapped(vo, 1024L)).isEqualTo("Ceph RGW text extraction");
        }
    }
}
