package org.dromara.common.oss.adapter.s3;

import org.dromara.common.core.constant.Constants;
import org.dromara.common.core.utils.StringUtils;
import org.dromara.common.oss.capability.AwsS3CiTrafficGuard;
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
 * Factory creating AWS SDK v2 S3 clients and resolving vendor-neutral endpoint, virtual-host/path-style,
 * and AWS S3 regional URLs (SMD-45 / SMD-48).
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
        return create(properties, backendType, pathStyleOverride, AwsS3CiTrafficGuard.isCiEnvironment());
    }

    public static S3ClientBundle create(
        OssProperties properties,
        StorageBackendType backendType,
        Boolean pathStyleOverride,
        boolean ciMode
    ) {
        Objects.requireNonNull(properties, "OssProperties must not be null");
        Objects.requireNonNull(backendType, "StorageBackendType must not be null");

        String endpointUrl = resolveEndpoint(properties, backendType);
        AwsS3CiTrafficGuard.assertZeroPaidCiTraffic(backendType, endpointUrl, ciMode);

        StaticCredentialsProvider credentialsProvider = StaticCredentialsProvider.create(
            AwsBasicCredentials.create(properties.getAccessKey(), properties.getSecretKey()));

        boolean pathStyle = resolvePathStyle(properties, backendType, pathStyleOverride);
        Region region = resolveRegion(properties);

        S3AsyncClient client = S3AsyncClient.builder()
            .credentialsProvider(credentialsProvider)
            .endpointOverride(URI.create(endpointUrl))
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
            .endpointOverride(URI.create(resolveDomain(properties, backendType)))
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
        return resolveEndpoint(properties, StorageBackendType.SEAWEEDFS);
    }

    public static String resolveEndpoint(OssProperties properties, StorageBackendType backendType) {
        String endpoint = properties.getEndpoint();
        if (backendType == StorageBackendType.AWS_S3
            && (StringUtils.isBlank(endpoint) || "s3.amazonaws.com".equalsIgnoreCase(endpoint.trim()))) {
            return Constants.HTTPS + "s3." + resolveRegion(properties).id() + ".amazonaws.com";
        }
        if (endpoint != null && (endpoint.startsWith(Constants.HTTPS) || endpoint.startsWith(Constants.HTTP))) {
            return endpoint;
        }
        return resolveScheme(properties) + endpoint;
    }

    public static String resolveDomain(OssProperties properties) {
        return resolveDomain(properties, StorageBackendType.SEAWEEDFS);
    }

    public static String resolveDomain(OssProperties properties, StorageBackendType backendType) {
        String domain = properties.getDomain();
        String endpoint = properties.getEndpoint();
        String header = backendType == StorageBackendType.AWS_S3 && StringUtils.isBlank(properties.getIsHttps())
            ? Constants.HTTPS
            : resolveScheme(properties);

        if (backendType == StorageBackendType.AWS_S3) {
            if (StringUtils.isNotEmpty(domain)) {
                return (domain.startsWith(Constants.HTTPS) || domain.startsWith(Constants.HTTP))
                    ? domain
                    : header + domain;
            }
            return resolveEndpoint(properties, backendType);
        }

        if (StringUtils.containsAny(endpoint, OssConstant.CLOUD_SERVICE)) {
            return StringUtils.isNotEmpty(domain) ? header + domain : resolveEndpoint(properties, backendType);
        }
        if (StringUtils.isNotEmpty(domain)) {
            return (domain.startsWith(Constants.HTTPS) || domain.startsWith(Constants.HTTP))
                ? domain
                : header + domain;
        }
        return resolveEndpoint(properties, backendType);
    }

    public static String resolveBaseUrl(OssProperties properties) {
        return resolveBaseUrl(properties, StorageBackendType.SEAWEEDFS, null);
    }

    public static String resolveBaseUrl(
        OssProperties properties,
        StorageBackendType backendType,
        Boolean pathStyleOverride
    ) {
        String domain = properties.getDomain();
        String endpoint = properties.getEndpoint();
        String header = resolveScheme(properties);

        if (backendType == StorageBackendType.AWS_S3) {
            boolean pathStyle = resolvePathStyle(properties, backendType, pathStyleOverride);
            if (StringUtils.isNotEmpty(domain)) {
                String domainUrl = (domain.startsWith(Constants.HTTPS) || domain.startsWith(Constants.HTTP))
                    ? domain
                    : Constants.HTTPS + domain;
                return pathStyle ? domainUrl + StringUtils.SLASH + properties.getBucketName() : domainUrl;
            }
            String resolvedEndpoint = resolveEndpoint(properties, backendType);
            if (pathStyle) {
                return resolvedEndpoint + StringUtils.SLASH + properties.getBucketName();
            }
            URI uri = URI.create(resolvedEndpoint);
            return uri.getScheme() + "://" + properties.getBucketName() + "." + uri.getAuthority();
        }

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
        return resolveEndpoint(properties, backendType) + StringUtils.SLASH + properties.getBucketName();
    }
}
