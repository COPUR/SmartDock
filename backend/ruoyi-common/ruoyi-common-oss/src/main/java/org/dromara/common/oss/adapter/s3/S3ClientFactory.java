package org.dromara.common.oss.adapter.s3;

import org.dromara.common.core.constant.Constants;
import org.dromara.common.core.utils.StringUtils;
import org.dromara.common.oss.capability.StorageBackendType;
import org.dromara.common.oss.constant.OssConstant;
import org.dromara.common.oss.properties.OssProperties;
import software.amazon.awssdk.auth.credentials.AwsBasicCredentials;
import software.amazon.awssdk.auth.credentials.StaticCredentialsProvider;
import software.amazon.awssdk.http.nio.netty.NettyNioAsyncHttpClient;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.s3.S3AsyncClient;
import software.amazon.awssdk.services.s3.S3Configuration;
import software.amazon.awssdk.services.s3.presigner.S3Presigner;
import software.amazon.awssdk.transfer.s3.S3TransferManager;

import java.net.URI;
import java.time.Duration;
import java.util.Objects;

/**
 * Factory creating AWS SDK v2 S3 clients and resolving vendor-neutral endpoint/URL/path-style parameters.
 * All {@code software.amazon.awssdk} client construction is confined to {@code org.dromara.common.oss.adapter.s3}.
 */
public final class S3ClientFactory {

    private S3ClientFactory() {
    }

    public record S3ClientBundle(
        S3AsyncClient client,
        S3TransferManager transferManager,
        S3Presigner presigner,
        boolean pathStyle
    ) implements AutoCloseable {

        @Override
        public void close() {
            presigner.close();
            transferManager.close();
            client.close();
        }
    }

    public static S3ClientBundle create(
        OssProperties properties,
        StorageBackendType backendType,
        Boolean pathStyleOverride
    ) {
        Objects.requireNonNull(properties, "OssProperties must not be null");
        Objects.requireNonNull(backendType, "StorageBackendType must not be null");

        StaticCredentialsProvider credentialsProvider = StaticCredentialsProvider.create(
            AwsBasicCredentials.create(properties.getAccessKey(), properties.getSecretKey()));

        boolean pathStyle = resolvePathStyle(properties, backendType, pathStyleOverride);
        Region region = resolveRegion(properties);

        S3AsyncClient client = S3AsyncClient.builder()
            .credentialsProvider(credentialsProvider)
            .endpointOverride(URI.create(resolveEndpoint(properties)))
            .region(region)
            .forcePathStyle(pathStyle)
            .httpClient(NettyNioAsyncHttpClient.builder()
                .connectionTimeout(Duration.ofSeconds(60))
                .connectionAcquisitionTimeout(Duration.ofSeconds(30))
                .maxConcurrency(100)
                .maxPendingConnectionAcquires(1000)
                .build())
            .build();

        S3TransferManager transferManager = S3TransferManager.builder()
            .s3Client(client)
            .build();

        S3Configuration serviceConfig = S3Configuration.builder()
            .chunkedEncodingEnabled(false)
            .pathStyleAccessEnabled(pathStyle)
            .build();

        S3Presigner presigner = S3Presigner.builder()
            .region(region)
            .credentialsProvider(credentialsProvider)
            .endpointOverride(URI.create(resolveDomain(properties)))
            .serviceConfiguration(serviceConfig)
            .build();

        return new S3ClientBundle(client, transferManager, presigner, pathStyle);
    }

    public static boolean resolvePathStyle(
        OssProperties properties,
        StorageBackendType backendType,
        Boolean pathStyleOverride
    ) {
        if (pathStyleOverride != null) {
            return pathStyleOverride;
        }
        if (backendType == StorageBackendType.AWS_S3) {
            return false;
        }
        if (StringUtils.containsAny(properties.getEndpoint(), OssConstant.CLOUD_SERVICE)) {
            return false;
        }
        return backendType.defaultPathStyle();
    }

    public static Region resolveRegion(OssProperties properties) {
        String region = properties.getRegion();
        return StringUtils.isNotEmpty(region) ? Region.of(region) : Region.US_EAST_1;
    }

    public static String resolveScheme(OssProperties properties) {
        return OssConstant.IS_HTTPS.equals(properties.getIsHttps()) ? Constants.HTTPS : Constants.HTTP;
    }

    public static String resolveEndpoint(OssProperties properties) {
        String endpoint = properties.getEndpoint();
        if (endpoint != null && (endpoint.startsWith(Constants.HTTPS) || endpoint.startsWith(Constants.HTTP))) {
            return endpoint;
        }
        return resolveScheme(properties) + endpoint;
    }

    public static String resolveDomain(OssProperties properties) {
        String domain = properties.getDomain();
        String endpoint = properties.getEndpoint();
        String header = resolveScheme(properties);

        if (StringUtils.containsAny(endpoint, OssConstant.CLOUD_SERVICE)) {
            return StringUtils.isNotEmpty(domain) ? header + domain : resolveEndpoint(properties);
        }
        if (StringUtils.isNotEmpty(domain)) {
            return (domain.startsWith(Constants.HTTPS) || domain.startsWith(Constants.HTTP))
                ? domain
                : header + domain;
        }
        return resolveEndpoint(properties);
    }

    public static String resolveBaseUrl(OssProperties properties) {
        String domain = properties.getDomain();
        String endpoint = properties.getEndpoint();
        String header = resolveScheme(properties);

        if (StringUtils.containsAny(endpoint, OssConstant.CLOUD_SERVICE)) {
            return header + (StringUtils.isNotEmpty(domain)
                ? domain
                : properties.getBucketName() + "." + endpoint);
        }
        if (StringUtils.isNotEmpty(domain)) {
            String prefix = (domain.startsWith(Constants.HTTPS) || domain.startsWith(Constants.HTTP))
                ? domain
                : header + domain;
            return prefix + StringUtils.SLASH + properties.getBucketName();
        }
        return resolveEndpoint(properties) + StringUtils.SLASH + properties.getBucketName();
    }
}
