package org.dromara.common.oss.bootstrap;

import java.util.List;
import java.util.Objects;

/**
 * Result of backend-neutral bucket provisioning through {@link S3BucketBootstrap}.
 */
public record BootstrapResult(
    String bucketName,
    boolean bucketCreated,
    boolean anonymousReadPolicyApplied,
    PolicyStatus policyStatus,
    List<String> warnings
) {

    public enum PolicyStatus {
        APPLIED,
        ALREADY_APPLIED,
        SKIPPED_UNSUPPORTED,
        SKIPPED_BLOCK_PUBLIC_ACCESS,
        SKIPPED_NOT_REQUESTED
    }

    public BootstrapResult {
        if (bucketName == null || bucketName.isBlank()) {
            throw new IllegalArgumentException("BootstrapResult bucketName must not be blank");
        }
        Objects.requireNonNull(policyStatus, "BootstrapResult policyStatus must not be null");
        warnings = warnings == null ? List.of() : List.copyOf(warnings);
    }
}
