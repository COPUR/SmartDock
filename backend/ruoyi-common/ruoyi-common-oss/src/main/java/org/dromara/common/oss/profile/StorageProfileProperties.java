package org.dromara.common.oss.profile;

import lombok.Data;
import org.dromara.common.oss.capability.StorageBackendType;
import org.dromara.common.oss.enums.AccessPolicyType;
import org.dromara.common.oss.migration.BackfillCopierMode;
import org.dromara.common.oss.migration.BucketMigrationConfig;
import org.dromara.common.oss.migration.MigrationDirection;
import org.dromara.common.oss.migration.SecondaryFailurePolicy;
import org.dromara.common.oss.port.StorageCapability;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Declarative configuration properties for {@code smartdock.storage.profiles} and {@code smartdock.storage.bindings}
 * including optional per-bucket temporary migration settings (v_sketch §12.1 &amp; §12.2 / SMD-51 / SMD-52).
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
        private MigrationEntry migration;
    }

    @Data
    public static class MigrationEntry {
        private String targetProfile = "";
        private String direction = "forward";
        private String secondaryFailurePolicy = "";
        private boolean copyOnRead = false;
        private String backfillCopier = "internal";
        private int observationDays = BucketMigrationConfig.MIN_OBSERVATION_DAYS;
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
            String logicalBucket = entry.getKey();
            BindingEntry b = entry.getValue();
            String tenant = (b.getTenantId() == null || b.getTenantId().isBlank())
                ? defaultTenantId
                : b.getTenantId();
            boolean isDefault = b.isDefaultBinding()
                || (!anyExplicitDefault && StorageBindingDefinition.PURPOSE_ATTACHMENTS.equalsIgnoreCase(logicalBucket));

            BucketMigrationConfig migCfg = toMigrationConfig(tenant, logicalBucket, b);
            String targetProfile = migCfg != null ? migCfg.newProfileName() : b.getMigrationTargetProfile();
            defs.add(new StorageBindingDefinition(
                tenant,
                logicalBucket,
                b.getProfile(),
                b.getBucket(),
                targetProfile,
                isDefault,
                migCfg
            ));
        }
        return defs;
    }

    private static BucketMigrationConfig toMigrationConfig(
        String tenant,
        String logicalBucket,
        BindingEntry binding
    ) {
        MigrationEntry m = binding.getMigration();
        if (m == null) {
            return null;
        }
        String target = (m.getTargetProfile() != null && !m.getTargetProfile().isBlank())
            ? m.getTargetProfile().trim()
            : (binding.getMigrationTargetProfile() != null ? binding.getMigrationTargetProfile().trim() : "");
        if (target.isEmpty()) {
            return null;
        }
        return new BucketMigrationConfig(
            tenant,
            logicalBucket,
            binding.getProfile(),
            target,
            binding.getBucket(),
            MigrationDirection.fromConfigValue(m.getDirection()),
            SecondaryFailurePolicy.fromConfigValue(m.getSecondaryFailurePolicy(), logicalBucket),
            m.isCopyOnRead(),
            BackfillCopierMode.fromConfigValue(m.getBackfillCopier()),
            m.getObservationDays()
        );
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
