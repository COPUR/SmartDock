package org.dromara.common.oss;

import cn.hutool.extra.spring.SpringUtil;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.dromara.common.core.constant.CacheNames;
import org.dromara.common.json.utils.JsonUtils;
import org.dromara.common.oss.adapter.s3.S3ClientFactory;
import org.dromara.common.oss.adapter.s3.S3CompatibleAdapter;
import org.dromara.common.oss.bootstrap.BootstrapResult;
import org.dromara.common.oss.bootstrap.S3BucketBootstrap;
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
import org.dromara.common.redis.utils.CacheUtils;
import org.dromara.common.redis.utils.RedisUtils;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.mockito.MockedStatic;
import org.redisson.api.RedissonClient;
import org.springframework.boot.DefaultApplicationArguments;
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
import software.amazon.awssdk.transfer.s3.model.DownloadRequest;
import software.amazon.awssdk.transfer.s3.model.FileDownload;
import software.amazon.awssdk.transfer.s3.model.FileUpload;
import software.amazon.awssdk.transfer.s3.model.Upload;
import software.amazon.awssdk.transfer.s3.model.UploadFileRequest;
import software.amazon.awssdk.transfer.s3.model.UploadRequest;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.URI;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Consumer;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Unit and acceptance suite for SMD-47 (Storage migration C: Garage & Ceph RGW backend profiles
 * built on the hexagonal ObjectStoragePort and S3CompatibleAdapter).
 */
@Tag("local")
class StorageMigrationCTest {

    private static OssProperties sampleProps() {
        OssProperties props = new OssProperties();
        props.setTenantId("000000");
        props.setEndpoint("objectstore:3900");
        props.setDomain("");
        props.setPrefix("docs");
        props.setAccessKey("test-access-key");
        props.setSecretKey("test-secret-key");
        props.setBucketName("smartdock");
        props.setRegion("us-east-1");
        props.setIsHttps("N");
        props.setAccessPolicy("1");
        return props;
    }

    @ParameterizedTest
    @CsvSource({
        "seaweedfs, storage-seaweedfs, 8333, true, false",
        "rustfs, storage-rustfs, 9000, true, false",
        "garage, storage-garage, 3900, true, false",
        "ceph, storage-ceph, 8000, true, false",
        "silo, storage-silo, 9000, true, true",
        "minio-els, storage-minio-els, 9000, true, true",
        "minio, storage-minio, 9000, true, true",
        "aws-s3, storage-aws-s3, 443, false, false"
    })
    void allEightBackendProfilesAreRegistered(
        String backendId,
        String expectedComposeProfile,
        int expectedPort,
        boolean expectedPathStyle,
        boolean minioCompat
    ) {
        StorageBackendType type = StorageBackendType.fromConfigValue(backendId);
        StorageCapabilityRegistry registry = new StorageCapabilityRegistry();
        StorageBackendProfile profile = registry.profileFor(backendId);
        StorageCapabilities caps = registry.capabilitiesFor(backendId);

        assertThat(type.id()).isEqualTo(backendId);
        assertThat(type.defaultPathStyle()).isEqualTo(expectedPathStyle);
        assertThat(type.isMinioCompatible()).isEqualTo(minioCompat);
        assertThat(profile.composeProfile()).isEqualTo(expectedComposeProfile);
        assertThat(profile.defaultS3Port()).isEqualTo(expectedPort);
        assertThat(caps.presignGet()).isTrue();
        assertThat(caps.presignPut()).isTrue();
        assertThat(caps.multipart()).isTrue();
        assertThat(registry.allProfiles()).hasSize(8);
        assertThat(registry.allBackends()).hasSize(8);
    }

    @Test
    void garageAndCephProfilesMatchCardCSpecification() {
        StorageCapabilityRegistry registry = new StorageCapabilityRegistry();

        StorageBackendProfile garage = registry.profileFor(StorageBackendType.GARAGE);
        assertThat(garage.composeProfile()).isEqualTo("storage-garage");
        assertThat(garage.defaultS3Port()).isEqualTo(3900);
        assertThat(garage.operationalFootprint())
            .isEqualTo(StorageBackendProfile.OperationalFootprint.LIGHTWEIGHT);
        assertThat(garage.publicBucketReadMode())
            .isEqualTo(StorageBackendProfile.PublicBucketReadMode.PRESIGN_GET_DEGRADATION);
        assertThat(garage.capabilities().objectLock()).isFalse();
        assertThat(garage.capabilities().versioning()).isFalse();
        assertThat(garage.capabilities().bucketNotifications()).isFalse();
        assertThat(garage.capabilities().bucketPolicy()).isFalse();
        assertThat(garage.capabilities().anonymousRead()).isFalse();
        assertThat(garage.operationalNotes()).isNotEmpty();

        StorageBackendProfile ceph = registry.profileFor(StorageBackendType.CEPH);
        assertThat(ceph.composeProfile()).isEqualTo("storage-ceph");
        assertThat(ceph.defaultS3Port()).isEqualTo(8000);
        assertThat(ceph.operationalFootprint())
            .isEqualTo(StorageBackendProfile.OperationalFootprint.HEAVY_SINGLE_NODE_DEMO_ONLY);
        assertThat(ceph.publicBucketReadMode())
            .isEqualTo(StorageBackendProfile.PublicBucketReadMode.DIRECT_PUBLIC_URL);
        assertThat(ceph.capabilities()).isEqualTo(StorageCapabilities.allSupported());
        assertThat(ceph.capabilities().unsupported()).isEmpty();

        // StorageBackendProfile validation guards
        assertThatThrownBy(() -> new StorageBackendProfile(
            StorageBackendType.GARAGE, garage.capabilities(), " ", 3900,
            StorageBackendProfile.PublicBucketReadMode.PRESIGN_GET_DEGRADATION,
            StorageBackendProfile.OperationalFootprint.LIGHTWEIGHT, List.of()
        )).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new StorageBackendProfile(
            StorageBackendType.GARAGE, garage.capabilities(), "storage-garage", 0,
            StorageBackendProfile.PublicBucketReadMode.PRESIGN_GET_DEGRADATION,
            StorageBackendProfile.OperationalFootprint.LIGHTWEIGHT, List.of()
        )).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void garageStartupEmitsDegradationWarnWhileCephEmitsZeroWarnings() {
        StorageCapabilityRegistry registry = new StorageCapabilityRegistry();

        StorageProperties garageProps = new StorageProperties();
        garageProps.setBackend("garage");
        garageProps.setRequiredCapabilities(List.of("presignGet, multipart"));
        StorageStartupCapabilityReporter garageReporter = new StorageStartupCapabilityReporter(garageProps, registry);
        garageReporter.run(new DefaultApplicationArguments());

        StorageCapabilityRegistry.CapabilityReport garageReport = garageReporter.lastReport().orElseThrow();
        assertThat(garageReport.backend()).isEqualTo(StorageBackendType.GARAGE);
        assertThat(garageReport.warnings()).hasSize(1);
        assertThat(garageReport.warnings().get(0))
            .contains("garage", "objectLock", "versioning", "bucketNotifications", "bucketPolicy", "120s presigned GET");

        StorageProperties cephProps = new StorageProperties();
        cephProps.setBackend("ceph");
        cephProps.setRequiredCapabilities(List.of("objectLock", "versioning", "bucketPolicy"));
        StorageStartupCapabilityReporter cephReporter = new StorageStartupCapabilityReporter(cephProps, registry);
        cephReporter.run(new DefaultApplicationArguments());

        StorageCapabilityRegistry.CapabilityReport cephReport = cephReporter.lastReport().orElseThrow();
        assertThat(cephReport.backend()).isEqualTo(StorageBackendType.CEPH);
        assertThat(cephReport.warnings()).isEmpty();
        assertThat(cephReport.unsupportedOptionalCapabilities()).isEmpty();
    }

    @Test
    void garageFailsFastWhenUnsupportedCapabilityIsRequired() {
        StorageCapabilityRegistry registry = new StorageCapabilityRegistry();
        StorageProperties props = new StorageProperties();
        props.setBackend("garage");
        props.setRequiredCapabilities(List.of("objectLock", "versioning"));

        StorageStartupCapabilityReporter reporter = new StorageStartupCapabilityReporter(props, registry);
        assertThatThrownBy(reporter::reportStartup)
            .isInstanceOf(UnsupportedCapabilityException.class)
            .satisfies(ex -> {
                UnsupportedCapabilityException uce = (UnsupportedCapabilityException) ex;
                assertThat(uce.backend()).isEqualTo("garage");
                assertThat(uce.missingCapabilities()).containsExactlyInAnyOrder(
                    StorageCapability.OBJECT_LOCK,
                    StorageCapability.VERSIONING
                );
            });
        assertThat(reporter.lastReport()).isEmpty();
    }

    @Test
    void backendDefaultResolutionAutoConfigAndProbeReconciliation() {
        assertThat(StorageBackendType.resolveDefault(null, false)).isEqualTo(StorageBackendType.SEAWEEDFS);
        assertThat(StorageBackendType.resolveDefault("  ", true)).isEqualTo(StorageBackendType.MINIO);
        assertThat(StorageBackendType.resolveDefault("CEPH", true)).isEqualTo(StorageBackendType.CEPH);
        assertThatThrownBy(() -> StorageBackendType.fromConfigValue("")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> StorageBackendType.fromConfigValue("invalid")).isInstanceOf(IllegalArgumentException.class);

        StorageAutoConfiguration autoConfig = new StorageAutoConfiguration();
        StorageCapabilityRegistry registry = autoConfig.storageCapabilityRegistry();
        StorageProperties props = new StorageProperties();
        props.setStartupReportEnabled(false);
        props.setPathStyle(false);
        assertThat(props.resolvePathStyle()).isFalse();
        props.setPathStyle(null);
        props.setBackend("aws-s3");
        assertThat(props.resolvePathStyle()).isFalse();
        props.setBackend("garage");
        assertThat(props.resolvePathStyle()).isTrue();
        props.setRequiredCapabilities(List.of("", "  "));
        assertThat(props.parseRequiredCapabilities()).isEmpty();

        StorageStartupCapabilityReporter reporter = autoConfig.storageStartupCapabilityReporter(props, registry);
        reporter.run(new DefaultApplicationArguments());
        assertThat(reporter.lastReport()).isEmpty();

        assertThat(registry.reconcileWithProbe(StorageBackendType.CEPH, Map.of()).warnings()).isEmpty();
        StorageCapabilityRegistry.ProbeReconciliation mismatch = registry.reconcileWithProbe(
            StorageBackendType.GARAGE,
            Map.of(StorageCapability.OBJECT_LOCK, true, StorageCapability.PRESIGN_GET, true)
        );
        assertThat(mismatch.effectiveCapabilities().objectLock()).isFalse();
        assertThat(mismatch.warnings()).hasSize(1);
    }

    @Test
    void domainValueObjectsEnforceFailClosedValidation() throws Exception {
        ObjectRef ref = ObjectRef.of(" garage ", " 2026/01/file.txt ", " v1 ");
        assertThat(ref.profile()).isEqualTo("garage");
        assertThat(ref.key()).isEqualTo("2026/01/file.txt");
        assertThat(ref.versionId()).isEqualTo("v1");
        assertThat(ObjectRef.of("garage", "k", "   ").versionId()).isNull();

        assertThatThrownBy(() -> ObjectRef.of("", "k")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> ObjectRef.of("garage", "  ")).isInstanceOf(IllegalArgumentException.class);

        assertThat(StorageCapability.fromName("object-lock")).isEqualTo(StorageCapability.OBJECT_LOCK);
        assertThat(StorageCapability.fromName("BUCKET_POLICY")).isEqualTo(StorageCapability.BUCKET_POLICY);
        assertThatThrownBy(() -> StorageCapability.fromName("")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> StorageCapability.fromName("unknown")).isInstanceOf(IllegalArgumentException.class);

        StorageCapabilities partial = StorageCapabilities.of(EnumSet.of(StorageCapability.PRESIGN_GET));
        assertThat(partial.supported()).containsExactly(StorageCapability.PRESIGN_GET);
        assertThat(partial.missingFrom(List.of(StorageCapability.PRESIGN_GET, StorageCapability.MULTIPART)))
            .containsExactly(StorageCapability.MULTIPART);
        assertThat(partial.missingFrom(List.of())).isEmpty();

        assertThatThrownBy(() -> PutObjectCommand.fromStream(ref, new ByteArrayInputStream(new byte[0]), -1, "text/plain"))
            .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new StoredObject(ref, "etag", " ", 1, "text/plain"))
            .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new PresignedUrl(" ", Duration.ofSeconds(10), Instant.now()))
            .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new PresignedUrl("https://example.test/x", Duration.ZERO, Instant.now()))
            .isInstanceOf(IllegalArgumentException.class);

        try (ObjectStream os = new ObjectStream(ref, new ByteArrayInputStream("hi".getBytes(StandardCharsets.UTF_8)),
            2, "text/plain", "etag-1")) {
            assertThat(os.ref()).isEqualTo(ref);
            assertThat(os.contentLength()).isEqualTo(2);
            assertThat(os.contentType()).isEqualTo("text/plain");
            assertThat(os.eTag()).isEqualTo("etag-1");
            assertThat(os.readAllBytes()).isEqualTo("hi".getBytes(StandardCharsets.UTF_8));
        }
        try (ObjectStream os2 = new ObjectStream(ref, new ByteArrayInputStream("ab".getBytes(StandardCharsets.UTF_8)),
            2, "text/plain", "etag-2")) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            assertThat(os2.writeTo(out)).isEqualTo(2L);
            assertThat(out.toString(StandardCharsets.UTF_8)).isEqualTo("ab");
        }

        HealthStatus up = HealthStatus.up("ceph", "s3:HeadBucket", "ok", StorageCapabilities.allSupported());
        HealthStatus degraded = HealthStatus.degraded("garage", "s3:HeadBucket", "warn", partial);
        HealthStatus down = HealthStatus.down("garage", "s3:HeadBucket", "err", partial);
        assertThat(up.isHealthy()).isTrue();
        assertThat(degraded.isHealthy()).isTrue();
        assertThat(down.isHealthy()).isFalse();
        assertThatThrownBy(() -> HealthStatus.up("", "s3:HeadBucket", "ok", partial))
            .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> HealthStatus.up("ceph", " ", "ok", partial))
            .isInstanceOf(IllegalArgumentException.class);

        assertThat(AccessPolicyType.getByType("0")).isEqualTo(AccessPolicyType.PRIVATE);
        assertThat(AccessPolicyType.getByType("1")).isEqualTo(AccessPolicyType.PUBLIC);
        assertThat(AccessPolicyType.getByType("2")).isEqualTo(AccessPolicyType.CUSTOM);
        assertThatThrownBy(() -> AccessPolicyType.getByType("9")).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void bucketBootstrapAppliesPolicyOnCephSkipsPolicyOnGarageAndRemainsIdempotent() {
        StorageCapabilityRegistry registry = new StorageCapabilityRegistry();
        BucketAdminOperations cephAdmin = mock(BucketAdminOperations.class);
        S3BucketBootstrap cephBootstrap = new S3BucketBootstrap(cephAdmin);

        when(cephAdmin.bucketExists("smartdock")).thenReturn(false);
        when(cephAdmin.getBucketPolicy("smartdock")).thenReturn(Optional.empty());
        BootstrapResult created = cephBootstrap.provision(
            "smartdock", true, registry.capabilitiesFor(StorageBackendType.CEPH));
        assertThat(created.bucketCreated()).isTrue();
        assertThat(created.anonymousReadPolicyApplied()).isTrue();
        assertThat(created.policyStatus()).isEqualTo(BootstrapResult.PolicyStatus.APPLIED);

        when(cephAdmin.bucketExists("smartdock")).thenReturn(true);
        when(cephAdmin.getBucketPolicy("smartdock"))
            .thenReturn(Optional.of(S3BucketBootstrap.buildAnonymousReadPolicy("smartdock")));
        BootstrapResult second = cephBootstrap.provision(
            "smartdock", true, registry.capabilitiesFor(StorageBackendType.CEPH));
        assertThat(second.bucketCreated()).isFalse();
        assertThat(second.policyStatus()).isEqualTo(BootstrapResult.PolicyStatus.ALREADY_APPLIED);
        verify(cephAdmin, times(1)).createBucket("smartdock");
        verify(cephAdmin, times(1)).putBucketPolicy(any(), any());

        BucketAdminOperations garageAdmin = mock(BucketAdminOperations.class);
        when(garageAdmin.bucketExists("smartdock-garage")).thenReturn(false);
        S3BucketBootstrap garageBootstrap = new S3BucketBootstrap(garageAdmin);
        BootstrapResult garageRes = garageBootstrap.provision(
            "smartdock-garage", true, registry.capabilitiesFor(StorageBackendType.GARAGE));
        assertThat(garageRes.bucketCreated()).isTrue();
        assertThat(garageRes.anonymousReadPolicyApplied()).isFalse();
        assertThat(garageRes.policyStatus()).isEqualTo(BootstrapResult.PolicyStatus.SKIPPED_UNSUPPORTED);
        assertThat(garageRes.warnings()).hasSize(1);
        verify(garageAdmin).createBucket("smartdock-garage");
        verify(garageAdmin, never()).putBucketPolicy(any(), any());

        when(garageAdmin.bucketExists("smartdock-garage")).thenReturn(true);
        BootstrapResult garageSecond = garageBootstrap.provision(
            "smartdock-garage", false, registry.capabilitiesFor(StorageBackendType.GARAGE));
        assertThat(garageSecond.bucketCreated()).isFalse();
        assertThat(garageSecond.policyStatus()).isEqualTo(BootstrapResult.PolicyStatus.SKIPPED_NOT_REQUESTED);

        assertThatThrownBy(() -> cephBootstrap.provision("", true, StorageCapabilities.allSupported()))
            .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> cephBootstrap.provision("Invalid_Bucket", true, StorageCapabilities.allSupported()))
            .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void s3ClientFactoryResolvesUrlsPathStyleAndCreatesClientBundle() {
        OssProperties props = sampleProps();
        assertThat(S3ClientFactory.resolveEndpoint(props)).isEqualTo("http://objectstore:3900");
        assertThat(S3ClientFactory.resolveDomain(props)).isEqualTo("http://objectstore:3900");
        assertThat(S3ClientFactory.resolveBaseUrl(props)).isEqualTo("http://objectstore:3900/smartdock");
        assertThat(S3ClientFactory.resolveRegion(props)).isEqualTo(Region.US_EAST_1);
        assertThat(S3ClientFactory.resolvePathStyle(props, StorageBackendType.GARAGE, null)).isTrue();
        assertThat(S3ClientFactory.resolvePathStyle(props, StorageBackendType.CEPH, null)).isTrue();
        assertThat(S3ClientFactory.resolvePathStyle(props, StorageBackendType.AWS_S3, null)).isFalse();
        assertThat(S3ClientFactory.resolvePathStyle(props, StorageBackendType.GARAGE, false)).isFalse();

        OssProperties custom = sampleProps();
        custom.setIsHttps("Y");
        custom.setDomain("https://files.example.test/oss");
        custom.setRegion("");
        assertThat(S3ClientFactory.resolveDomain(custom)).isEqualTo("https://files.example.test/oss");
        assertThat(S3ClientFactory.resolveBaseUrl(custom)).isEqualTo("https://files.example.test/oss/smartdock");
        assertThat(S3ClientFactory.resolveRegion(custom)).isEqualTo(Region.US_EAST_1);

        OssProperties cloud = sampleProps();
        cloud.setEndpoint("oss-cn-hangzhou.aliyuncs.com");
        assertThat(S3ClientFactory.resolvePathStyle(cloud, StorageBackendType.CEPH, null)).isFalse();
        assertThat(S3ClientFactory.resolveBaseUrl(cloud)).isEqualTo("http://smartdock.oss-cn-hangzhou.aliyuncs.com");

        try (S3ClientFactory.S3ClientBundle bundle = S3ClientFactory.create(props, StorageBackendType.GARAGE, null)) {
            assertThat(bundle.pathStyle()).isTrue();
            assertThat(bundle.client()).isNotNull();
        }
    }

    @Test
    @SuppressWarnings("unchecked")
    void s3CompatibleAdapterExecutesGarageAndCephOperations(@TempDir Path tempDir) throws Exception {
        OssProperties props = sampleProps();
        StorageCapabilityRegistry registry = new StorageCapabilityRegistry();
        S3AsyncClient s3 = mock(S3AsyncClient.class);
        S3TransferManager tm = mock(S3TransferManager.class);
        S3Presigner presigner = mock(S3Presigner.class);

        S3CompatibleAdapter adapter = new S3CompatibleAdapter(
            "garage",
            props,
            StorageBackendType.GARAGE,
            registry.capabilitiesFor(StorageBackendType.GARAGE),
            s3,
            tm,
            presigner
        );
        ObjectRef ref = ObjectRef.of("garage", "docs/2026/01/hello.txt");

        Upload mockUpload = mock(Upload.class);
        when(mockUpload.completionFuture()).thenReturn(CompletableFuture.completedFuture(
            CompletedUpload.builder().response(PutObjectResponse.builder().eTag("etag-1").build()).build()));
        when(tm.upload(any(UploadRequest.class))).thenAnswer(inv -> {
            UploadRequest req = inv.getArgument(0);
            req.requestBody().subscribe(new org.reactivestreams.Subscriber<ByteBuffer>() {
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
            return mockUpload;
        });

        StoredObject stored = adapter.put(PutObjectCommand.fromStream(
            ref, new ByteArrayInputStream("hello".getBytes(StandardCharsets.UTF_8)),
            5L, "text/plain", "XUFAKrxLKna5cZ2REBfFkg==", Map.of("k", "v")));
        assertThat(stored.eTag()).isEqualTo("etag-1");

        Path file = tempDir.resolve("f.txt");
        Files.writeString(file, "abc", StandardCharsets.UTF_8);
        FileUpload mockFileUpload = mock(FileUpload.class);
        when(mockFileUpload.completionFuture()).thenReturn(CompletableFuture.completedFuture(
            CompletedFileUpload.builder().response(PutObjectResponse.builder().eTag("etag-f").build()).build()));
        when(tm.uploadFile(any(UploadFileRequest.class))).thenReturn(mockFileUpload);
        assertThat(adapter.put(PutObjectCommand.fromFile(ref, file, "text/plain", null)).eTag()).isEqualTo("etag-f");

        ResponseInputStream<GetObjectResponse> responseStream = new ResponseInputStream<>(
            GetObjectResponse.builder().contentLength(5L).contentType("text/plain").eTag("etag-1").build(),
            AbortableInputStream.create(new ByteArrayInputStream("hello".getBytes(StandardCharsets.UTF_8)))
        );
        when(s3.getObject(any(GetObjectRequest.class), any(AsyncResponseTransformer.class)))
            .thenReturn(CompletableFuture.completedFuture(responseStream));
        try (ObjectStream got = adapter.get(ObjectRef.of("garage", "docs/2026/01/hello.txt", "v1"))) {
            assertThat(new String(got.readAllBytes(), StandardCharsets.UTF_8)).isEqualTo("hello");
        }

        when(s3.headObject(any(HeadObjectRequest.class)))
            .thenReturn(CompletableFuture.completedFuture(HeadObjectResponse.builder().build()));
        assertThat(adapter.exists(ref)).isTrue();
        when(s3.headObject(any(HeadObjectRequest.class)))
            .thenReturn(CompletableFuture.failedFuture(NoSuchKeyException.builder().message("404").build()));
        assertThat(adapter.exists(ref)).isFalse();
        when(s3.headObject(any(HeadObjectRequest.class)))
            .thenReturn(CompletableFuture.failedFuture(S3Exception.builder().statusCode(500).message("err").build()));
        assertThatThrownBy(() -> adapter.exists(ref)).isInstanceOf(OssException.class);

        when(s3.deleteObject(any(DeleteObjectRequest.class)))
            .thenReturn(CompletableFuture.completedFuture(DeleteObjectResponse.builder().build()));
        adapter.delete(ref);

        PresignedGetObjectRequest pGet = mock(PresignedGetObjectRequest.class);
        when(pGet.url()).thenReturn(URI.create("http://objectstore:3900/smartdock/docs/2026/01/hello.txt?sig=g").toURL());
        when(presigner.presignGetObject(any(GetObjectPresignRequest.class))).thenReturn(pGet);
        assertThat(adapter.presignGet(ref, Duration.ofSeconds(120)).url()).contains("sig=g");

        PresignedPutObjectRequest pPut = mock(PresignedPutObjectRequest.class);
        when(pPut.url()).thenReturn(URI.create("http://objectstore:3900/smartdock/docs/2026/01/hello.txt?sig=p").toURL());
        when(presigner.presignPutObject(any(PutObjectPresignRequest.class))).thenReturn(pPut);
        assertThat(adapter.presignPut(ref, Duration.ofSeconds(60), Map.of("m", "1")).url()).contains("sig=p");

        when(s3.headBucket(any(HeadBucketRequest.class)))
            .thenReturn(CompletableFuture.completedFuture(HeadBucketResponse.builder().build()));
        HealthStatus up = adapter.health();
        assertThat(up.status()).isEqualTo(HealthStatus.Status.UP);
        assertThat(up.backend()).isEqualTo("garage");
        assertThat(up.checkMethod()).isEqualTo("s3:HeadBucket");

        when(s3.headBucket(any(HeadBucketRequest.class)))
            .thenReturn(CompletableFuture.failedFuture(NoSuchBucketException.builder().message("missing").build()));
        assertThat(adapter.bucketExists("smartdock")).isFalse();
        assertThat(adapter.health().status()).isEqualTo(HealthStatus.Status.DOWN);

        when(s3.createBucket(any(CreateBucketRequest.class)))
            .thenReturn(CompletableFuture.completedFuture(CreateBucketResponse.builder().build()));
        adapter.createBucket("smartdock");

        S3Exception noPolicy = (S3Exception) S3Exception.builder()
            .statusCode(404)
            .awsErrorDetails(AwsErrorDetails.builder().errorCode("NoSuchBucketPolicy").build())
            .build();
        when(s3.getBucketPolicy(any(GetBucketPolicyRequest.class)))
            .thenReturn(CompletableFuture.failedFuture(noPolicy));
        assertThat(adapter.getBucketPolicy("smartdock")).isEmpty();
        when(s3.getBucketPolicy(any(GetBucketPolicyRequest.class)))
            .thenReturn(CompletableFuture.completedFuture(GetBucketPolicyResponse.builder().policy("{}").build()));
        assertThat(adapter.getBucketPolicy("smartdock")).contains("{}");

        when(s3.putBucketPolicy(any(PutBucketPolicyRequest.class)))
            .thenReturn(CompletableFuture.completedFuture(PutBucketPolicyResponse.builder().build()));
        adapter.putBucketPolicy("smartdock", "{}");

        ResponsePublisher<GetObjectResponse> publisher = mock(ResponsePublisher.class);
        when(publisher.response()).thenReturn(GetObjectResponse.builder().contentLength(2L).build());
        when(publisher.subscribe(any(Consumer.class))).thenAnswer(inv -> {
            Consumer<ByteBuffer> c = inv.getArgument(0);
            c.accept(ByteBuffer.wrap("ok".getBytes(StandardCharsets.UTF_8)));
            return CompletableFuture.completedFuture(null);
        });
        Download<ResponsePublisher<GetObjectResponse>> dl = mock(Download.class);
        when(dl.completionFuture()).thenReturn(CompletableFuture.completedFuture(
            CompletedDownload.<ResponsePublisher<GetObjectResponse>>builder().result(publisher).build()));
        when(tm.download(any(DownloadRequest.class))).thenReturn(dl);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        AtomicLong seen = new AtomicLong();
        WriteOutSubscriber<OutputStream> sub = adapter.downloadSubscriber("docs/2026/01/hello.txt", seen::set);
        sub.writeTo(out);
        assertThat(out.toString(StandardCharsets.UTF_8)).isEqualTo("ok");

        FileDownload fdl = mock(FileDownload.class);
        when(fdl.completionFuture()).thenReturn(CompletableFuture.completedFuture(
            CompletedFileDownload.builder().response(GetObjectResponse.builder().build()).build()));
        when(tm.downloadFile(any(Consumer.class))).thenReturn(fdl);
        Path tmp = adapter.fileDownload("docs/2026/01/hello.txt");
        Files.deleteIfExists(tmp);

        assertThat(adapter.backendType()).isEqualTo(StorageBackendType.GARAGE);
        assertThat(adapter.accessPolicy()).isEqualTo(AccessPolicyType.PUBLIC);
        assertThat(adapter.generateKey(".txt")).startsWith("docs/").endsWith(".txt");
        assertThat(adapter.getEndpoint()).isEqualTo("http://objectstore:3900");
        assertThat(adapter.getDomain()).isEqualTo("http://objectstore:3900");
        assertThat(adapter.getScheme()).isEqualTo("http://");
        assertThat(adapter.checkPropertiesSame(sampleProps())).isTrue();

        // Single-part fallback when multipart=false & UnsupportedCapabilityException on presign
        StorageCapabilities none = StorageCapabilities.of(EnumSet.noneOf(StorageCapability.class));
        S3CompatibleAdapter limited = new S3CompatibleAdapter(
            "limited", props, StorageBackendType.GARAGE, none, s3, tm, presigner);
        when(s3.putObject(any(PutObjectRequest.class), any(AsyncRequestBody.class)))
            .thenReturn(CompletableFuture.completedFuture(PutObjectResponse.builder().eTag("single").build()));
        assertThat(limited.put(PutObjectCommand.fromBytes(ref, "x".getBytes(StandardCharsets.UTF_8), "text/plain")).eTag())
            .isEqualTo("single");
        assertThatThrownBy(() -> limited.presignGet(ref, Duration.ofSeconds(30)))
            .isInstanceOf(UnsupportedCapabilityException.class);
        assertThatThrownBy(() -> limited.presignPut(ref, Duration.ofSeconds(30), Map.of()))
            .isInstanceOf(UnsupportedCapabilityException.class);

        adapter.close();
    }

    @Test
    void ossClientFacadeAndOssFactoryDelegateCleanly(@TempDir Path tempDir) throws Exception {
        OssProperties props = sampleProps();
        ObjectStoragePort port = mock(ObjectStoragePort.class);
        OssClient facade = new OssClient("garage", props, port);

        assertThat(facade.asPort()).isSameAs(port);
        assertThat(facade.getConfigKey()).isEqualTo("garage");
        assertThat(facade.checkPropertiesSame(sampleProps())).isTrue();
        assertThat(facade.getIsHttps()).isEqualTo("http://");
        assertThat(facade.getEndpoint()).isEqualTo("http://objectstore:3900");
        assertThat(facade.getDomain()).isEqualTo("http://objectstore:3900");

        when(port.accessPolicy()).thenReturn(AccessPolicyType.PUBLIC);
        assertThat(facade.getAccessPolicy()).isEqualTo(AccessPolicyType.PUBLIC);
        when(port.publicUrl(any())).thenReturn("http://objectstore:3900/smartdock/__probe__");
        assertThat(facade.getUrl()).isEqualTo("http://objectstore:3900/smartdock");
        when(port.resolveKey("a.txt")).thenReturn("a.txt");
        assertThat(facade.removeBaseUrl("a.txt")).isEqualTo("a.txt");

        when(port.put(any(PutObjectCommand.class))).thenAnswer(inv -> {
            PutObjectCommand cmd = inv.getArgument(0);
            return new StoredObject(cmd.ref(), "e1", "http://objectstore:3900/smartdock/" + cmd.ref().key(), 3L, "text/plain");
        });
        assertThat(facade.uploadSuffix("hey".getBytes(StandardCharsets.UTF_8), ".txt", "text/plain").getETag()).isEqualTo("e1");
        assertThat(facade.uploadSuffix(new ByteArrayInputStream("hey".getBytes(StandardCharsets.UTF_8)), ".txt", 3L, "text/plain").getETag())
            .isEqualTo("e1");
        Path f = tempDir.resolve("u.txt");
        Files.writeString(f, "hey", StandardCharsets.UTF_8);
        assertThat(facade.uploadSuffix(f.toFile(), ".txt").getETag()).isEqualTo("e1");

        when(port.get(ObjectRef.of("garage", "a.txt"))).thenAnswer(inv ->
            new ObjectStream(ObjectRef.of("garage", "a.txt"),
                new ByteArrayInputStream("body".getBytes(StandardCharsets.UTF_8)), 4L, "text/plain", "e1"));
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        facade.download("a.txt", out, l -> {});
        assertThat(out.toString(StandardCharsets.UTF_8)).isEqualTo("body");
        try (InputStream in = facade.getObjectContent("a.txt")) {
            assertThat(new String(in.readAllBytes(), StandardCharsets.UTF_8)).isEqualTo("body");
        }
        Path dl = facade.fileDownload("a.txt");
        Files.deleteIfExists(dl);
        facade.delete("a.txt");

        when(port.presignGet(ObjectRef.of("garage", "a.txt"), Duration.ofSeconds(120)))
            .thenReturn(new PresignedUrl("http://g", Duration.ofSeconds(120), Instant.now().plusSeconds(120)));
        assertThat(facade.createPresignedGetUrl("a.txt", Duration.ofSeconds(120))).isEqualTo("http://g");
        when(port.presignPut(ObjectRef.of("garage", "a.txt"), Duration.ofSeconds(60), Map.of()))
            .thenReturn(new PresignedUrl("http://p", Duration.ofSeconds(60), Instant.now().plusSeconds(60)));
        assertThat(facade.createPresignedPutUrl("a.txt", Duration.ofSeconds(60), Map.of())).isEqualTo("http://p");

        try (MockedStatic<SpringUtil> springUtil = mockStatic(SpringUtil.class)) {
            springUtil.when(() -> SpringUtil.getBean(ObjectMapper.class)).thenReturn(new ObjectMapper());
            springUtil.when(() -> SpringUtil.getBean(RedissonClient.class)).thenReturn(mock(RedissonClient.class));
            springUtil.when(() -> SpringUtil.getBean(CacheManager.class)).thenReturn(mock(CacheManager.class));

            String json = JsonUtils.toJsonString(props);
            try (MockedStatic<RedisUtils> redis = mockStatic(RedisUtils.class);
                 MockedStatic<CacheUtils> cache = mockStatic(CacheUtils.class)) {
                redis.when(() -> RedisUtils.getCacheObject(OssConstant.DEFAULT_CONFIG_KEY)).thenReturn("garage");
                cache.when(() -> CacheUtils.get(CacheNames.SYS_OSS_CONFIG, "garage")).thenReturn(json);

                ObjectStoragePort resolvedPort = OssFactory.port();
                assertThat(resolvedPort).isInstanceOf(S3CompatibleAdapter.class);
                assertThat(((S3CompatibleAdapter) resolvedPort).backendType()).isEqualTo(StorageBackendType.GARAGE);

                OssProperties cephProps = sampleProps();
                cephProps.setEndpoint("objectstore:8000");
                cache.when(() -> CacheUtils.get(CacheNames.SYS_OSS_CONFIG, "ceph"))
                    .thenReturn(JsonUtils.toJsonString(cephProps));
                ObjectStoragePort cephPort = OssFactory.port("ceph");
                assertThat(((S3CompatibleAdapter) cephPort).backendType()).isEqualTo(StorageBackendType.CEPH);

                redis.when(() -> RedisUtils.getCacheObject(OssConstant.DEFAULT_CONFIG_KEY)).thenReturn("");
                assertThatThrownBy(OssFactory::port).isInstanceOf(OssException.class);
                cache.when(() -> CacheUtils.get(CacheNames.SYS_OSS_CONFIG, "missing")).thenReturn(null);
                assertThatThrownBy(() -> OssFactory.port("missing")).isInstanceOf(OssException.class);
            }
        }
    }
}
