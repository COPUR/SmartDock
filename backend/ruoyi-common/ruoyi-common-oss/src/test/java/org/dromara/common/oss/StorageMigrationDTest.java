package org.dromara.common.oss;

import cn.hutool.extra.spring.SpringUtil;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.dromara.common.core.constant.CacheNames;
import org.dromara.common.oss.adapter.s3.S3ClientFactory;
import org.dromara.common.oss.adapter.s3.S3CompatibleAdapter;
import org.dromara.common.oss.bootstrap.BootstrapResult;
import org.dromara.common.oss.bootstrap.S3BucketBootstrap;
import org.dromara.common.oss.capability.AwsS3CiTrafficGuard;
import org.dromara.common.oss.capability.StorageBackendProfile;
import org.dromara.common.oss.capability.StorageBackendType;
import org.dromara.common.oss.capability.StorageCapabilityRegistry;
import org.dromara.common.oss.capability.StorageProperties;
import org.dromara.common.oss.capability.StorageStartupCapabilityReporter;
import org.dromara.common.oss.config.StorageAutoConfiguration;
import org.dromara.common.oss.constant.OssConstant;
import org.dromara.common.oss.core.OssClient;
import org.dromara.common.oss.core.WriteOutSubscriber;
import org.dromara.common.oss.entity.UploadResult;
import org.dromara.common.oss.enums.AccessPolicyType;
import org.dromara.common.oss.exception.OssException;
import org.dromara.common.oss.factory.OssFactory;
import org.dromara.common.oss.port.BucketAdminOperations;
import org.dromara.common.oss.port.HealthStatus;
import org.dromara.common.oss.port.ObjectRef;
import org.dromara.common.oss.port.ObjectStoragePort;
import org.dromara.common.oss.port.ObjectStream;
import org.dromara.common.oss.port.PresignedUrl;
import org.dromara.common.oss.port.PutObjectCommand;
import org.dromara.common.oss.port.StorageCapabilities;
import org.dromara.common.oss.port.StorageCapability;
import org.dromara.common.oss.port.StoredObject;
import org.dromara.common.oss.port.UnsupportedCapabilityException;
import org.dromara.common.oss.properties.OssProperties;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.MockedStatic;
import org.redisson.api.RBucket;
import org.redisson.api.RedissonClient;
import org.springframework.boot.DefaultApplicationArguments;
import org.springframework.cache.Cache;
import org.springframework.cache.CacheManager;
import software.amazon.awssdk.awscore.exception.AwsErrorDetails;
import software.amazon.awssdk.core.ResponseInputStream;
import software.amazon.awssdk.core.async.AsyncRequestBody;
import software.amazon.awssdk.core.async.AsyncResponseTransformer;
import software.amazon.awssdk.core.async.ResponsePublisher;
import software.amazon.awssdk.http.AbortableInputStream;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.s3.S3AsyncClient;
import software.amazon.awssdk.services.s3.model.CreateBucketRequest;
import software.amazon.awssdk.services.s3.model.CreateBucketResponse;
import software.amazon.awssdk.services.s3.model.DeleteObjectRequest;
import software.amazon.awssdk.services.s3.model.DeleteObjectResponse;
import software.amazon.awssdk.services.s3.model.GetBucketPolicyRequest;
import software.amazon.awssdk.services.s3.model.GetBucketPolicyResponse;
import software.amazon.awssdk.services.s3.model.GetObjectRequest;
import software.amazon.awssdk.services.s3.model.GetObjectResponse;
import software.amazon.awssdk.services.s3.model.HeadBucketRequest;
import software.amazon.awssdk.services.s3.model.HeadBucketResponse;
import software.amazon.awssdk.services.s3.model.HeadObjectRequest;
import software.amazon.awssdk.services.s3.model.HeadObjectResponse;
import software.amazon.awssdk.services.s3.model.NoSuchBucketException;
import software.amazon.awssdk.services.s3.model.NoSuchKeyException;
import software.amazon.awssdk.services.s3.model.PutBucketPolicyRequest;
import software.amazon.awssdk.services.s3.model.PutBucketPolicyResponse;
import software.amazon.awssdk.services.s3.model.PutObjectRequest;
import software.amazon.awssdk.services.s3.model.PutObjectResponse;
import software.amazon.awssdk.services.s3.model.S3Exception;
import software.amazon.awssdk.services.s3.presigner.S3Presigner;
import software.amazon.awssdk.services.s3.presigner.model.GetObjectPresignRequest;
import software.amazon.awssdk.services.s3.presigner.model.PresignedGetObjectRequest;
import software.amazon.awssdk.services.s3.presigner.model.PresignedPutObjectRequest;
import software.amazon.awssdk.services.s3.presigner.model.PutObjectPresignRequest;
import software.amazon.awssdk.transfer.s3.S3TransferManager;
import software.amazon.awssdk.transfer.s3.model.CompletedDownload;
import software.amazon.awssdk.transfer.s3.model.CompletedFileDownload;
import software.amazon.awssdk.transfer.s3.model.CompletedFileUpload;
import software.amazon.awssdk.transfer.s3.model.CompletedUpload;
import software.amazon.awssdk.transfer.s3.model.Download;
import software.amazon.awssdk.transfer.s3.model.DownloadFileRequest;
import software.amazon.awssdk.transfer.s3.model.DownloadRequest;
import software.amazon.awssdk.transfer.s3.model.FileDownload;
import software.amazon.awssdk.transfer.s3.model.FileUpload;
import software.amazon.awssdk.transfer.s3.model.Upload;
import software.amazon.awssdk.transfer.s3.model.UploadFileRequest;
import software.amazon.awssdk.transfer.s3.model.UploadRequest;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FilterInputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.URI;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Consumer;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Unit and contract tests for SMD-48 (Storage Migration D: MinIO transition, Silo, MinIO ELS, AWS S3).
 */
@Tag("local")
class StorageMigrationDTest {

    private static OssProperties sampleProps(String endpoint, String domain, String bucket, String accessPolicy) {
        OssProperties props = new OssProperties();
        props.setTenantId("000000");
        props.setEndpoint(endpoint);
        props.setDomain(domain);
        props.setRegion("eu-central-1");
        props.setBucketName(bucket);
        props.setAccessKey("test-access-key");
        props.setSecretKey("test-secret-key");
        props.setPrefix("tenant0");
        props.setIsHttps("N");
        props.setAccessPolicy(accessPolicy);
        return props;
    }

    @Test
    void minioTransitionKeepsExistingInstallationsAndUrlsWorking() {
        assertThat(StorageBackendType.resolveDefault(null, true)).isEqualTo(StorageBackendType.MINIO);
        assertThat(StorageBackendType.resolveDefault("  ", false)).isEqualTo(StorageBackendType.SEAWEEDFS);
        assertThat(StorageBackendType.resolveDefault("minio", false)).isEqualTo(StorageBackendType.MINIO);
        assertThat(StorageBackendType.fromConfigValue("MINIO_ELS")).isEqualTo(StorageBackendType.MINIO_ELS);
        assertThat(StorageBackendType.MINIO.defaultPathStyle()).isTrue();
        assertThat(StorageBackendType.MINIO.isMinioCompatible()).isTrue();

        assertThatThrownBy(() -> StorageBackendType.fromConfigValue(" "))
            .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> StorageBackendType.fromConfigValue("azure-blob"))
            .isInstanceOf(IllegalArgumentException.class);

        OssProperties minioProps = sampleProps("127.0.0.1:9000", "http://127.0.0.1/oss", "smartdock", "1");
        assertThat(S3ClientFactory.resolvePathStyle(minioProps, StorageBackendType.MINIO, null)).isTrue();
        assertThat(S3ClientFactory.resolveBaseUrl(minioProps, StorageBackendType.MINIO, null))
            .isEqualTo("http://127.0.0.1/oss/smartdock");
    }

    @Test
    void siloAndMinioElsProfilesAreRegisteredAndVerifiedByNightlyMatrix() {
        StorageCapabilityRegistry registry = new StorageCapabilityRegistry();

        StorageBackendProfile silo = registry.profileFor("silo");
        StorageBackendProfile minioEls = registry.profileFor("minio-els");

        assertThat(silo.composeProfile()).isEqualTo("storage-silo");
        assertThat(silo.backend().defaultPathStyle()).isTrue();
        assertThat(silo.backend().isMinioCompatible()).isTrue();
        assertThat(silo.verificationTier()).isEqualTo(StorageBackendProfile.VerificationTier.NIGHTLY_CONTRACT_MATRIX);

        assertThat(minioEls.composeProfile()).isEqualTo("storage-minio-els");
        assertThat(minioEls.backend().defaultPathStyle()).isTrue();
        assertThat(minioEls.backend().isMinioCompatible()).isTrue();
        assertThat(minioEls.verificationTier()).isEqualTo(StorageBackendProfile.VerificationTier.NIGHTLY_CONTRACT_MATRIX);

        Set<StorageBackendType> nightlyTargets = registry.nightlyMatrixTargets();
        assertThat(nightlyTargets)
            .contains(StorageBackendType.SILO, StorageBackendType.MINIO_ELS, StorageBackendType.MINIO)
            .doesNotContain(StorageBackendType.AWS_S3);

        Map<StorageCapability, Boolean> fullProbe = new EnumMap<>(StorageCapability.class);
        for (StorageCapability cap : StorageCapability.values()) {
            fullProbe.put(cap, Boolean.TRUE);
        }

        StorageCapabilityRegistry.NightlyVerificationResult siloResult =
            registry.verifyNightlyCapabilityProbe(StorageBackendType.SILO, fullProbe);
        StorageCapabilityRegistry.NightlyVerificationResult elsResult =
            registry.verifyNightlyCapabilityProbe(StorageBackendType.MINIO_ELS, fullProbe);
        assertThat(siloResult.passed()).isTrue();
        assertThat(siloResult.verifiedCapabilities()).hasSize(StorageCapability.values().length);
        assertThat(elsResult.passed()).isTrue();

        Map<StorageCapability, Boolean> regressedProbe = new EnumMap<>(fullProbe);
        regressedProbe.put(StorageCapability.OBJECT_LOCK, Boolean.FALSE);
        assertThatThrownBy(() -> registry.verifyNightlyCapabilityProbe(StorageBackendType.SILO, regressedProbe))
            .isInstanceOf(UnsupportedCapabilityException.class)
            .hasMessageContaining("silo")
            .hasMessageContaining("objectLock");

        StorageCapabilityRegistry.ProbeReconciliation reconciled =
            registry.reconcileWithProbe(StorageBackendType.MINIO_ELS, regressedProbe);
        assertThat(reconciled.warnings()).hasSize(1);
        assertThat(registry.reconcileWithProbe(StorageBackendType.MINIO_ELS, Map.of()).warnings()).isEmpty();

        assertThat(registry.allProfiles()).containsKeys(
            StorageBackendType.SEAWEEDFS,
            StorageBackendType.SILO,
            StorageBackendType.MINIO_ELS,
            StorageBackendType.MINIO,
            StorageBackendType.AWS_S3
        );
        assertThat(registry.allBackends()).hasSize(StorageBackendType.values().length);
        assertThat(registry.capabilitiesFor("silo").objectLock()).isTrue();
    }

    @Test
    void awsS3ProfileSupportsVirtualHostOrPathStyleEnforcesBpaCaveatAndBlocksPaidCiTraffic() {
        StorageCapabilityRegistry registry = new StorageCapabilityRegistry();
        StorageBackendProfile awsProfile = registry.profileFor(StorageBackendType.AWS_S3);

        assertThat(awsProfile.composeProfile()).isEqualTo("storage-aws-s3");
        assertThat(awsProfile.blockPublicAccessByDefault()).isTrue();
        assertThat(awsProfile.ciPaidTrafficAllowed()).isFalse();
        assertThat(awsProfile.publicBucketReadMode())
            .isEqualTo(StorageBackendProfile.PublicBucketReadMode.CLOUDFRONT_OR_PRESIGN_GET_BPA_CAVEAT);
        assertThat(awsProfile.verificationTier())
            .isEqualTo(StorageBackendProfile.VerificationTier.OFFLINE_CONFIG_AND_MOCK_ONLY);

        assertThatThrownBy(() -> new StorageBackendProfile(
            StorageBackendType.AWS_S3,
            StorageCapabilities.allSupported(),
            "storage-aws-s3",
            443,
            StorageBackendProfile.PublicBucketReadMode.CLOUDFRONT_OR_PRESIGN_GET_BPA_CAVEAT,
            StorageBackendProfile.VerificationTier.OFFLINE_CONFIG_AND_MOCK_ONLY,
            true,
            true,
            List.of()
        )).isInstanceOf(IllegalArgumentException.class).hasMessageContaining("Paid cloud storage traffic in CI");

        assertThatThrownBy(() -> new StorageBackendProfile(
            StorageBackendType.AWS_S3,
            StorageCapabilities.allSupported(),
            " ",
            443,
            StorageBackendProfile.PublicBucketReadMode.DIRECT_PUBLIC_URL,
            StorageBackendProfile.VerificationTier.OFFLINE_CONFIG_AND_MOCK_ONLY,
            false,
            false,
            null
        )).isInstanceOf(IllegalArgumentException.class);

        assertThatThrownBy(() -> new StorageBackendProfile(
            StorageBackendType.AWS_S3,
            StorageCapabilities.allSupported(),
            "storage-aws-s3",
            0,
            StorageBackendProfile.PublicBucketReadMode.DIRECT_PUBLIC_URL,
            StorageBackendProfile.VerificationTier.OFFLINE_CONFIG_AND_MOCK_ONLY,
            false,
            false,
            null
        )).isInstanceOf(IllegalArgumentException.class);

        OssProperties awsProps = sampleProps("s3.amazonaws.com", "", "smartdock-prod", "0");
        awsProps.setIsHttps("Y");

        assertThat(S3ClientFactory.resolveRegion(awsProps)).isEqualTo(Region.EU_CENTRAL_1);
        assertThat(S3ClientFactory.resolvePathStyle(awsProps, StorageBackendType.AWS_S3, null)).isFalse();
        assertThat(S3ClientFactory.resolvePathStyle(awsProps, StorageBackendType.AWS_S3, true)).isTrue();
        assertThat(S3ClientFactory.resolveEndpoint(awsProps, StorageBackendType.AWS_S3))
            .isEqualTo("https://s3.eu-central-1.amazonaws.com");
        assertThat(S3ClientFactory.resolveBaseUrl(awsProps, StorageBackendType.AWS_S3, null))
            .isEqualTo("https://smartdock-prod.s3.eu-central-1.amazonaws.com");
        assertThat(S3ClientFactory.resolveBaseUrl(awsProps, StorageBackendType.AWS_S3, true))
            .isEqualTo("https://s3.eu-central-1.amazonaws.com/smartdock-prod");

        OssProperties cdnProps = sampleProps("", "cdn.example.org", "smartdock-prod", "0");
        cdnProps.setIsHttps("");
        assertThat(S3ClientFactory.resolveDomain(cdnProps, StorageBackendType.AWS_S3))
            .isEqualTo("https://cdn.example.org");
        assertThat(S3ClientFactory.resolveBaseUrl(cdnProps, StorageBackendType.AWS_S3, false))
            .isEqualTo("https://cdn.example.org");
        assertThat(S3ClientFactory.resolveBaseUrl(cdnProps, StorageBackendType.AWS_S3, true))
            .isEqualTo("https://cdn.example.org/smartdock-prod");

        // Zero paid CI traffic enforcement
        assertThatThrownBy(() -> S3ClientFactory.create(awsProps, StorageBackendType.AWS_S3, null, true))
            .isInstanceOf(OssException.class)
            .hasMessageContaining("zero paid test traffic in CI");
        assertThatThrownBy(() -> AwsS3CiTrafficGuard.assertZeroPaidCiTraffic(StorageBackendType.AWS_S3, "", true))
            .isInstanceOf(OssException.class);
        AwsS3CiTrafficGuard.assertZeroPaidCiTraffic(StorageBackendType.SILO, "https://s3.amazonaws.com", true);
        AwsS3CiTrafficGuard.assertZeroPaidCiTraffic(StorageBackendType.AWS_S3, "https://s3.amazonaws.com", false);

        // Loopback mock endpoint in CI is allowed and creates a valid bundle
        OssProperties loopbackAwsMock = sampleProps("http://127.0.0.1:19000", "", "smartdock-mock", "0");
        try (S3ClientFactory.S3ClientBundle bundle =
                 S3ClientFactory.create(loopbackAwsMock, StorageBackendType.AWS_S3, false, true)) {
            assertThat(bundle.pathStyle()).isFalse();
            assertThat(bundle.client()).isNotNull();
        }
    }

    @Test
    void startupReporterAndAutoConfigurationHandleAwsBpaGarageWarningsAndMissingRequiredCapabilities() {
        StorageAutoConfiguration autoConfig = new StorageAutoConfiguration();
        StorageCapabilityRegistry registry = autoConfig.storageCapabilityRegistry();

        StorageProperties props = new StorageProperties();
        props.setBackend("aws-s3");
        props.setRequiredCapabilities(List.of("presignGet, multipart", " "));

        assertThat(props.resolveBackendType()).isEqualTo(StorageBackendType.AWS_S3);
        assertThat(props.resolvePathStyle()).isFalse();
        props.setPathStyle(true);
        assertThat(props.resolvePathStyle()).isTrue();
        assertThat(props.isAwsAllowPublicBucketPolicy()).isFalse();

        StorageStartupCapabilityReporter reporter = autoConfig.storageStartupCapabilityReporter(props, registry);
        reporter.run(new DefaultApplicationArguments());
        assertThat(reporter.lastReport()).isPresent();
        assertThat(reporter.lastReport().get().warnings())
            .anyMatch(w -> w.contains("Block Public Access"));

        // Disabled startup report branch
        StorageProperties disabledProps = new StorageProperties();
        disabledProps.setStartupReportEnabled(false);
        StorageStartupCapabilityReporter disabledReporter =
            new StorageStartupCapabilityReporter(disabledProps, registry);
        disabledReporter.run(new DefaultApplicationArguments());
        assertThat(disabledReporter.lastReport()).isEmpty();

        // Garage optional degradation warning + required fail-closed
        StorageCapabilityRegistry.CapabilityReport garageOk =
            registry.validateRequired(StorageBackendType.GARAGE, List.of(StorageCapability.PRESIGN_GET));
        assertThat(garageOk.warnings()).anyMatch(w -> w.contains("degrading gracefully"));

        assertThatThrownBy(() -> registry.validateRequired(
            StorageBackendType.GARAGE,
            List.of(StorageCapability.OBJECT_LOCK)
        )).isInstanceOf(UnsupportedCapabilityException.class)
            .satisfies(ex -> {
                UnsupportedCapabilityException uce = (UnsupportedCapabilityException) ex;
                assertThat(uce.backend()).isEqualTo("garage");
                assertThat(uce.missingCapabilities()).containsExactly(StorageCapability.OBJECT_LOCK);
            });
    }

    @Test
    void bucketBootstrapHandlesAwsBlockPublicAccessUnsupportedAndIdempotentProvisioning() {
        BucketAdminOperations admin = mock(BucketAdminOperations.class);
        S3BucketBootstrap bootstrap = new S3BucketBootstrap(admin);

        when(admin.bucketExists("smartdock")).thenReturn(false, true, true, true);
        when(admin.getBucketPolicy("smartdock"))
            .thenReturn(Optional.empty(), Optional.of(S3BucketBootstrap.buildAnonymousReadPolicy("smartdock")));

        // 1. AWS S3 Block Public Access active -> creates bucket, skips PutBucketPolicy with SKIPPED_BLOCK_PUBLIC_ACCESS
        BootstrapResult bpaResult = bootstrap.provision(
            "smartdock",
            true,
            StorageCapabilities.allSupported(),
            true
        );
        assertThat(bpaResult.bucketCreated()).isTrue();
        assertThat(bpaResult.anonymousReadPolicyApplied()).isFalse();
        assertThat(bpaResult.policyStatus()).isEqualTo(BootstrapResult.PolicyStatus.SKIPPED_BLOCK_PUBLIC_ACCESS);
        assertThat(bpaResult.warnings()).anyMatch(w -> w.contains("Block Public Access"));
        verify(admin, never()).putBucketPolicy(any(), any());

        // 2. Silo / MinIO: first anonymous-read run applies policy, second run is idempotent ALREADY_APPLIED
        BootstrapResult applied = bootstrap.provision("smartdock", true, StorageCapabilities.allSupported());
        assertThat(applied.bucketCreated()).isFalse();
        assertThat(applied.anonymousReadPolicyApplied()).isTrue();
        assertThat(applied.policyStatus()).isEqualTo(BootstrapResult.PolicyStatus.APPLIED);

        BootstrapResult idempotent = bootstrap.provision("smartdock", true, StorageCapabilities.allSupported());
        assertThat(idempotent.anonymousReadPolicyApplied()).isFalse();
        assertThat(idempotent.policyStatus()).isEqualTo(BootstrapResult.PolicyStatus.ALREADY_APPLIED);
        verify(admin, times(1)).putBucketPolicy(any(), any());

        // 3. Private bucket (anonymousReadRequested=false) & Garage unsupported policy
        BootstrapResult notRequested = bootstrap.provision("smartdock", false, StorageCapabilities.allSupported());
        assertThat(notRequested.policyStatus()).isEqualTo(BootstrapResult.PolicyStatus.SKIPPED_NOT_REQUESTED);

        StorageCapabilities garageCaps = StorageCapabilities.of(EnumSet.of(StorageCapability.PRESIGN_GET));
        BootstrapResult unsupported = bootstrap.provision("smartdock", true, garageCaps);
        assertThat(unsupported.policyStatus()).isEqualTo(BootstrapResult.PolicyStatus.SKIPPED_UNSUPPORTED);

        assertThatThrownBy(() -> S3BucketBootstrap.validateBucketName(" "))
            .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> S3BucketBootstrap.validateBucketName("BAD..BUCKET"))
            .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new BootstrapResult(" ", false, false, BootstrapResult.PolicyStatus.APPLIED, null))
            .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void s3CompatibleAdapterAndOssClientFacadeCoverAllOperations(@TempDir Path tempDir) throws Exception {
        S3AsyncClient s3Client = mock(S3AsyncClient.class);
        S3TransferManager transferManager = mock(S3TransferManager.class);
        S3Presigner presigner = mock(S3Presigner.class);
        OssProperties props = sampleProps("127.0.0.1:9000", "http://127.0.0.1/oss", "smartdock", "1");

        // File upload mock
        FileUpload fileUpload = mock(FileUpload.class);
        CompletedFileUpload completedFileUpload = CompletedFileUpload.builder()
            .response(PutObjectResponse.builder().eTag("\"etag-file\"").build())
            .build();
        when(transferManager.uploadFile(any(UploadFileRequest.class))).thenReturn(fileUpload);
        when(fileUpload.completionFuture()).thenReturn(CompletableFuture.completedFuture(completedFileUpload));

        // Stream upload mock (multipart supported)
        Upload streamUpload = mock(Upload.class);
        CompletedUpload completedUpload = CompletedUpload.builder()
            .response(PutObjectResponse.builder().eTag("\"etag-stream\"").build())
            .build();
        when(transferManager.upload(any(UploadRequest.class))).thenAnswer(inv -> {
            UploadRequest req = inv.getArgument(0);
            req.requestBody().subscribe(new org.reactivestreams.Subscriber<>() {
                @Override
                public void onSubscribe(org.reactivestreams.Subscription s) {
                    s.request(Long.MAX_VALUE);
                }

                @Override
                public void onNext(ByteBuffer byteBuffer) {
                }

                @Override
                public void onError(Throwable t) {
                }

                @Override
                public void onComplete() {
                }
            });
            return streamUpload;
        });
        when(streamUpload.completionFuture()).thenReturn(CompletableFuture.completedFuture(completedUpload));

        // Get object mock
        byte[] payload = "smartdock-card-d".getBytes(StandardCharsets.UTF_8);
        ResponseInputStream<GetObjectResponse> responseStream = new ResponseInputStream<>(
            GetObjectResponse.builder()
                .contentLength((long) payload.length)
                .contentType("text/plain")
                .eTag("\"etag-get\"")
                .build(),
            AbortableInputStream.create(new ByteArrayInputStream(payload))
        );
        when(s3Client.getObject(any(GetObjectRequest.class), any(AsyncResponseTransformer.class)))
            .thenReturn(CompletableFuture.completedFuture(responseStream));

        // Download subscriber & fileDownload mocks
        @SuppressWarnings("unchecked")
        Download<ResponsePublisher<GetObjectResponse>> download = mock(Download.class);
        @SuppressWarnings("unchecked")
        ResponsePublisher<GetObjectResponse> publisher = mock(ResponsePublisher.class);
        when(publisher.response()).thenReturn(GetObjectResponse.builder().contentLength(4L).build());
        when(publisher.subscribe(any(Consumer.class))).thenAnswer(inv -> {
            Consumer<ByteBuffer> consumer = inv.getArgument(0);
            consumer.accept(ByteBuffer.wrap("data".getBytes(StandardCharsets.UTF_8)));
            return CompletableFuture.completedFuture(null);
        });
        CompletedDownload<ResponsePublisher<GetObjectResponse>> completedDownload =
            CompletedDownload.builder().result(publisher).build();
        when(transferManager.download(any(DownloadRequest.class))).thenReturn(download);
        when(download.completionFuture()).thenReturn(CompletableFuture.completedFuture(completedDownload));

        FileDownload fileDownload = mock(FileDownload.class);
        when(transferManager.downloadFile(any(Consumer.class))).thenAnswer(inv -> {
            Consumer<DownloadFileRequest.Builder> consumer = inv.getArgument(0);
            consumer.accept(DownloadFileRequest.builder());
            return fileDownload;
        });
        when(fileDownload.completionFuture())
            .thenReturn(CompletableFuture.completedFuture(CompletedFileDownload.builder()
                .response(GetObjectResponse.builder().build())
                .build()));

        // Delete, exists, presign, health, bucketAdmin mocks
        when(s3Client.deleteObject(any(DeleteObjectRequest.class)))
            .thenReturn(CompletableFuture.completedFuture(DeleteObjectResponse.builder().build()));
        when(s3Client.headObject(any(HeadObjectRequest.class)))
            .thenReturn(CompletableFuture.completedFuture(HeadObjectResponse.builder().build()))
            .thenReturn(CompletableFuture.failedFuture(NoSuchKeyException.builder().message("missing").build()));

        PresignedGetObjectRequest presignedGet = mock(PresignedGetObjectRequest.class);
        when(presignedGet.url()).thenReturn(URI.create("http://127.0.0.1/oss/smartdock/a.txt?sig=1").toURL());
        when(presigner.presignGetObject(any(GetObjectPresignRequest.class))).thenReturn(presignedGet);

        PresignedPutObjectRequest presignedPut = mock(PresignedPutObjectRequest.class);
        when(presignedPut.url()).thenReturn(URI.create("http://127.0.0.1/oss/smartdock/a.txt?put=1").toURL());
        when(presigner.presignPutObject(any(PutObjectPresignRequest.class))).thenReturn(presignedPut);

        when(s3Client.headBucket(any(HeadBucketRequest.class)))
            .thenReturn(CompletableFuture.completedFuture(HeadBucketResponse.builder().build()))
            .thenReturn(CompletableFuture.failedFuture(NoSuchBucketException.builder().message("no-bucket").build()));
        when(s3Client.createBucket(any(CreateBucketRequest.class)))
            .thenReturn(CompletableFuture.completedFuture(CreateBucketResponse.builder().build()));
        S3Exception noPolicyEx = (S3Exception) S3Exception.builder()
            .statusCode(404)
            .awsErrorDetails(AwsErrorDetails.builder().errorCode("NoSuchBucketPolicy").build())
            .build();
        when(s3Client.getBucketPolicy(any(GetBucketPolicyRequest.class)))
            .thenReturn(CompletableFuture.completedFuture(GetBucketPolicyResponse.builder().policy("{\"ok\":true}").build()))
            .thenReturn(CompletableFuture.failedFuture(noPolicyEx));
        when(s3Client.putBucketPolicy(any(PutBucketPolicyRequest.class)))
            .thenReturn(CompletableFuture.completedFuture(PutBucketPolicyResponse.builder().build()));

        try (S3CompatibleAdapter adapter = new S3CompatibleAdapter(
            "silo",
            props,
            StorageBackendType.SILO,
            StorageCapabilities.allSupported(),
            s3Client,
            transferManager,
            presigner
        )) {
            assertThat(adapter.backendType()).isEqualTo(StorageBackendType.SILO);
            assertThat(adapter.profileName()).isEqualTo("silo");
            assertThat(adapter.accessPolicy()).isEqualTo(AccessPolicyType.PUBLIC);
            assertThat(adapter.getEndpoint()).isEqualTo("http://127.0.0.1:9000");
            assertThat(adapter.getDomain()).isEqualTo("http://127.0.0.1/oss");
            assertThat(adapter.getBaseUrl()).isEqualTo("http://127.0.0.1/oss/smartdock");
            assertThat(adapter.getScheme()).isEqualTo("http://");
            assertThat(adapter.checkPropertiesSame(props)).isTrue();

            String generatedKey = adapter.generateKey(".txt");
            assertThat(generatedKey).startsWith("tenant0/").endsWith(".txt");

            Path sampleFile = tempDir.resolve("sample.txt");
            Files.writeString(sampleFile, "hello-silo");
            ObjectRef ref = ObjectRef.of("silo", "tenant0/sample.txt", "v1");
            StoredObject storedFile = adapter.put(PutObjectCommand.fromFile(ref, sampleFile, "text/plain", "md5val"));
            assertThat(storedFile.eTag()).isEqualTo("\"etag-file\"");
            assertThat(storedFile.url()).isEqualTo("http://127.0.0.1/oss/smartdock/tenant0/sample.txt");

            InputStream wrappedStream = new FilterInputStream(new ByteArrayInputStream(payload)) {};
            StoredObject storedStream = adapter.put(PutObjectCommand.fromStream(
                ObjectRef.of("silo", "tenant0/stream.txt"),
                wrappedStream,
                payload.length,
                "text/plain",
                "md5-2",
                Map.of("x-card", "smd-48")
            ));
            assertThat(storedStream.eTag()).isEqualTo("\"etag-stream\"");

            try (ObjectStream got = adapter.get(ref)) {
                assertThat(got.ref()).isEqualTo(ref);
                assertThat(got.contentType()).isEqualTo("text/plain");
                assertThat(got.eTag()).isEqualTo("\"etag-get\"");
                assertThat(got.readAllBytes()).isEqualTo(payload);
            }

            assertThat(adapter.exists(ref)).isTrue();
            assertThat(adapter.exists(ref)).isFalse();
            adapter.delete(ref);

            PresignedUrl pGet = adapter.presignGet(ref, Duration.ofSeconds(120));
            PresignedUrl pPut = adapter.presignPut(ref, Duration.ofSeconds(120), Map.of("meta", "1"));
            assertThat(pGet.url()).contains("sig=1");
            assertThat(pPut.url()).contains("put=1");
            assertThatThrownBy(() -> adapter.presignGet(ref, Duration.ZERO))
                .isInstanceOf(IllegalArgumentException.class);

            HealthStatus up = adapter.health();
            assertThat(up.isHealthy()).isTrue();
            assertThat(adapter.bucketExists("smartdock")).isFalse();
            HealthStatus down = adapter.health();
            assertThat(down.status()).isEqualTo(HealthStatus.Status.DOWN);

            adapter.createBucket("smartdock");
            assertThat(adapter.getBucketPolicy("smartdock")).contains("{\"ok\":true}");
            assertThat(adapter.getBucketPolicy("smartdock")).isEmpty();
            adapter.putBucketPolicy("smartdock", "{\"Version\":\"2012-10-17\"}");

            // OssClient facade over adapter
            OssClient ossClient = new OssClient("silo", props, adapter);
            assertThat(ossClient.asPort()).isSameAs(adapter);
            assertThat(ossClient.getConfigKey()).isEqualTo("silo");
            assertThat(ossClient.getEndpoint()).isEqualTo("http://127.0.0.1:9000");
            assertThat(ossClient.getDomain()).isEqualTo("http://127.0.0.1/oss");
            assertThat(ossClient.getUrl()).isEqualTo("http://127.0.0.1/oss/smartdock");
            assertThat(ossClient.getIsHttps()).isEqualTo("http://");
            assertThat(ossClient.getAccessPolicy()).isEqualTo(AccessPolicyType.PUBLIC);
            assertThat(ossClient.checkPropertiesSame(props)).isTrue();
            assertThat(ossClient.removeBaseUrl("http://127.0.0.1/oss/smartdock/a/b.txt")).isEqualTo("a/b.txt");

            UploadResult suffixBytes = ossClient.uploadSuffix(payload, ".txt", "text/plain");
            assertThat(suffixBytes.getUrl()).contains("/oss/smartdock/");
            UploadResult suffixStream = ossClient.uploadSuffix(
                new ByteArrayInputStream(payload), ".txt", (long) payload.length, "text/plain"
            );
            assertThat(suffixStream.getFilename()).endsWith(".txt");

            Path tempUpload = tempDir.resolve("upload-me.txt");
            Files.writeString(tempUpload, "temp");
            UploadResult fileRes = ossClient.uploadSuffix(tempUpload.toFile(), ".txt");
            assertThat(fileRes.getETag()).isEqualTo("\"etag-file\"");
            assertThat(Files.exists(tempUpload)).isFalse();

            AtomicLong observedLen = new AtomicLong();
            ByteArrayOutputStream downloadedOut = new ByteArrayOutputStream();
            ossClient.download("a/b.txt", downloadedOut, observedLen::set);
            assertThat(observedLen.get()).isEqualTo(4L);
            assertThat(downloadedOut.toString(StandardCharsets.UTF_8)).isEqualTo("data");

            Path downloadedPath = ossClient.fileDownload("a/b.txt");
            Files.deleteIfExists(downloadedPath);

            assertThat(ossClient.createPresignedGetUrl("a/b.txt", Duration.ofSeconds(60))).contains("sig=1");
            assertThat(ossClient.createPresignedPutUrl("a/b.txt", Duration.ofSeconds(60), Map.of())).contains("put=1");
            ossClient.delete("http://127.0.0.1/oss/smartdock/a/b.txt");
        }

        // Non-multipart + unsupported presign adapter branch + custom port OssClient fallback
        when(s3Client.putObject(any(PutObjectRequest.class), any(AsyncRequestBody.class)))
            .thenReturn(CompletableFuture.completedFuture(PutObjectResponse.builder().eTag("\"etag-nomp\"").build()));
        StorageCapabilities noMultipartOrPresign = StorageCapabilities.of(Set.of());
        try (S3CompatibleAdapter minimalAdapter = new S3CompatibleAdapter(
            "garage",
            props,
            StorageBackendType.GARAGE,
            noMultipartOrPresign,
            s3Client,
            transferManager,
            presigner
        )) {
            StoredObject singleShot = minimalAdapter.put(
                PutObjectCommand.fromBytes(ObjectRef.of("garage", "k.bin"), payload, "application/octet-stream")
            );
            assertThat(singleShot.eTag()).isEqualTo("\"etag-nomp\"");
            assertThatThrownBy(() -> minimalAdapter.presignGet(ObjectRef.of("garage", "k.bin"), Duration.ofSeconds(30)))
                .isInstanceOf(UnsupportedCapabilityException.class);
            assertThatThrownBy(() -> minimalAdapter.presignPut(ObjectRef.of("garage", "k.bin"), Duration.ofSeconds(30), Map.of()))
                .isInstanceOf(UnsupportedCapabilityException.class);
        }
    }

    @Test
    void ossClientCustomPortFallbackAndValueObjectInvariantsWork() throws Exception {
        OssProperties props = sampleProps("127.0.0.1:9000", "", "smartdock", "0");
        ObjectStoragePort customPort = mock(ObjectStoragePort.class);
        when(customPort.resolveKey(any())).thenAnswer(inv -> inv.getArgument(0));
        when(customPort.publicUrl(any())).thenAnswer(inv -> "http://127.0.0.1:9000/smartdock/" + ((ObjectRef) inv.getArgument(0)).key());
        when(customPort.get(any())).thenAnswer(inv -> new ObjectStream(
            inv.getArgument(0),
            new ByteArrayInputStream("abc".getBytes(StandardCharsets.UTF_8)),
            3L,
            "text/plain",
            "\"e\""
        ));

        OssClient client = new OssClient("custom", props, customPort);
        assertThat(client.getEndpoint()).isEqualTo("http://127.0.0.1:9000");
        assertThat(client.getDomain()).isEqualTo("http://127.0.0.1:9000");
        assertThat(client.getUrl()).isEqualTo("http://127.0.0.1:9000/smartdock");
        try (InputStream in = client.getObjectContent("x.txt")) {
            assertThat(in.readAllBytes()).isEqualTo("abc".getBytes(StandardCharsets.UTF_8));
        }
        Path dl = client.fileDownload("x.txt");
        assertThat(Files.readString(dl)).isEqualTo("abc");
        Files.deleteIfExists(dl);

        ByteArrayOutputStream out = new ByteArrayOutputStream();
        WriteOutSubscriber<OutputStream> sub = client.download("x.txt", len -> assertThat(len).isEqualTo(3L));
        sub.writeTo(out);
        assertThat(out.toString(StandardCharsets.UTF_8)).isEqualTo("abc");

        // Port value object guard coverage
        assertThatThrownBy(() -> ObjectRef.of(" ", "k")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> ObjectRef.of("p", " ")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> PutObjectCommand.fromStream(ObjectRef.of("p", "k"), new ByteArrayInputStream(new byte[0]), -1L, "text/plain"))
            .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new StoredObject(ObjectRef.of("p", "k"), "e", " ", 0L, "text/plain"))
            .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new PresignedUrl(" ", Duration.ofSeconds(10), Instant.now()))
            .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new PresignedUrl("http://x", Duration.ZERO, Instant.now()))
            .isInstanceOf(IllegalArgumentException.class);
        assertThat(HealthStatus.degraded("silo", "s3:HeadBucket", "warn", StorageCapabilities.allSupported()).isHealthy())
            .isTrue();
        assertThatThrownBy(() -> StorageCapability.fromName(" ")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> StorageCapability.fromName("unknownCap")).isInstanceOf(IllegalArgumentException.class);
        assertThat(StorageCapabilities.allSupported().missingFrom(List.of())).isEmpty();
        assertThatThrownBy(() -> AccessPolicyType.getByType("9")).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @SuppressWarnings({"unchecked", "rawtypes"})
    void ossFactoryResolvesPortAndCachesInstancesUsingSpringUtilMocks() throws Exception {
        ObjectMapper objectMapper = new ObjectMapper();
        RedissonClient redissonClient = mock(RedissonClient.class);
        RBucket defaultKeyBucket = mock(RBucket.class);
        CacheManager cacheManager = mock(CacheManager.class);
        Cache cache = mock(Cache.class);
        Cache.ValueWrapper wrapper = mock(Cache.ValueWrapper.class);

        OssProperties minioProps = sampleProps("127.0.0.1:9000", "http://127.0.0.1/oss", "smartdock", "1");
        String propsJson = objectMapper.writeValueAsString(minioProps);

        when(redissonClient.getBucket(OssConstant.DEFAULT_CONFIG_KEY)).thenReturn(defaultKeyBucket);
        when(defaultKeyBucket.get()).thenReturn("minio");
        when(cacheManager.getCache(CacheNames.SYS_OSS_CONFIG)).thenReturn(cache);
        when(wrapper.get()).thenReturn(propsJson);
        when(cache.get("minio")).thenReturn(wrapper);
        when(cache.get("missing")).thenReturn(null);

        try (MockedStatic<SpringUtil> springMock = mockStatic(SpringUtil.class)) {
            springMock.when(() -> SpringUtil.getBean(ObjectMapper.class)).thenReturn(objectMapper);
            springMock.when(() -> SpringUtil.getBean(RedissonClient.class)).thenReturn(redissonClient);
            springMock.when(() -> SpringUtil.getBean(CacheManager.class)).thenReturn(cacheManager);

            ObjectStoragePort port = OssFactory.port();
            assertThat(port.profileName()).isEqualTo("minio");
            assertThat(OssFactory.port("minio")).isSameAs(port);

            assertThatThrownBy(() -> OssFactory.instance("missing"))
                .isInstanceOf(OssException.class);

            when(defaultKeyBucket.get()).thenReturn("");
            assertThatThrownBy(OssFactory::instance)
                .isInstanceOf(OssException.class);
        }
    }
}
