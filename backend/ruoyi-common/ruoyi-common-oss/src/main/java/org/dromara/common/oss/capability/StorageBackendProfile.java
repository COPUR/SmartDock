package org.dromara.common.oss.capability;

import org.dromara.common.oss.port.StorageCapabilities;

import java.util.List;
import java.util.Objects;

/**
 * Operational and capability profile for a selectable SmartDock storage backend (SMD-47 / v_draft).
 */
public record StorageBackendProfile(
    StorageBackendType backend,
    StorageCapabilities capabilities,
    String composeProfile,
    int defaultS3Port,
    PublicBucketReadMode publicBucketReadMode,
    OperationalFootprint operationalFootprint,
    List<String> operationalNotes
) {

    /**
     * Strategy for serving attachment reads when {@code sys_oss_config.access_policy} is public.
     */
    public enum PublicBucketReadMode {
        /**
         * Backend supports S3 bucket policy and anonymous GET via nginx {@code /oss/} proxy.
         */
        DIRECT_PUBLIC_URL,

        /**
         * Backend lacks S3 bucket policy / anonymous read (e.g. Garage); degrades public attachment
         * URLs to 120-second presigned GET URLs alongside authenticated backend proxy streaming.
         */
        PRESIGN_GET_DEGRADATION
    }

    /**
     * Expected operational footprint and container test posture.
     */
    public enum OperationalFootprint {
        LIGHTWEIGHT,
        STANDARD,
        HEAVY_SINGLE_NODE_DEMO_ONLY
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
        Objects.requireNonNull(operationalFootprint, "operationalFootprint must not be null");
        operationalNotes = operationalNotes == null ? List.of() : List.copyOf(operationalNotes);
    }
}
