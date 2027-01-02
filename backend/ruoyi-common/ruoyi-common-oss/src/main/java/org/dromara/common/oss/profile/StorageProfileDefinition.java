package org.dromara.common.oss.profile;

import org.dromara.common.oss.capability.StorageBackendType;
import org.dromara.common.oss.enums.AccessPolicyType;
import org.dromara.common.oss.port.StorageCapability;

import java.util.Collections;
import java.util.EnumSet;
import java.util.Objects;
import java.util.Set;

/**
 * Named, tenant-scoped object storage profile definition (v_sketch §12.1 / SMD-51).
 */
public record StorageProfileDefinition(
    String tenantId,
    String name,
    StorageBackendType backend,
    String endpoint,
    String credentialRef,
    String region,
    Boolean pathStyle,
    Set<StorageCapability> requiredCapabilities,
    String publicBaseUrl,
    AccessPolicyType accessPolicy,
    boolean https
) {

    public StorageProfileDefinition {
        if (tenantId == null || tenantId.isBlank()) {
            throw new IllegalArgumentException("StorageProfileDefinition tenantId must not be blank");
        }
        if (name == null || name.isBlank()) {
            throw new IllegalArgumentException("StorageProfileDefinition name must not be blank");
        }
        Objects.requireNonNull(backend, "StorageProfileDefinition backend must not be null");
        if (credentialRef == null || credentialRef.isBlank()) {
            throw new IllegalArgumentException("StorageProfileDefinition credentialRef must not be blank");
        }
        tenantId = tenantId.trim();
        name = name.trim();
        endpoint = endpoint == null ? "" : endpoint.trim();
        credentialRef = credentialRef.trim();
        region = (region == null || region.isBlank()) ? "us-east-1" : region.trim();
        publicBaseUrl = publicBaseUrl == null ? "" : publicBaseUrl.trim();
        accessPolicy = accessPolicy == null ? AccessPolicyType.PUBLIC : accessPolicy;
        if (requiredCapabilities == null || requiredCapabilities.isEmpty()) {
            requiredCapabilities = Set.of();
        } else {
            EnumSet<StorageCapability> copy = EnumSet.noneOf(StorageCapability.class);
            copy.addAll(requiredCapabilities);
            requiredCapabilities = Collections.unmodifiableSet(copy);
        }
    }

    public boolean effectivePathStyle() {
        return pathStyle != null ? pathStyle : backend.defaultPathStyle();
    }
}
