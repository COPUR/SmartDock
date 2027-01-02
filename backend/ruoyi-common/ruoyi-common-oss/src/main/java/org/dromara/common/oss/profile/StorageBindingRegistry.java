package org.dromara.common.oss.profile;

import org.dromara.common.oss.exception.OssException;
import org.dromara.common.oss.port.ObjectStoragePort;

import java.util.List;
import java.util.Locale;
import java.util.Objects;

/**
 * Tenant-scoped bucket and purpose binding resolver (v_sketch §12.1, Exception E14 / SMD-51).
 *
 * <p>Resolution order strictly within {@code tenantId} (never falling back across tenants):</p>
 * <ol>
 *   <li>Tenant-specific explicit logical bucket match</li>
 *   <li>Tenant-specific purpose match ({@code AVATAR -> avatars}, {@code BACKUP -> backups}, else {@code attachments})</li>
 *   <li>Tenant default binding ({@code defaultBinding == true})</li>
 * </ol>
 */
public class StorageBindingRegistry {

    private final StorageProfileRegistry profileRegistry;

    public StorageBindingRegistry(StorageProfileRegistry profileRegistry) {
        this.profileRegistry = Objects.requireNonNull(profileRegistry, "profileRegistry must not be null");
    }

    public ResolvedStorageBinding resolve(String tenantId, String bucketOrPurpose) {
        if (tenantId == null || tenantId.isBlank()) {
            throw new OssException("Storage binding resolution requires a non-blank tenantId (E14)");
        }
        String normalizedTenant = tenantId.trim();
        String requested = (bucketOrPurpose == null || bucketOrPurpose.isBlank())
            ? ""
            : bucketOrPurpose.trim().toLowerCase(Locale.ROOT);

        List<StorageBindingDefinition> tenantBindings = profileRegistry.bindingsForTenant(normalizedTenant);
        if (tenantBindings.isEmpty()) {
            throw new OssException(
                "No storage bindings configured for tenant '" + normalizedTenant
                    + "' (cross-tenant fallback is forbidden, E14)"
            );
        }

        // 1. Exact logical bucket / purpose binding match
        if (!requested.isEmpty()) {
            for (StorageBindingDefinition binding : tenantBindings) {
                if (binding.logicalBucket().equals(requested)) {
                    return toResolved(binding);
                }
            }
        }

        // 2. BizSource -> purpose mapping ONLY for recognized bizSource tokens (e.g. AVATAR -> avatars, OTHER -> attachments)
        if (bucketOrPurpose != null && !bucketOrPurpose.isBlank()) {
            String mappedPurpose = StorageBindingDefinition.tryMapBizSourceToPurpose(bucketOrPurpose);
            if (mappedPurpose != null && !mappedPurpose.equals(requested)) {
                for (StorageBindingDefinition binding : tenantBindings) {
                    if (binding.logicalBucket().equals(mappedPurpose)) {
                        return toResolved(binding);
                    }
                }
            }
        }

        // 3. Tenant default binding
        for (StorageBindingDefinition binding : tenantBindings) {
            if (binding.defaultBinding()) {
                return toResolved(binding);
            }
        }

        throw new OssException(
            "No matching storage binding or default binding for '" + bucketOrPurpose
                + "' in tenant '" + normalizedTenant + "' (cross-tenant fallback is forbidden, E14)"
        );
    }

    public ResolvedStorageBinding resolveForBizSource(String tenantId, String bizSource) {
        String purpose = StorageBindingDefinition.mapBizSourceToPurpose(bizSource);
        return resolve(tenantId, purpose);
    }

    /**
     * Resolves a canonical {@code storage_profile} name (or migration target profile name) within {@code tenantId}
     * to its bound {@link ObjectStoragePort} (or standalone profile port if not bound to a logical bucket),
     * enforcing tenant isolation (v_sketch §12.3 / SMD-53).
     */
    public ObjectStoragePort resolvePortForProfileName(String tenantId, String profileName) {
        if (tenantId == null || tenantId.isBlank() || profileName == null || profileName.isBlank()) {
            throw new OssException("resolvePortForProfileName requires non-blank tenantId and profileName");
        }
        String normalizedTenant = tenantId.trim();
        String normalizedProfile = profileName.trim();
        for (StorageBindingDefinition binding : profileRegistry.bindingsForTenant(normalizedTenant)) {
            if (normalizedProfile.equals(binding.profileName())
                || normalizedProfile.equals(binding.migrationTargetProfileName())) {
                return toResolved(binding).port();
            }
        }
        return profileRegistry.portForProfile(normalizedTenant, normalizedProfile);
    }

    private ResolvedStorageBinding toResolved(StorageBindingDefinition binding) {
        StorageProfileDefinition profile = profileRegistry.findProfile(binding.tenantId(), binding.profileName())
            .orElseThrow(() -> new OssException(
                "Binding '" + binding.logicalBucket() + "' references missing profile '" + binding.profileName() + "'"
            ));
        ObjectStoragePort port = profileRegistry.portForProfileAndBucket(
            binding.tenantId(),
            binding.profileName(),
            binding.physicalBucket()
        );
        return new ResolvedStorageBinding(binding, profile, port);
    }

    public record ResolvedStorageBinding(
        StorageBindingDefinition binding,
        StorageProfileDefinition profile,
        ObjectStoragePort port
    ) {
    }
}
