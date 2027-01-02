package org.dromara.common.oss.profile;

import lombok.extern.slf4j.Slf4j;
import org.dromara.common.oss.adapter.s3.S3CompatibleAdapter;
import org.dromara.common.oss.capability.StorageBackendType;
import org.dromara.common.oss.capability.StorageCapabilityRegistry;
import org.dromara.common.oss.enums.AccessPolicyType;
import org.dromara.common.oss.exception.OssException;
import org.dromara.common.oss.port.HealthStatus;
import org.dromara.common.oss.port.ObjectStoragePort;
import org.dromara.common.oss.properties.OssProperties;

import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BiFunction;

/**
 * Tenant-scoped registry of named storage profiles with atomic runtime snapshot updates,
 * adapter instance sharing, legacy {@code sys_oss_config} fallback synthesis, and degraded startup
 * health tracking (v_sketch §12.1, Exceptions E12–E15 / SMD-51).
 */
@Slf4j
public class StorageProfileRegistry {

    public static final String LEGACY_MINIO_ALIAS = "minio";

    private final StorageCapabilityRegistry capabilityRegistry;
    private final StorageRegistryValidator validator;
    private final BiFunction<StorageProfileDefinition, OssProperties, ObjectStoragePort> portFactory;
    private final AtomicReference<Snapshot> activeSnapshot = new AtomicReference<>(Snapshot.empty());
    private final AtomicLong revisionCounter = new AtomicLong(0L);
    private final Map<String, HealthStatus> profileHealth = new ConcurrentHashMap<>();

    public StorageProfileRegistry(
        StorageCapabilityRegistry capabilityRegistry,
        CredentialRefResolver credentialRefResolver
    ) {
        this(
            capabilityRegistry,
            credentialRefResolver,
            (profile, ossProps) -> new S3CompatibleAdapter(
                profile.name(),
                ossProps,
                profile.backend(),
                capabilityRegistry,
                profile.effectivePathStyle()
            )
        );
    }

    public StorageProfileRegistry(
        StorageCapabilityRegistry capabilityRegistry,
        CredentialRefResolver credentialRefResolver,
        BiFunction<StorageProfileDefinition, OssProperties, ObjectStoragePort> portFactory
    ) {
        this.capabilityRegistry = Objects.requireNonNull(capabilityRegistry, "capabilityRegistry must not be null");
        this.validator = new StorageRegistryValidator(capabilityRegistry, credentialRefResolver);
        this.portFactory = Objects.requireNonNull(portFactory, "portFactory must not be null");
    }

    /**
     * Atomically validates and applies a new registry snapshot. If validation fails, the active snapshot
     * remains untouched (E12 / E13). Identical snapshots are idempotent and preserve the current revision.
     */
    public synchronized long applySnapshot(
        Collection<StorageProfileDefinition> profiles,
        Collection<StorageBindingDefinition> bindings
    ) {
        StorageRegistryValidator.ValidationSummary summary = validator.validateSnapshot(profiles, bindings);
        List<StorageBindingDefinition> normalizedBindings = List.copyOf(bindings);

        Snapshot current = activeSnapshot.get();
        if (current.revision() > 0
            && current.profiles().equals(summary.profilesByKey())
            && current.bindings().equals(normalizedBindings)) {
            return current.revision();
        }

        Map<String, String> bucketIndex = new HashMap<>();
        Set<String> referencedProfiles = new HashSet<>();
        for (StorageBindingDefinition binding : normalizedBindings) {
            String profileKey = StorageRegistryValidator.tenantProfileKey(binding.tenantId(), binding.profileName());
            referencedProfiles.add(profileKey);
            if (binding.migrationTargetProfileName() != null) {
                referencedProfiles.add(
                    StorageRegistryValidator.tenantProfileKey(binding.tenantId(), binding.migrationTargetProfileName())
                );
            }
            bucketIndex.put(binding.tenantId() + ":" + binding.logicalBucket(), binding.profileName());
        }

        // Reuse existing adapter instances when profile definition + credentials did not change
        Map<String, ObjectStoragePort> nextPorts = new HashMap<>();
        for (Map.Entry<String, StorageProfileDefinition> entry : summary.profilesByKey().entrySet()) {
            String key = entry.getKey();
            StorageProfileDefinition def = entry.getValue();
            StorageCredentials creds = summary.credentialsByKey().get(key);
            if (current.profiles().get(key) != null
                && current.profiles().get(key).equals(def)
                && Objects.equals(current.credentials().get(key), creds)
                && current.ports().containsKey(key)) {
                nextPorts.put(key, current.ports().get(key));
            }
        }

        long nextRev = revisionCounter.incrementAndGet();
        Snapshot next = new Snapshot(
            nextRev,
            summary.profilesByKey(),
            summary.credentialsByKey(),
            normalizedBindings,
            Collections.unmodifiableSet(referencedProfiles),
            Collections.unmodifiableMap(bucketIndex),
            new ConcurrentHashMap<>(nextPorts),
            summary.warnings()
        );
        activeSnapshot.set(next);
        return nextRev;
    }

    /**
     * Synthesizes a default profile and standard bindings ({@code attachments}, {@code avatars}) from an
     * existing {@code sys_oss_config} row when no explicit profile registry is configured (v_sketch §12.1).
     */
    public synchronized long initializeFromLegacyConfig(
        String tenantId,
        String legacyConfigKey,
        OssProperties legacyProperties,
        String configuredGlobalBackend
    ) {
        Objects.requireNonNull(legacyProperties, "legacyProperties must not be null");
        String effectiveTenant = (tenantId == null || tenantId.isBlank()) ? "000000" : tenantId.trim();
        String effectiveKey = (legacyConfigKey == null || legacyConfigKey.isBlank())
            ? LEGACY_MINIO_ALIAS
            : legacyConfigKey.trim();

        StorageBackendType backend = StorageBackendType.resolveDefault(
            configuredGlobalBackend,
            LEGACY_MINIO_ALIAS.equalsIgnoreCase(effectiveKey)
        );
        AccessPolicyType policy = AccessPolicyType.getByType(
            legacyProperties.getAccessPolicy() == null ? "1" : legacyProperties.getAccessPolicy()
        );
        boolean https = "Y".equalsIgnoreCase(legacyProperties.getIsHttps())
            || "1".equals(legacyProperties.getIsHttps());

        StorageProfileDefinition legacyProfile = new StorageProfileDefinition(
            effectiveTenant,
            effectiveKey,
            backend,
            legacyProperties.getEndpoint(),
            CredentialRefResolver.LEGACY_SYS_OSS_PREFIX + effectiveKey,
            legacyProperties.getRegion(),
            backend.defaultPathStyle(),
            Set.of(),
            legacyProperties.getDomain(),
            policy,
            https
        );

        String bucket = (legacyProperties.getBucketName() == null || legacyProperties.getBucketName().isBlank())
            ? "smartdock"
            : legacyProperties.getBucketName().trim();

        List<StorageBindingDefinition> bindings = List.of(
            new StorageBindingDefinition(
                effectiveTenant,
                StorageBindingDefinition.PURPOSE_ATTACHMENTS,
                effectiveKey,
                bucket,
                null,
                true
            ),
            new StorageBindingDefinition(
                effectiveTenant,
                StorageBindingDefinition.PURPOSE_AVATARS,
                effectiveKey,
                bucket,
                null,
                false
            ),
            new StorageBindingDefinition(
                effectiveTenant,
                bucket,
                effectiveKey,
                bucket,
                null,
                false
            )
        );
        return applySnapshot(List.of(legacyProfile), bindings);
    }

    public ObjectStoragePort portForProfile(String tenantId, String profileName) {
        return portForProfileAndBucket(tenantId, profileName, null);
    }

    public ObjectStoragePort portForProfileAndBucket(String tenantId, String profileName, String physicalBucketOverride) {
        Snapshot snap = activeSnapshot.get();
        String key = StorageRegistryValidator.tenantProfileKey(tenantId, profileName);
        StorageProfileDefinition def = snap.profiles().get(key);
        if (def == null) {
            throw new OssException(
                "Unknown storage profile '" + profileName + "' in tenant '" + tenantId + "' (E12)"
            );
        }
        StorageCredentials creds = snap.credentials().get(key);
        String cacheKey = (physicalBucketOverride == null || physicalBucketOverride.isBlank())
            ? key
            : key + "#" + physicalBucketOverride.trim();
        return snap.ports().computeIfAbsent(cacheKey, ignored -> {
            OssProperties ossProps = toOssProperties(def, creds, physicalBucketOverride);
            return portFactory.apply(def, ossProps);
        });
    }

    public Optional<StorageProfileDefinition> findProfile(String tenantId, String profileName) {
        if (tenantId == null || profileName == null) {
            return Optional.empty();
        }
        return Optional.ofNullable(
            activeSnapshot.get().profiles().get(StorageRegistryValidator.tenantProfileKey(tenantId, profileName))
        );
    }

    public List<StorageBindingDefinition> bindingsForTenant(String tenantId) {
        if (tenantId == null || tenantId.isBlank()) {
            return List.of();
        }
        String trimmed = tenantId.trim();
        return activeSnapshot.get().bindings().stream()
            .filter(b -> b.tenantId().equals(trimmed))
            .toList();
    }

    /**
     * Refuses deletion of a profile that is still bound or referenced by stored records (v_sketch §12.1).
     */
    public synchronized long removeProfile(
        String tenantId,
        String profileName,
        Set<String> profilesReferencedByStoredRecords
    ) {
        Snapshot snap = activeSnapshot.get();
        String key = StorageRegistryValidator.tenantProfileKey(tenantId, profileName);
        if (!snap.profiles().containsKey(key)) {
            throw new OssException("Storage profile '" + profileName + "' does not exist in tenant '" + tenantId + "'");
        }
        if (snap.referencedProfileKeys().contains(key)) {
            throw new OssException(
                "Cannot delete storage profile '" + profileName + "' in tenant '" + tenantId
                    + "': profile is actively referenced by a bucket/purpose binding"
            );
        }
        if (profilesReferencedByStoredRecords != null && profilesReferencedByStoredRecords.contains(profileName)) {
            throw new OssException(
                "Cannot delete storage profile '" + profileName + "' in tenant '" + tenantId
                    + "': profile is still referenced by stored sys_oss records"
            );
        }

        List<StorageProfileDefinition> remaining = snap.profiles().entrySet().stream()
            .filter(e -> !e.getKey().equals(key))
            .map(Map.Entry::getValue)
            .toList();
        return applySnapshot(remaining, snap.bindings());
    }

    /**
     * Exception E15: probes every profile's live health without crashing startup if one backend is unreachable.
     * Unreachable profiles report {@link HealthStatus.Status#DEGRADED} while healthy profiles stay {@code UP},
     * and subsequent calls re-probe upon reconnection.
     */
    public Map<String, HealthStatus> probeAllProfiles() {
        Snapshot snap = activeSnapshot.get();
        Map<String, HealthStatus> results = new HashMap<>();
        for (Map.Entry<String, StorageProfileDefinition> entry : snap.profiles().entrySet()) {
            String key = entry.getKey();
            StorageProfileDefinition def = entry.getValue();
            try {
                ObjectStoragePort port = portForProfile(def.tenantId(), def.name());
                HealthStatus raw = port.health();
                HealthStatus effective = raw.status() == HealthStatus.Status.DOWN
                    ? HealthStatus.degraded(
                        def.backend().id(),
                        raw.checkMethod(),
                        "E15 profile '" + def.name() + "' unreachable at probe time (" + raw.detail()
                            + "); static capabilities validated, will re-probe on reconnect",
                        capabilityRegistry.capabilitiesFor(def.backend())
                    )
                    : raw;
                if (effective.status() == HealthStatus.Status.DEGRADED) {
                    log.warn(effective.detail());
                }
                profileHealth.put(key, effective);
                results.put(key, effective);
            } catch (Exception e) {
                HealthStatus degraded = HealthStatus.degraded(
                    def.backend().id(),
                    "s3:HeadBucket",
                    "E15 profile '" + def.name() + "' probe failed (" + e.getMessage() + ")",
                    capabilityRegistry.capabilitiesFor(def.backend())
                );
                log.warn(degraded.detail());
                profileHealth.put(key, degraded);
                results.put(key, degraded);
            }
        }
        return Collections.unmodifiableMap(results);
    }

    public long currentRevision() {
        return activeSnapshot.get().revision();
    }

    public List<String> currentWarnings() {
        return activeSnapshot.get().warnings();
    }

    private static OssProperties toOssProperties(
        StorageProfileDefinition def,
        StorageCredentials creds,
        String physicalBucketOverride
    ) {
        OssProperties props = new OssProperties();
        props.setTenantId(def.tenantId());
        props.setEndpoint(def.endpoint());
        props.setDomain(def.publicBaseUrl());
        props.setRegion(def.region());
        props.setAccessKey(creds.accessKey());
        props.setSecretKey(creds.secretKey());
        props.setBucketName(
            (physicalBucketOverride != null && !physicalBucketOverride.isBlank())
                ? physicalBucketOverride.trim()
                : "smartdock"
        );
        props.setAccessPolicy(def.accessPolicy().getType());
        props.setIsHttps(def.https() ? "Y" : "N");
        return props;
    }

    private record Snapshot(
        long revision,
        Map<String, StorageProfileDefinition> profiles,
        Map<String, StorageCredentials> credentials,
        List<StorageBindingDefinition> bindings,
        Set<String> referencedProfileKeys,
        Map<String, String> bucketIndex,
        Map<String, ObjectStoragePort> ports,
        List<String> warnings
    ) {
        static Snapshot empty() {
            return new Snapshot(0L, Map.of(), Map.of(), List.of(), Set.of(), Map.of(), new ConcurrentHashMap<>(), List.of());
        }
    }
}
