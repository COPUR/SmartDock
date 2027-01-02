package org.dromara.common.oss.profile;

import org.dromara.common.oss.exception.OssException;
import org.dromara.common.oss.migration.BucketMigrationPortManager;
import org.dromara.common.oss.migration.MigratingObjectStorage;
import org.dromara.common.oss.port.ObjectStoragePort;

import java.util.List;
import java.util.Locale;
import java.util.Objects;

/**
 * Tenant-scoped bucket and purpose binding resolver supporting per-bucket temporary {@link MigratingObjectStorage}
 * decorators (v_sketch §12.1 &amp; §12.2, Exception E14 / SMD-51 / SMD-52).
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
    private final BucketMigrationPortManager migrationPortManager;

    public StorageBindingRegistry(StorageProfileRegistry profileRegistry) {
        this(profileRegistry, null);
    }

    public StorageBindingRegistry(
        StorageProfileRegistry profileRegistry,
        BucketMigrationPortManager migrationPortManager
    ) {
        this.profileRegistry = Objects.requireNonNull(profileRegistry, "profileRegistry must not be null");
        this.migrationPortManager = migrationPortManager;
    }

    public BucketMigrationPortManager migrationPortManager() {
        return migrationPortManager;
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

    private ResolvedStorageBinding toResolved(StorageBindingDefinition binding) {
        ObjectStoragePort port = (migrationPortManager != null)
            ? migrationPortManager.resolvePortForBinding(binding)
            : profileRegistry.portForProfileAndBucket(
                binding.tenantId(),
                binding.profileName(),
                binding.physicalBucket()
            );

        String activeProfileName = (port instanceof MigratingObjectStorage migrating)
            ? migrating.profileName()
            : (binding.migrationConfig() != null ? port.profileName() : binding.profileName());

        StorageProfileDefinition profile = profileRegistry.findProfile(binding.tenantId(), activeProfileName)
            .or(() -> profileRegistry.findProfile(binding.tenantId(), binding.profileName()))
            .orElseThrow(() -> new OssException(
                "Binding '" + binding.logicalBucket() + "' references missing profile '" + activeProfileName + "'"
            ));
        return new ResolvedStorageBinding(binding, profile, port);
    }

    public record ResolvedStorageBinding(
        StorageBindingDefinition binding,
        StorageProfileDefinition profile,
        ObjectStoragePort port
    ) {
    }
}
