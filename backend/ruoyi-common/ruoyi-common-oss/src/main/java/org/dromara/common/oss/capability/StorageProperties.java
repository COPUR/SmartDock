package org.dromara.common.oss.capability;

import lombok.Data;
import org.dromara.common.oss.port.StorageCapability;
import org.dromara.common.oss.profile.StorageBindingDefinition;
import org.dromara.common.oss.profile.StorageProfileDefinition;
import org.dromara.common.oss.profile.StorageProfileProperties;
import org.springframework.boot.context.properties.ConfigurationProperties;

import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Twelve-Factor configuration for vendor-neutral object storage selection and per-bucket profile registry
 * (SMD-45 / SMD-48 / SMD-51).
 */
@Data
@ConfigurationProperties(prefix = "smartdock.storage")
public class StorageProperties {

    private String backend = StorageBackendType.SEAWEEDFS.id();

    private Boolean pathStyle;

    private List<String> requiredCapabilities = new ArrayList<>();

    private boolean startupReportEnabled = true;

    private boolean awsAllowPublicBucketPolicy = false;

    private String defaultTenantId = "000000";

    private Map<String, StorageProfileProperties.ProfileEntry> profiles = new LinkedHashMap<>();

    private Map<String, StorageProfileProperties.BindingEntry> bindings = new LinkedHashMap<>();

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

    public List<StorageProfileDefinition> toProfileDefinitions() {
        StorageProfileProperties helper = new StorageProfileProperties();
        helper.setDefaultTenantId(defaultTenantId);
        helper.setProfiles(profiles);
        helper.setBindings(bindings);
        return helper.toProfileDefinitions();
    }

    public List<StorageBindingDefinition> toBindingDefinitions() {
        StorageProfileProperties helper = new StorageProfileProperties();
        helper.setDefaultTenantId(defaultTenantId);
        helper.setProfiles(profiles);
        helper.setBindings(bindings);
        return helper.toBindingDefinitions();
    }
}
