package org.dromara.common.oss.capability;

import lombok.Data;
import org.dromara.common.oss.port.StorageCapability;
import org.springframework.boot.context.properties.ConfigurationProperties;

import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;

/**
 * Twelve-Factor configuration for vendor-neutral object storage selection (v_sketch §2.3).
 */
@Data
@ConfigurationProperties(prefix = "smartdock.storage")
public class StorageProperties {

    /**
     * Configured backend identifier ({@code SMARTDOCK_STORAGE_BACKEND}); defaults to {@code seaweedfs}.
     */
    private String backend = StorageBackendType.SEAWEEDFS.id();

    /**
     * Optional override for S3 path-style addressing ({@code SMARTDOCK_STORAGE_PATH_STYLE}).
     * When null, falls back to the selected backend default ({@code true} except {@code aws-s3}).
     */
    private Boolean pathStyle;

    /**
     * Comma-separated or list form required capabilities ({@code SMARTDOCK_STORAGE_REQUIRED_CAPABILITIES}).
     */
    private List<String> requiredCapabilities = new ArrayList<>();

    /**
     * Controls startup capability reporting and fail-fast validation.
     */
    private boolean startupReportEnabled = true;

    public StorageBackendType resolveBackendType() {
        return StorageBackendType.resolveDefault(backend, false);
    }

    public boolean resolvePathStyle() {
        if (pathStyle != null) {
            return pathStyle;
        }
        return resolveBackendType().defaultPathStyle();
    }

    public Set<StorageCapability> parseRequiredCapabilities() {
        if (requiredCapabilities == null || requiredCapabilities.isEmpty()) {
            return Set.of();
        }
        EnumSet<StorageCapability> parsed = EnumSet.noneOf(StorageCapability.class);
        for (String entry : requiredCapabilities) {
            if (entry == null || entry.isBlank()) {
                continue;
            }
            for (String token : entry.split(",")) {
                if (!token.isBlank()) {
                    parsed.add(StorageCapability.fromName(token));
                }
            }
        }
        return Collections.unmodifiableSet(parsed);
    }
}
