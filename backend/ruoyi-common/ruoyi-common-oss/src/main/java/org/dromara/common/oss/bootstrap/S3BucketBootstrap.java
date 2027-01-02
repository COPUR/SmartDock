package org.dromara.common.oss.bootstrap;

import lombok.extern.slf4j.Slf4j;
import org.dromara.common.oss.port.BucketAdminOperations;
import org.dromara.common.oss.port.StorageCapabilities;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.regex.Pattern;

/**
 * Backend-neutral S3 bucket bootstrapper (create bucket + optional anonymous-read policy)
 * replacing the vendor-specific MinIO {@code mc} CLI client and honoring AWS S3 Block Public Access.
 */
@Slf4j
public class S3BucketBootstrap {

    private static final Pattern VALID_BUCKET_NAME = Pattern.compile("^[a-z0-9][a-z0-9.-]{1,61}[a-z0-9]$");

    private final BucketAdminOperations bucketAdmin;

    public S3BucketBootstrap(BucketAdminOperations bucketAdmin) {
        this.bucketAdmin = Objects.requireNonNull(bucketAdmin, "bucketAdmin must not be null");
    }

    public BootstrapResult provision(
        String bucketName,
        boolean anonymousReadRequested,
        StorageCapabilities capabilities
    ) {
        return provision(bucketName, anonymousReadRequested, capabilities, false);
    }

    /**
     * Ensures the bucket exists via S3 API and optionally applies a read-only anonymous {@code s3:GetObject}
     * bucket policy when supported and not guarded by AWS S3 Block Public Access.
     */
    public BootstrapResult provision(
        String bucketName,
        boolean anonymousReadRequested,
        StorageCapabilities capabilities,
        boolean blockPublicAccessActive
    ) {
        validateBucketName(bucketName);
        Objects.requireNonNull(capabilities, "capabilities must not be null");

        boolean created = false;
        if (!bucketAdmin.bucketExists(bucketName)) {
            bucketAdmin.createBucket(bucketName);
            created = true;
            log.info("Created object storage bucket '{}' via S3 API", bucketName);
        }

        List<String> warnings = new ArrayList<>();
        if (!anonymousReadRequested) {
            return new BootstrapResult(
                bucketName,
                created,
                false,
                BootstrapResult.PolicyStatus.SKIPPED_NOT_REQUESTED,
                warnings
            );
        }

        if (blockPublicAccessActive) {
            String warning = "Skipping anonymous-read bucket policy for bucket '" + bucketName
                + "' because AWS S3 Block Public Access is active by default; "
                + "use CloudFront Origin Access Control or private 120s presigned GET URLs";
            warnings.add(warning);
            log.warn(warning);
            return new BootstrapResult(
                bucketName,
                created,
                false,
                BootstrapResult.PolicyStatus.SKIPPED_BLOCK_PUBLIC_ACCESS,
                warnings
            );
        }

        if (!capabilities.bucketPolicy() || !capabilities.anonymousRead()) {
            String warning = "Skipping anonymous-read bucket policy for bucket '" + bucketName
                + "' because the active backend does not support S3 bucket policies/anonymous read; "
                + "use private presigned GET URLs or authenticated backend proxy streaming";
            warnings.add(warning);
            log.warn(warning);
            return new BootstrapResult(
                bucketName,
                created,
                false,
                BootstrapResult.PolicyStatus.SKIPPED_UNSUPPORTED,
                warnings
            );
        }

        String desiredPolicy = buildAnonymousReadPolicy(bucketName);
        Optional<String> existingPolicy = bucketAdmin.getBucketPolicy(bucketName);
        if (existingPolicy.isPresent() && normalizeJson(existingPolicy.get()).equals(normalizeJson(desiredPolicy))) {
            return new BootstrapResult(
                bucketName,
                created,
                false,
                BootstrapResult.PolicyStatus.ALREADY_APPLIED,
                warnings
            );
        }

        bucketAdmin.putBucketPolicy(bucketName, desiredPolicy);
        log.info("Applied read-only anonymous s3:GetObject policy to bucket '{}'", bucketName);
        return new BootstrapResult(
            bucketName,
            created,
            true,
            BootstrapResult.PolicyStatus.APPLIED,
            warnings
        );
    }

    public static String buildAnonymousReadPolicy(String bucketName) {
        validateBucketName(bucketName);
        return "{\"Version\":\"2012-10-17\",\"Statement\":[{\"Sid\":\"PublicReadGetObject\","
            + "\"Effect\":\"Allow\",\"Principal\":{\"AWS\":[\"*\"]},"
            + "\"Action\":[\"s3:GetObject\"],"
            + "\"Resource\":[\"arn:aws:s3:::" + bucketName + "/*\"]}]}";
    }

    public static void validateBucketName(String bucketName) {
        if (bucketName == null || bucketName.isBlank()) {
            throw new IllegalArgumentException("Bucket name must not be blank");
        }
        if (!VALID_BUCKET_NAME.matcher(bucketName).matches() || bucketName.contains("..")) {
            throw new IllegalArgumentException("Invalid S3 bucket name: " + bucketName);
        }
    }

    private static String normalizeJson(String raw) {
        return raw.replaceAll("\\s+", "");
    }
}
