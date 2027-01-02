package org.dromara.common.oss.profile;

import org.dromara.common.oss.capability.StorageBackendType;
import org.dromara.common.oss.capability.StorageCapabilityRegistry;
import org.dromara.common.oss.exception.OssException;
import org.dromara.common.oss.port.StorageCapabilities;
import org.dromara.common.oss.port.StorageCapability;
import org.dromara.common.oss.port.UnsupportedCapabilityException;

import java.util.ArrayList;
import java.util.Collection;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Fail-fast startup &amp; snapshot validator for named storage profiles, bindings, and migration endpoints
 * (v_sketch §12.1, Exceptions E12, E13, E14 / SMD-51).
 */
public class StorageRegistryValidator {

    private static final Set<StorageCapability> BACKUPS_MANDATORY_CAPABILITIES = EnumSet.of(
        StorageCapability.OBJECT_LOCK,
        StorageCapability.VERSIONING
    );

    private final StorageCapabilityRegistry capabilityRegistry;
    private final CredentialRefResolver credentialRefResolver;

    public StorageRegistryValidator(
        StorageCapabilityRegistry capabilityRegistry,
        CredentialRefResolver credentialRefResolver
    ) {
        this.capabilityRegistry = Objects.requireNonNull(capabilityRegistry, "capabilityRegistry must not be null");
        this.credentialRefResolver = Objects.requireNonNull(credentialRefResolver, "credentialRefResolver must not be null");
    }

    public ValidationSummary validateSnapshot(
        Collection<StorageProfileDefinition> profiles,
        Collection<StorageBindingDefinition> bindings
    ) {
        Objects.requireNonNull(profiles, "profiles must not be null");
        Objects.requireNonNull(bindings, "bindings must not be null");

        Map<String, StorageProfileDefinition> profileMap = new HashMap<>();
        Map<String, StorageCredentials> resolvedCredentials = new HashMap<>();
        List<String> warnings = new ArrayList<>();

        for (StorageProfileDefinition profile : profiles) {
            String key = tenantProfileKey(profile.tenantId(), profile.name());
            if (profileMap.containsKey(key)) {
                throw new OssException(
                    "Duplicate storage profile '" + profile.name() + "' in tenant '" + profile.tenantId() + "' (E12)"
                );
            }
            if (profile.backend() != StorageBackendType.AWS_S3 && profile.endpoint().isBlank()) {
                throw new OssException(
                    "Storage profile '" + profile.name() + "' on backend '" + profile.backend().id()
                        + "' requires an explicit S3 endpoint"
                );
            }

            // E12: verify credentialRef resolves without printing secret values
            StorageCredentials creds = credentialRefResolver.resolve(profile.credentialRef());
            resolvedCredentials.put(key, creds);

            // E13: check requiredCapabilities against static capability matrix
            StorageCapabilities backendCaps = capabilityRegistry.capabilitiesFor(profile.backend());
            Set<StorageCapability> missing = backendCaps.missingFrom(profile.requiredCapabilities());
            if (!missing.isEmpty()) {
                throw new UnsupportedCapabilityException(
                    "profile=" + profile.name() + " (" + profile.backend().id() + ")",
                    missing
                );
            }

            Set<StorageCapability> optionalUnsupported = backendCaps.unsupported();
            if (!optionalUnsupported.isEmpty()) {
                String names = optionalUnsupported.stream()
                    .map(StorageCapability::capabilityName)
                    .sorted()
                    .collect(Collectors.joining(", "));
                warnings.add("Profile '" + profile.name() + "' (" + profile.backend().id()
                    + ") lacks optional capabilities [" + names + "]");
            }
            profileMap.put(key, profile);
        }

        Set<String> seenBindings = new HashSet<>();
        for (StorageBindingDefinition binding : bindings) {
            String bindKey = tenantProfileKey(binding.tenantId(), binding.logicalBucket());
            if (!seenBindings.add(bindKey)) {
                throw new OssException(
                    "Duplicate storage binding '" + binding.logicalBucket()
                        + "' in tenant '" + binding.tenantId() + "' (E14)"
                );
            }

            StorageProfileDefinition primaryProfile = profileMap.get(
                tenantProfileKey(binding.tenantId(), binding.profileName())
            );
            if (primaryProfile == null) {
                throw new OssException(
                    "Storage binding '" + binding.logicalBucket() + "' in tenant '" + binding.tenantId()
                        + "' references unknown profile '" + binding.profileName() + "' (E12)"
                );
            }

            Set<StorageCapability> bindingRequired = EnumSet.copyOf(
                primaryProfile.requiredCapabilities().isEmpty()
                    ? EnumSet.noneOf(StorageCapability.class)
                    : primaryProfile.requiredCapabilities()
            );
            if (StorageBindingDefinition.PURPOSE_BACKUPS.equals(binding.logicalBucket())) {
                bindingRequired.addAll(BACKUPS_MANDATORY_CAPABILITIES);
            }

            assertProfileSatisfiesBinding(primaryProfile, binding, bindingRequired, "primary");

            if (binding.migrationTargetProfileName() != null) {
                StorageProfileDefinition migrationTarget = profileMap.get(
                    tenantProfileKey(binding.tenantId(), binding.migrationTargetProfileName())
                );
                if (migrationTarget == null) {
                    throw new OssException(
                        "Storage binding '" + binding.logicalBucket() + "' in tenant '" + binding.tenantId()
                            + "' references unknown migration target profile '"
                            + binding.migrationTargetProfileName() + "' (E12)"
                    );
                }
                assertProfileSatisfiesBinding(migrationTarget, binding, bindingRequired, "migrationTarget");
            }
        }

        return new ValidationSummary(
            Map.copyOf(profileMap),
            Map.copyOf(resolvedCredentials),
            List.copyOf(warnings)
        );
    }

    private void assertProfileSatisfiesBinding(
        StorageProfileDefinition profile,
        StorageBindingDefinition binding,
        Set<StorageCapability> required,
        String role
    ) {
        StorageCapabilities caps = capabilityRegistry.capabilitiesFor(profile.backend());
        Set<StorageCapability> missing = caps.missingFrom(required);
        if (!missing.isEmpty()) {
            throw new UnsupportedCapabilityException(
                "binding=" + binding.logicalBucket() + ", " + role + "Profile=" + profile.name()
                    + " (" + profile.backend().id() + ")",
                missing
            );
        }
    }

    public static String tenantProfileKey(String tenantId, String name) {
        return tenantId.trim() + ":" + name.trim();
    }

    public record ValidationSummary(
        Map<String, StorageProfileDefinition> profilesByKey,
        Map<String, StorageCredentials> credentialsByKey,
        List<String> warnings
    ) {
    }
}
