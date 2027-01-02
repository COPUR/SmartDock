package org.dromara.common.oss.profile;

import lombok.Data;
import org.dromara.common.oss.capability.StorageBackendType;
import org.dromara.common.oss.enums.AccessPolicyType;
import org.dromara.common.oss.port.StorageCapability;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Declarative configuration properties for {@code smartdock.storage.profiles} and {@code smartdock.storage.bindings}
 * (v_sketch §12.1 / SMD-51).
 */
@Data
public class StorageProfileProperties {

    private String defaultTenantId = "000000";

    private Map<String, ProfileEntry> profiles = new LinkedHashMap<>();

    private Map<String, BindingEntry> bindings = new LinkedHashMap<>();

    @Data
    public static class ProfileEntry {
        private String tenantId;
        private String backend = StorageBackendType.SEAWEEDFS.id();
        private String endpoint = "";
        private String credentialRef = "";
        private String region = "us-east-1";
        private Boolean pathStyle;
        private List<String> requiredCapabilities = new ArrayList<>();
        private String publicBaseUrl = "";
        private String accessPolicy = AccessPolicyType.PUBLIC.getType();
        private boolean https = false;
    }

    @Data
    public static class BindingEntry {
        private String tenantId;
        private String profile = "";
        private String bucket = "";
        private String migrationTargetProfile = "";
        private boolean defaultBinding = false;
    }

    public List<StorageProfileDefinition> toProfileDefinitions() {
        List<StorageProfileDefinition> defs = new ArrayList<>();
        for (Map.Entry<String, ProfileEntry> entry : profiles.entrySet()) {
            ProfileEntry p = entry.getValue();
            String tenant = (p.getTenantId() == null || p.getTenantId().isBlank())
                ? defaultTenantId
                : p.getTenantId();
            Set<StorageCapability> req = parseCapabilities(p.getRequiredCapabilities());
            defs.add(new StorageProfileDefinition(
                tenant,
                entry.getKey(),
                StorageBackendType.fromConfigValue(p.getBackend()),
                p.getEndpoint(),
                p.getCredentialRef(),
                p.getRegion(),
                p.getPathStyle(),
                req,
                p.getPublicBaseUrl(),
                AccessPolicyType.getByType(p.getAccessPolicy()),
                p.isHttps()
            ));
        }
        return defs;
    }

    public List<StorageBindingDefinition> toBindingDefinitions() {
        List<StorageBindingDefinition> defs = new ArrayList<>();
        boolean anyExplicitDefault = bindings.values().stream().anyMatch(BindingEntry::isDefaultBinding);
        for (Map.Entry<String, BindingEntry> entry : bindings.entrySet()) {
            BindingEntry b = entry.getValue();
            String tenant = (b.getTenantId() == null || b.getTenantId().isBlank())
                ? defaultTenantId
                : b.getTenantId();
            boolean isDefault = b.isDefaultBinding()
                || (!anyExplicitDefault && StorageBindingDefinition.PURPOSE_ATTACHMENTS.equalsIgnoreCase(entry.getKey()));
            defs.add(new StorageBindingDefinition(
                tenant,
                entry.getKey(),
                b.getProfile(),
                b.getBucket(),
                b.getMigrationTargetProfile(),
                isDefault
            ));
        }
        return defs;
    }

    private static Set<StorageCapability> parseCapabilities(List<String> rawList) {
        if (rawList == null || rawList.isEmpty()) {
            return Set.of();
        }
        EnumSet<StorageCapability> set = EnumSet.noneOf(StorageCapability.class);
        for (String item : rawList) {
            if (item == null || item.isBlank()) {
                continue;
            }
            for (String tok : item.split(",")) {
                if (!tok.isBlank()) {
                    set.add(StorageCapability.fromName(tok));
                }
            }
        }
        return set;
    }
}
