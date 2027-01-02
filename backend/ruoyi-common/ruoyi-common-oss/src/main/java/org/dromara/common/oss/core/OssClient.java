package org.dromara.common.oss.core;

import org.dromara.common.core.utils.StringUtils;
import org.dromara.common.core.utils.file.FileUtils;
import org.dromara.common.oss.adapter.s3.S3CompatibleAdapter;
import org.dromara.common.oss.entity.UploadResult;
import org.dromara.common.oss.enums.AccessPolicyType;
import org.dromara.common.oss.exception.OssException;
import org.dromara.common.oss.port.ObjectRef;
import org.dromara.common.oss.port.ObjectStoragePort;
import org.dromara.common.oss.port.ObjectStream;
import org.dromara.common.oss.port.PutObjectCommand;
import org.dromara.common.oss.port.StoredObject;
import org.dromara.common.oss.properties.OssProperties;

import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.Map;
import java.util.Objects;
import java.util.function.Consumer;

/**
 * Backward-compatible facade over {@link ObjectStoragePort}.
 */
public class OssClient {

    private final String configKey;
    private final OssProperties properties;
    private final ObjectStoragePort port;

    public OssClient(String configKey, OssProperties ossProperties) {
        this(configKey, ossProperties, new S3CompatibleAdapter(configKey, ossProperties));
    }

    public OssClient(String configKey, OssProperties ossProperties, ObjectStoragePort port) {
        this.configKey = Objects.requireNonNull(configKey, "configKey must not be null");
        this.properties = Objects.requireNonNull(ossProperties, "ossProperties must not be null");
        this.port = Objects.requireNonNull(port, "port must not be null");
    }

    public ObjectStoragePort asPort() {
        return port;
    }

    public UploadResult upload(Path filePath, String key, String md5Digest, String contentType) {
        try {
            StoredObject stored = port.put(
                PutObjectCommand.fromFile(ObjectRef.of(configKey, key), filePath, contentType, md5Digest)
            );
            return UploadResult.builder()
                .url(stored.url())
                .filename(stored.ref().key())
                .eTag(stored.eTag())
                .build();
        } finally {
            FileUtils.del(filePath);
        }
    }

    public UploadResult upload(InputStream inputStream, String key, Long length, String contentType) {
        long resolvedLength = length != null ? length : 0L;
        StoredObject stored = port.put(
            PutObjectCommand.fromStream(ObjectRef.of(configKey, key), inputStream, resolvedLength, contentType)
        );
        return UploadResult.builder()
            .url(stored.url())
            .filename(stored.ref().key())
            .eTag(stored.eTag())
            .build();
    }

    public Path fileDownload(String path) {
        if (port instanceof S3CompatibleAdapter adapter) {
            return adapter.fileDownload(path);
        }
        Path tempFilePath = FileUtils.createTempFile().toPath();
        try (ObjectStream stream = port.get(ObjectRef.of(configKey, port.resolveKey(path)));
             OutputStream out = Files.newOutputStream(tempFilePath)) {
            stream.writeTo(out);
            return tempFilePath;
        } catch (IOException e) {
            FileUtils.del(tempFilePath);
            throw new OssException("文件下载失败，错误信息:[" + e.getMessage() + "]");
        }
    }

    public void download(String key, OutputStream out, Consumer<Long> consumer) {
        try {
            this.download(key, consumer).writeTo(out);
        } catch (Exception e) {
            throw new OssException("文件下载失败，错误信息:[" + e.getMessage() + "]");
        }
    }

    public WriteOutSubscriber<OutputStream> download(String key, Consumer<Long> contentLengthConsumer) {
        if (port instanceof S3CompatibleAdapter adapter) {
            return adapter.downloadSubscriber(key, contentLengthConsumer);
        }
        ObjectStream stream = port.get(ObjectRef.of(configKey, port.resolveKey(key)));
        if (contentLengthConsumer != null && stream.contentLength() >= 0) {
            contentLengthConsumer.accept(stream.contentLength());
        }
        return out -> {
            try (stream) {
                stream.writeTo(out);
            }
        };
    }

    public void delete(String objectKey) {
        if (objectKey != null && (objectKey.startsWith("http://") || objectKey.startsWith("https://"))) {
            throw new OssException(
                "E9: Deleting by full URL is forbidden; pass canonical objectKey or delete via ObjectStoragePort(ObjectRef)"
            );
        }
        port.delete(ObjectRef.of(configKey, objectKey));
    }

    public String createPresignedGetUrl(String objectKey, Duration expiredTime) {
        return port.presignGet(ObjectRef.of(configKey, objectKey), expiredTime).url();
    }

    public String createPresignedPutUrl(String objectKey, Duration expiredTime, Map<String, String> metadata) {
        return port.presignPut(ObjectRef.of(configKey, objectKey), expiredTime, metadata).url();
    }

    public UploadResult uploadSuffix(byte[] data, String suffix, String contentType) {
        return upload(new ByteArrayInputStream(data), getPath(properties.getPrefix(), suffix), (long) data.length, contentType);
    }

    public UploadResult uploadSuffix(InputStream inputStream, String suffix, Long length, String contentType) {
        return upload(inputStream, getPath(properties.getPrefix(), suffix), length, contentType);
    }

    public UploadResult uploadSuffix(File file, String suffix) {
        return upload(file.toPath(), getPath(properties.getPrefix(), suffix), null, FileUtils.getMimeType(suffix));
    }

    public InputStream getObjectContent(String path) throws IOException {
        return port.get(ObjectRef.of(configKey, port.resolveKey(path))).inputStream();
    }

    public String getEndpoint() {
        if (port instanceof S3CompatibleAdapter adapter) {
            return adapter.getEndpoint();
        }
        return getIsHttps() + properties.getEndpoint();
    }

    public String getDomain() {
        if (port instanceof S3CompatibleAdapter adapter) {
            return adapter.getDomain();
        }
        return StringUtils.isNotEmpty(properties.getDomain())
            ? properties.getDomain()
            : getEndpoint();
    }

    public String getUrl() {
        if (port instanceof S3CompatibleAdapter adapter) {
            return adapter.getBaseUrl();
        }
        String sample = port.publicUrl(ObjectRef.of(configKey, "__probe__"));
        return sample.substring(0, sample.length() - "/__probe__".length());
    }

    public String getPath(String prefix, String suffix) {
        return S3CompatibleAdapter.buildPath(prefix, suffix);
    }

    public String getConfigKey() {
        return configKey;
    }

    public String getIsHttps() {
        if (port instanceof S3CompatibleAdapter adapter) {
            return adapter.getScheme();
        }
        return "Y".equals(properties.getIsHttps()) ? "https://" : "http://";
    }

    public boolean checkPropertiesSame(OssProperties other) {
        return this.properties.equals(other);
    }

    public AccessPolicyType getAccessPolicy() {
        return port.accessPolicy();
    }
}
