package org.dromara.common.oss.capability;

import org.dromara.common.oss.port.StorageCapabilities;

import java.util.List;
import java.util.Objects;

/**
 * Capability, addressing, Block Public Access, and CI/nightly verification profile for a storage backend (SMD-48).
 */
public record StorageBackendProfile(
    StorageBackendType backend,
    StorageCapabilities capabilities,
    String composeProfile,
    int defaultS3Port,
    PublicBucketReadMode publicBucketReadMode,
    VerificationTier verificationTier,
    boolean blockPublicAccessByDefault,
    boolean ciPaidTrafficAllowed,
    List<String> operationalNotes
) {

    public enum PublicBucketReadMode {
        DIRECT_PUBLIC_URL,
        PRESIGN_GET_DEGRADATION,
        CLOUDFRONT_OR_PRESIGN_GET_BPA_CAVEAT
    }

    public enum VerificationTier {
        PER_PR_CONTRACT,
        NIGHTLY_CONTRACT_MATRIX,
        OFFLINE_CONFIG_AND_MOCK_ONLY
    }

    public StorageBackendProfile {
        Objects.requireNonNull(backend, "backend must not be null");
        Objects.requireNonNull(capabilities, "capabilities must not be null");
        if (composeProfile == null || composeProfile.isBlank()) {
            throw new IllegalArgumentException("composeProfile must not be blank");
        }
        if (defaultS3Port <= 0 || defaultS3Port > 65535) {
            throw new IllegalArgumentException("defaultS3Port must be between 1 and 65535");
        }
        Objects.requireNonNull(publicBucketReadMode, "publicBucketReadMode must not be null");
        Objects.requireNonNull(verificationTier, "verificationTier must not be null");
        if (ciPaidTrafficAllowed) {
            throw new IllegalArgumentException("Paid cloud storage traffic in CI is strictly forbidden");
        }
        operationalNotes = operationalNotes == null ? List.of() : List.copyOf(operationalNotes);
    }
}
