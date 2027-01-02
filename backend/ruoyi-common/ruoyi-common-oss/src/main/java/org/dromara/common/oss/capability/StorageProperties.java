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
 * Twelve-Factor configuration for vendor-neutral object storage selection (SMD-45 / SMD-48).
 */
@Data
@ConfigurationProperties(prefix = "smartdock.storage")
public class StorageProperties {

    private String backend = StorageBackendType.SEAWEEDFS.id();

    private Boolean pathStyle;

    private List<String> requiredCapabilities = new ArrayList<>();

    private boolean startupReportEnabled = true;

    /**
     * Explicit opt-in required before attempting anonymous {@code PutBucketPolicy} on AWS S3,
     * where Block Public Access is enabled by default.
     */
    private boolean awsAllowPublicBucketPolicy = false;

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
