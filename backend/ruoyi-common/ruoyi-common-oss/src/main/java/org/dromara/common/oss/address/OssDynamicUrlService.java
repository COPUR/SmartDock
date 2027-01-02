package org.dromara.common.oss.address;

import org.dromara.common.oss.enums.AccessPolicyType;
import org.dromara.common.oss.exception.OssException;
import org.dromara.common.oss.port.ObjectRef;
import org.dromara.common.oss.port.ObjectStoragePort;
import org.dromara.common.oss.profile.StorageBindingDefinition;
import org.dromara.common.oss.profile.StorageBindingRegistry;
import org.dromara.common.oss.profile.StorageProfileRegistry;

import java.time.Duration;
import java.util.List;
import java.util.Objects;
import java.util.function.Function;

/**
 * Resolves canonical {@code (storageProfile, objectKey)} references to the active {@link ObjectStoragePort}
 * (including any active migration decorator bound to that profile) and generates API URLs dynamically at read time
 * (v_sketch §12.3 / SMD-53).
 */
public class OssDynamicUrlService {

    public static final Duration DEFAULT_PRIVATE_PRESIGN_TTL = Duration.ofSeconds(120);

    private final StorageProfileRegistry profileRegistry;
    private final StorageBindingRegistry bindingRegistry;
    private final Function<String, ObjectStoragePort> fallbackPortLookup;

    public OssDynamicUrlService(
        StorageProfileRegistry profileRegistry,
        StorageBindingRegistry bindingRegistry
    ) {
        this(profileRegistry, bindingRegistry, null);
    }

    public OssDynamicUrlService(
        StorageProfileRegistry profileRegistry,
        StorageBindingRegistry bindingRegistry,
        Function<String, ObjectStoragePort> fallbackPortLookup
    ) {
        this.profileRegistry = Objects.requireNonNull(profileRegistry, "profileRegistry must not be null");
        this.bindingRegistry = Objects.requireNonNull(bindingRegistry, "bindingRegistry must not be null");
        this.fallbackPortLookup = fallbackPortLookup;
    }

    /**
     * Resolves the active {@link ObjectStoragePort} for {@code profileName} within {@code tenantId}.
     * When a logical bucket binding references {@code profileName} as either its primary or migration target profile,
     * resolves through {@link StorageBindingRegistry} so active migration decorators transparently intercept requests
     * (v_sketch §12.3 bullet 4).
     */
    public ObjectStoragePort resolvePort(String tenantId, String profileName) {
        if (profileName == null || profileName.isBlank()) {
            throw new OssException("Storage profile name must not be blank");
        }
        String normalizedTenant = (tenantId == null || tenantId.isBlank()) ? "000000" : tenantId.trim();
        String normalizedProfile = profileName.trim();

        List<StorageBindingDefinition> bindings = profileRegistry.bindingsForTenant(normalizedTenant);
        for (StorageBindingDefinition binding : bindings) {
            if (normalizedProfile.equals(binding.profileName())
                || normalizedProfile.equals(binding.migrationTargetProfileName())) {
                return bindingRegistry.resolve(normalizedTenant, binding.logicalBucket()).port();
            }
        }

        if (profileRegistry.findProfile(normalizedTenant, normalizedProfile).isPresent()) {
            return profileRegistry.portForProfile(normalizedTenant, normalizedProfile);
        }

        if (fallbackPortLookup != null) {
            ObjectStoragePort fallback = fallbackPortLookup.apply(normalizedProfile);
            if (fallback != null) {
                return fallback;
            }
        }
        throw new OssException(
            "Unknown storage profile '" + normalizedProfile + "' in tenant '" + normalizedTenant + "'"
        );
    }

    /**
     * Dynamically renders the API response {@code url} for a stored record:
     * <ul>
     *   <li>{@link AddressMigrationState#EXTERNAL}: returns the preserved external {@code legacyUrl} verbatim (E25).</li>
     *   <li>{@link AddressMigrationState#QUARANTINED}: returns empty string or legacy URL without guessing keys.</li>
     *   <li>Canonical {@code (storageProfile, objectKey)}: generates public URL from the active profile for public
     *       buckets, or a 120-second presigned GET URL for private / non-anonymous profiles.</li>
     * </ul>
     */
    public String renderUrl(
        String tenantId,
        String storageProfile,
        String objectKey,
        String legacyService,
        String legacyUrl,
        AddressMigrationState state
    ) {
        if (state == AddressMigrationState.EXTERNAL) {
            return legacyUrl == null ? "" : legacyUrl;
        }
        if (state == AddressMigrationState.QUARANTINED) {
            return legacyUrl == null ? "" : legacyUrl;
        }
        String effectiveProfile = (storageProfile != null && !storageProfile.isBlank())
            ? storageProfile.trim()
            : (legacyService != null && !legacyService.isBlank() ? legacyService.trim() : null);
        if (effectiveProfile == null || objectKey == null || objectKey.isBlank()) {
            return legacyUrl == null ? "" : legacyUrl;
        }

        ObjectStoragePort port = resolvePort(tenantId, effectiveProfile);
        ObjectRef ref = ObjectRef.of(effectiveProfile, objectKey.trim());
        if (port.accessPolicy() == AccessPolicyType.PRIVATE || !port.capabilities().anonymousRead()) {
            return port.presignGet(ref, DEFAULT_PRIVATE_PRESIGN_TTL).url();
        }
        return port.publicUrl(ref);
    }
}
