package org.dromara.common.oss.adapter.s3;

import cn.hutool.core.io.IoUtil;
import cn.hutool.core.util.IdUtil;
import lombok.extern.slf4j.Slf4j;
import org.dromara.common.core.utils.DateUtils;
import org.dromara.common.core.utils.StringUtils;
import org.dromara.common.core.utils.file.FileUtils;
import org.dromara.common.oss.capability.StorageBackendType;
import org.dromara.common.oss.capability.StorageCapabilityRegistry;
import org.dromara.common.oss.core.WriteOutSubscriber;
import org.dromara.common.oss.enums.AccessPolicyType;
import org.dromara.common.oss.exception.OssException;
import org.dromara.common.oss.exception.OssObjectNotFoundException;
import org.dromara.common.oss.port.BucketAdminOperations;
import org.dromara.common.oss.port.HealthStatus;
import org.dromara.common.oss.port.ListableObjectStoragePort;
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
import software.amazon.awssdk.core.ResponseInputStream;
import software.amazon.awssdk.core.async.AsyncRequestBody;
import software.amazon.awssdk.core.async.AsyncResponseTransformer;
import software.amazon.awssdk.core.async.BlockingInputStreamAsyncRequestBody;
import software.amazon.awssdk.core.async.ResponsePublisher;
import software.amazon.awssdk.services.s3.S3AsyncClient;
import software.amazon.awssdk.services.s3.model.CreateBucketRequest;
import software.amazon.awssdk.services.s3.model.DeleteObjectRequest;
import software.amazon.awssdk.services.s3.model.GetBucketPolicyRequest;
import software.amazon.awssdk.services.s3.model.GetBucketPolicyResponse;
import software.amazon.awssdk.services.s3.model.GetObjectRequest;
import software.amazon.awssdk.services.s3.model.GetObjectResponse;
import software.amazon.awssdk.services.s3.model.HeadBucketRequest;
import software.amazon.awssdk.services.s3.model.HeadObjectRequest;
import software.amazon.awssdk.services.s3.model.ListObjectsV2Request;
import software.amazon.awssdk.services.s3.model.ListObjectsV2Response;
import software.amazon.awssdk.services.s3.model.NoSuchBucketException;
import software.amazon.awssdk.services.s3.model.NoSuchKeyException;
import software.amazon.awssdk.services.s3.model.PutBucketPolicyRequest;
import software.amazon.awssdk.services.s3.model.PutObjectRequest;
import software.amazon.awssdk.services.s3.model.PutObjectResponse;
import software.amazon.awssdk.services.s3.model.S3Exception;
import software.amazon.awssdk.services.s3.model.S3Object;
import software.amazon.awssdk.services.s3.presigner.S3Presigner;
import software.amazon.awssdk.services.s3.presigner.model.GetObjectPresignRequest;
import software.amazon.awssdk.services.s3.presigner.model.PutObjectPresignRequest;
import software.amazon.awssdk.transfer.s3.S3TransferManager;
import software.amazon.awssdk.transfer.s3.model.CompletedFileUpload;
import software.amazon.awssdk.transfer.s3.model.CompletedUpload;
import software.amazon.awssdk.transfer.s3.model.Download;
import software.amazon.awssdk.transfer.s3.model.DownloadRequest;
import software.amazon.awssdk.transfer.s3.model.FileDownload;
import software.amazon.awssdk.transfer.s3.model.FileUpload;
import software.amazon.awssdk.transfer.s3.model.Upload;
import software.amazon.awssdk.transfer.s3.model.UploadFileRequest;
import software.amazon.awssdk.transfer.s3.model.UploadRequest;
import software.amazon.awssdk.transfer.s3.progress.LoggingTransferListener;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.URL;
import java.nio.channels.Channels;
import java.nio.channels.WritableByteChannel;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.CompletionException;
import java.util.function.Consumer;

/**
 * Single AWS SDK v2 S3-compatible adapter implementing {@link ObjectStoragePort} and
 * {@link BucketAdminOperations} for all eight selectable backends (SMD-45 / SMD-48).
 */
@Slf4j
public class S3CompatibleAdapter implements ObjectStoragePort, BucketAdminOperations, ListableObjectStoragePort, AutoCloseable {

    public static final String HEALTH_CHECK_METHOD = "s3:HeadBucket";

    private final String configKey;
    private final OssProperties properties;
    private final StorageBackendType backendType;
    private final Boolean pathStyleOverride;
    private final StorageCapabilities capabilities;
    private final S3AsyncClient client;
    private final S3TransferManager transferManager;
    private final S3Presigner presigner;

    public S3CompatibleAdapter(String configKey, OssProperties properties) {
        this(
            configKey,
            properties,
            resolveBackendFromEnvironment(configKey),
            new StorageCapabilityRegistry(),
            resolvePathStyleOverrideFromEnvironment()
        );
    }

    public S3CompatibleAdapter(
        String configKey,
        OssProperties properties,
        StorageBackendType backendType,
        StorageCapabilityRegistry capabilityRegistry,
        Boolean pathStyleOverride
    ) {
        this.configKey = Objects.requireNonNull(configKey, "configKey must not be null");
        this.properties = Objects.requireNonNull(properties, "properties must not be null");
        this.backendType = Objects.requireNonNull(backendType, "backendType must not be null");
        this.pathStyleOverride = pathStyleOverride;
        this.capabilities = Objects.requireNonNull(capabilityRegistry, "capabilityRegistry must not be null")
            .capabilitiesFor(backendType);
        try {
            S3ClientFactory.S3ClientBundle bundle = S3ClientFactory.create(properties, backendType, pathStyleOverride);
            this.client = bundle.client();
            this.transferManager = bundle.transferManager();
            this.presigner = bundle.presigner();
        } catch (Exception e) {
            if (e instanceof OssException ossException) {
                throw ossException;
            }
            throw new OssException("配置错误! 请检查系统配置:[" + e.getMessage() + "]");
        }
    }

    public S3CompatibleAdapter(
        String configKey,
        OssProperties properties,
        StorageBackendType backendType,
        StorageCapabilities capabilities,
        S3AsyncClient client,
        S3TransferManager transferManager,
        S3Presigner presigner
    ) {
        this.configKey = Objects.requireNonNull(configKey, "configKey must not be null");
        this.properties = Objects.requireNonNull(properties, "properties must not be null");
        this.backendType = Objects.requireNonNull(backendType, "backendType must not be null");
        this.pathStyleOverride = null;
        this.capabilities = Objects.requireNonNull(capabilities, "capabilities must not be null");
        this.client = Objects.requireNonNull(client, "client must not be null");
        this.transferManager = Objects.requireNonNull(transferManager, "transferManager must not be null");
        this.presigner = Objects.requireNonNull(presigner, "presigner must not be null");
    }

    @Override
    public StoredObject put(PutObjectCommand cmd) {
        Objects.requireNonNull(cmd, "PutObjectCommand must not be null");
        if (cmd.isFileUpload()) {
            return putFile(cmd);
        }
        return putStream(cmd);
    }

    private StoredObject putFile(PutObjectCommand cmd) {
        try {
            PutObjectRequest putRequest = buildPutObjectRequest(cmd);
            UploadFileRequest.Builder uploadBuilder = UploadFileRequest.builder()
                .source(cmd.sourceFile())
                .putObjectRequest(putRequest);
            if (log.isDebugEnabled()) {
                uploadBuilder.addTransferListener(LoggingTransferListener.create());
            }
            FileUpload fileUpload = transferManager.uploadFile(uploadBuilder.build());
            CompletedFileUpload result = fileUpload.completionFuture().join();
            String eTag = result.response().eTag();
            return new StoredObject(cmd.ref(), eTag, publicUrl(cmd.ref()), cmd.contentLength(), cmd.contentType());
        } catch (Exception e) {
            throw new OssException("上传文件失败，请检查配置信息:[" + rootMessage(e) + "]");
        }
    }

    private StoredObject putStream(PutObjectCommand cmd) {
        try {
            PutObjectRequest putRequest = buildPutObjectRequest(cmd);
            byte[] bytes = IoUtil.readBytes(cmd.content());
            if (!capabilities.multipart()) {
                PutObjectResponse response = client.putObject(putRequest, AsyncRequestBody.fromBytes(bytes)).join();
                return new StoredObject(cmd.ref(), response.eTag(), publicUrl(cmd.ref()), bytes.length, cmd.contentType());
            }

            UploadRequest.Builder uploadBuilder = UploadRequest.builder()
                .requestBody(AsyncRequestBody.fromBytes(bytes))
                .putObjectRequest(putRequest);
            if (log.isDebugEnabled()) {
                uploadBuilder.addTransferListener(LoggingTransferListener.create());
            }
            Upload upload = transferManager.upload(uploadBuilder.build());
            CompletedUpload result = upload.completionFuture().join();
            String eTag = result.response().eTag();
            return new StoredObject(cmd.ref(), eTag, publicUrl(cmd.ref()), bytes.length, cmd.contentType());
        } catch (Exception e) {
            throw new OssException("上传文件失败，请检查配置信息:[" + rootMessage(e) + "]");
        }
    }

    private PutObjectRequest buildPutObjectRequest(PutObjectCommand cmd) {
        PutObjectRequest.Builder builder = PutObjectRequest.builder()
            .bucket(properties.getBucketName())
            .key(cmd.ref().key())
            .contentType(cmd.contentType());
        if (StringUtils.isNotEmpty(cmd.contentMd5())) {
            builder.contentMD5(cmd.contentMd5());
        }
        if (!cmd.metadata().isEmpty()) {
            builder.metadata(cmd.metadata());
        }
        return builder.build();
    }

    @Override
    public ObjectStream get(ObjectRef ref) {
        Objects.requireNonNull(ref, "ObjectRef must not be null");
        try {
            GetObjectRequest.Builder reqBuilder = GetObjectRequest.builder()
                .bucket(properties.getBucketName())
                .key(resolveKey(ref.key()));
            if (StringUtils.isNotEmpty(ref.versionId())) {
                reqBuilder.versionId(ref.versionId());
            }
            ResponseInputStream<GetObjectResponse> responseStream = client
                .getObject(reqBuilder.build(), AsyncResponseTransformer.toBlockingInputStream())
                .join();
            GetObjectResponse meta = responseStream.response();
            long length = meta != null && meta.contentLength() != null ? meta.contentLength() : -1L;
            String contentType = meta != null ? meta.contentType() : null;
            String eTag = meta != null ? meta.eTag() : null;
            Map<String, String> userMeta = (meta != null && meta.metadata() != null) ? meta.metadata() : Map.of();
            return new ObjectStream(ref, responseStream, length, contentType, eTag, userMeta);
        } catch (Exception e) {
            if (isNotFound(e)) {
                throw new OssObjectNotFoundException("文件下载失败，对象不存在:[" + rootMessage(e) + "]");
            }
            throw new OssException("文件下载失败，错误信息:[" + rootMessage(e) + "]");
        }
    }

    public WriteOutSubscriber<OutputStream> downloadSubscriber(String key, Consumer<Long> contentLengthConsumer) {
        try {
            DownloadRequest.TypedBuilder<ResponsePublisher<GetObjectResponse>> typedBuilder = DownloadRequest.builder()
                .responseTransformer(AsyncResponseTransformer.toPublisher())
                .getObjectRequest(GetObjectRequest.builder()
                    .bucket(properties.getBucketName())
                    .key(resolveKey(key))
                    .build());
            if (log.isDebugEnabled()) {
                typedBuilder.addTransferListener(LoggingTransferListener.create());
            }
            Download<ResponsePublisher<GetObjectResponse>> download = transferManager.download(typedBuilder.build());
            ResponsePublisher<GetObjectResponse> publisher = download.completionFuture().join().result();
            Optional.ofNullable(contentLengthConsumer)
                .ifPresent(consumer -> consumer.accept(publisher.response().contentLength()));
            return out -> {
                try (WritableByteChannel channel = Channels.newChannel(out)) {
                    publisher.subscribe(byteBuffer -> {
                        while (byteBuffer.hasRemaining()) {
                            try {
                                channel.write(byteBuffer);
                            } catch (IOException ioe) {
                                throw new RuntimeException(ioe);
                            }
                        }
                    }).join();
                }
            };
        } catch (Exception e) {
            if (isNotFound(e)) {
                throw new OssObjectNotFoundException("文件下载失败，对象不存在:[" + rootMessage(e) + "]");
            }
            throw new OssException("文件下载失败，错误信息:[" + rootMessage(e) + "]");
        }
    }

    public Path fileDownload(String pathOrKey) {
        Path tempFilePath = FileUtils.createTempFile().toPath();
        FileDownload downloadFile = transferManager.downloadFile(x -> {
            x.destination(tempFilePath).getObjectRequest(GetObjectRequest.builder()
                .bucket(properties.getBucketName())
                .key(resolveKey(pathOrKey))
                .build());
            if (log.isDebugEnabled()) {
                x.addTransferListener(LoggingTransferListener.create());
            }
        });
        downloadFile.completionFuture().join();
        return tempFilePath;
    }

    @Override
    public void delete(ObjectRef ref) {
        Objects.requireNonNull(ref, "ObjectRef must not be null");
        try {
            DeleteObjectRequest.Builder builder = DeleteObjectRequest.builder()
                .bucket(properties.getBucketName())
                .key(resolveKey(ref.key()));
            if (StringUtils.isNotEmpty(ref.versionId())) {
                builder.versionId(ref.versionId());
            }
            client.deleteObject(builder.build()).join();
        } catch (Exception e) {
            throw new OssException("删除文件失败，请检查配置信息:[" + rootMessage(e) + "]");
        }
    }

    @Override
    public boolean exists(ObjectRef ref) {
        Objects.requireNonNull(ref, "ObjectRef must not be null");
        try {
            HeadObjectRequest.Builder builder = HeadObjectRequest.builder()
                .bucket(properties.getBucketName())
                .key(resolveKey(ref.key()));
            if (StringUtils.isNotEmpty(ref.versionId())) {
                builder.versionId(ref.versionId());
            }
            client.headObject(builder.build()).join();
            return true;
        } catch (Exception e) {
            if (isNotFound(e)) {
                return false;
            }
            throw new OssException("检查对象存在失败，请检查配置信息:[" + rootMessage(e) + "]");
        }
    }

    @Override
    public PresignedUrl presignGet(ObjectRef ref, Duration ttl) {
        Objects.requireNonNull(ref, "ObjectRef must not be null");
        validatePositiveTtl(ttl);
        if (!capabilities.presignGet()) {
            throw new UnsupportedCapabilityException(backendType.id(), StorageCapability.PRESIGN_GET);
        }
        GetObjectPresignRequest presignRequest = GetObjectPresignRequest.builder()
            .signatureDuration(ttl)
            .getObjectRequest(GetObjectRequest.builder()
                .bucket(properties.getBucketName())
                .key(resolveKey(ref.key()))
                .build())
            .build();
        URL url = presigner.presignGetObject(presignRequest).url();
        return new PresignedUrl(url.toExternalForm(), ttl, Instant.now().plus(ttl));
    }

    @Override
    public PresignedUrl presignPut(ObjectRef ref, Duration ttl, Map<String, String> metadata) {
        Objects.requireNonNull(ref, "ObjectRef must not be null");
        validatePositiveTtl(ttl);
        if (!capabilities.presignPut()) {
            throw new UnsupportedCapabilityException(backendType.id(), StorageCapability.PRESIGN_PUT);
        }
        PutObjectRequest.Builder putBuilder = PutObjectRequest.builder()
            .bucket(properties.getBucketName())
            .key(resolveKey(ref.key()));
        if (metadata != null && !metadata.isEmpty()) {
            putBuilder.metadata(metadata);
        }
        PutObjectPresignRequest presignRequest = PutObjectPresignRequest.builder()
            .signatureDuration(ttl)
            .putObjectRequest(putBuilder.build())
            .build();
        URL url = presigner.presignPutObject(presignRequest).url();
        return new PresignedUrl(url.toExternalForm(), ttl, Instant.now().plus(ttl));
    }

    @Override
    public String publicUrl(ObjectRef ref) {
        Objects.requireNonNull(ref, "ObjectRef must not be null");
        return getBaseUrl() + StringUtils.SLASH + resolveKey(ref.key());
    }

    @Override
    public StorageCapabilities capabilities() {
        return capabilities;
    }

    @Override
    public HealthStatus health() {
        String bucket = properties.getBucketName();
        try {
            client.headBucket(HeadBucketRequest.builder().bucket(bucket).build()).join();
            return HealthStatus.up(backendType.id(), HEALTH_CHECK_METHOD, "bucket=" + bucket, capabilities);
        } catch (Exception e) {
            return HealthStatus.down(
                backendType.id(),
                HEALTH_CHECK_METHOD,
                "bucket=" + bucket + " error=" + rootMessage(e),
                capabilities
            );
        }
    }

    @Override
    public boolean bucketExists(String bucketName) {
        try {
            client.headBucket(HeadBucketRequest.builder().bucket(bucketName).build()).join();
            return true;
        } catch (Exception e) {
            if (isNotFound(e)) {
                return false;
            }
            throw new OssException("检查存储桶失败:[" + rootMessage(e) + "]");
        }
    }

    @Override
    public void createBucket(String bucketName) {
        try {
            client.createBucket(CreateBucketRequest.builder().bucket(bucketName).build()).join();
        } catch (Exception e) {
            throw new OssException("创建存储桶失败:[" + rootMessage(e) + "]");
        }
    }

    @Override
    public Optional<String> getBucketPolicy(String bucketName) {
        try {
            GetBucketPolicyResponse response = client
                .getBucketPolicy(GetBucketPolicyRequest.builder().bucket(bucketName).build())
                .join();
            String policy = response != null ? response.policy() : null;
            return StringUtils.isBlank(policy) ? Optional.empty() : Optional.of(policy);
        } catch (Exception e) {
            if (isNotFound(e) || isNoSuchBucketPolicy(e)) {
                return Optional.empty();
            }
            throw new OssException("读取存储桶策略失败:[" + rootMessage(e) + "]");
        }
    }

    @Override
    public void putBucketPolicy(String bucketName, String policyJson) {
        try {
            client.putBucketPolicy(PutBucketPolicyRequest.builder()
                .bucket(bucketName)
                .policy(policyJson)
                .build()).join();
        } catch (Exception e) {
            throw new OssException("写入存储桶策略失败:[" + rootMessage(e) + "]");
        }
    }

    @Override
    public List<String> listKeys(String startAfterKey, int limit) {
        int capped = Math.max(1, Math.min(limit, 1000));
        try {
            ListObjectsV2Request.Builder builder = ListObjectsV2Request.builder()
                .bucket(properties.getBucketName())
                .maxKeys(capped);
            if (StringUtils.isNotEmpty(startAfterKey)) {
                builder.startAfter(startAfterKey);
            }
            ListObjectsV2Response response = client.listObjectsV2(builder.build()).join();
            if (response == null || response.contents() == null) {
                return List.of();
            }
            return response.contents().stream()
                .map(S3Object::key)
                .filter(Objects::nonNull)
                .sorted()
                .toList();
        } catch (Exception e) {
            throw new OssException("列举存储桶对象失败:[" + rootMessage(e) + "]");
        }
    }

    @Override
    public String profileName() {
        return configKey;
    }

    @Override
    public AccessPolicyType accessPolicy() {
        return AccessPolicyType.getByType(properties.getAccessPolicy());
    }

    @Override
    public String generateKey(String suffix) {
        return buildPath(properties.getPrefix(), suffix);
    }

    public static String buildPath(String prefix, String suffix) {
        String uuid = IdUtil.fastSimpleUUID();
        String datePath = DateUtils.datePath();
        String path = StringUtils.isNotEmpty(prefix)
            ? prefix + StringUtils.SLASH + datePath + StringUtils.SLASH + uuid
            : datePath + StringUtils.SLASH + uuid;
        return path + (suffix == null ? "" : suffix);
    }

    @Override
    public String resolveKey(String pathOrUrl) {
        if (pathOrUrl == null) {
            return "";
        }
        return pathOrUrl.replace(getBaseUrl() + StringUtils.SLASH, "");
    }

    public StorageBackendType backendType() {
        return backendType;
    }

    public String getEndpoint() {
        return S3ClientFactory.resolveEndpoint(properties, backendType);
    }

    public String getDomain() {
        return S3ClientFactory.resolveDomain(properties, backendType);
    }

    public String getBaseUrl() {
        return S3ClientFactory.resolveBaseUrl(properties, backendType, pathStyleOverride);
    }

    public String getScheme() {
        return S3ClientFactory.resolveScheme(properties);
    }

    public boolean checkPropertiesSame(OssProperties other) {
        return this.properties.equals(other);
    }

    @Override
    public void close() {
        presigner.close();
        transferManager.close();
        client.close();
    }

    private static void validatePositiveTtl(Duration ttl) {
        if (ttl == null || ttl.isZero() || ttl.isNegative()) {
            throw new IllegalArgumentException("Presigned URL ttl must be positive");
        }
    }

    private static StorageBackendType resolveBackendFromEnvironment(String configKey) {
        String envBackend = System.getenv("SMARTDOCK_STORAGE_BACKEND");
        if (envBackend != null && !envBackend.isBlank()) {
            return StorageBackendType.fromConfigValue(envBackend);
        }
        try {
            return StorageBackendType.fromConfigValue(configKey);
        } catch (IllegalArgumentException ignored) {
            return StorageBackendType.resolveDefault(null, false);
        }
    }

    private static Boolean resolvePathStyleOverrideFromEnvironment() {
        String raw = System.getenv("SMARTDOCK_STORAGE_PATH_STYLE");
        if (raw == null || raw.isBlank()) {
            return null;
        }
        return Boolean.parseBoolean(raw.trim());
    }

    private static Throwable unwrap(Throwable t) {
        Throwable cur = t;
        while (cur instanceof CompletionException && cur.getCause() != null) {
            cur = cur.getCause();
        }
        return cur;
    }

    private static String rootMessage(Throwable t) {
        Throwable cause = unwrap(t);
        return cause.getMessage() != null ? cause.getMessage() : cause.getClass().getSimpleName();
    }

    private static boolean isNotFound(Throwable t) {
        Throwable cause = unwrap(t);
        if (cause instanceof NoSuchKeyException || cause instanceof NoSuchBucketException) {
            return true;
        }
        return cause instanceof S3Exception s3e && s3e.statusCode() == 404;
    }

    private static boolean isNoSuchBucketPolicy(Throwable t) {
        Throwable cause = unwrap(t);
        if (cause instanceof S3Exception s3e && s3e.awsErrorDetails() != null) {
            String code = s3e.awsErrorDetails().errorCode();
            return "NoSuchBucketPolicy".equalsIgnoreCase(code);
        }
        return false;
    }
}
