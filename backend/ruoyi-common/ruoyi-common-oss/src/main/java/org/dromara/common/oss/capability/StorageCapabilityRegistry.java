package org.dromara.common.oss.capability;

import lombok.extern.slf4j.Slf4j;
import org.dromara.common.oss.port.StorageCapabilities;
import org.dromara.common.oss.port.StorageCapability;
import org.dromara.common.oss.port.UnsupportedCapabilityException;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Authoritative capability matrix and backend profile registry for all eight selectable
 * SmartDock storage backends (SMD-45 / SMD-47, v_sketch §3 & v_draft).
 */
@Slf4j
public class StorageCapabilityRegistry {

    private final Map<StorageBackendType, StorageBackendProfile> profiles;
    private final Map<StorageBackendType, StorageCapabilities> matrix;

    public StorageCapabilityRegistry() {
        EnumMap<StorageBackendType, StorageBackendProfile> defs = new EnumMap<>(StorageBackendType.class);

        defs.put(StorageBackendType.SEAWEEDFS, new StorageBackendProfile(
            StorageBackendType.SEAWEEDFS,
            StorageCapabilities.allSupported(),
            "storage-seaweedfs",
            8333,
            StorageBackendProfile.PublicBucketReadMode.DIRECT_PUBLIC_URL,
            StorageBackendProfile.OperationalFootprint.LIGHTWEIGHT,
            List.of("Default self-hosted Apache-2.0 S3 backend with full capability set")
        ));

        defs.put(StorageBackendType.RUSTFS, new StorageBackendProfile(
            StorageBackendType.RUSTFS,
            StorageCapabilities.allSupported(),
            "storage-rustfs",
            9000,
            StorageBackendProfile.PublicBucketReadMode.DIRECT_PUBLIC_URL,
            StorageBackendProfile.OperationalFootprint.LIGHTWEIGHT,
            List.of("Alternative Apache-2.0 S3 backend; presign and multipart verified by contract suite")
        ));

        defs.put(StorageBackendType.GARAGE, new StorageBackendProfile(
            StorageBackendType.GARAGE,
            StorageCapabilities.of(EnumSet.of(
                StorageCapability.PRESIGN_GET,
                StorageCapability.PRESIGN_PUT,
                StorageCapability.MULTIPART
            )),
            "storage-garage",
            3900,
            StorageBackendProfile.PublicBucketReadMode.PRESIGN_GET_DEGRADATION,
            StorageBackendProfile.OperationalFootprint.LIGHTWEIGHT,
            List.of(
                "No Object Lock, versioning, bucket notifications, or S3 bucket policy",
                "Public attachment reads degrade to 120s presigned GET URLs and authenticated backend proxy streaming"
            )
        ));

        defs.put(StorageBackendType.CEPH, new StorageBackendProfile(
            StorageBackendType.CEPH,
            StorageCapabilities.allSupported(),
            "storage-ceph",
            8000,
            StorageBackendProfile.PublicBucketReadMode.DIRECT_PUBLIC_URL,
            StorageBackendProfile.OperationalFootprint.HEAVY_SINGLE_NODE_DEMO_ONLY,
            List.of(
                "Full S3 capability set with heavy operational footprint",
                "Single-node demo container in storage-ceph is reserved for local/CI contract verification; multi-node Ceph RGW recommended for production"
            )
        ));

        defs.put(StorageBackendType.SILO, new StorageBackendProfile(
            StorageBackendType.SILO,
            StorageCapabilities.allSupported(),
            "storage-silo",
            9000,
            StorageBackendProfile.PublicBucketReadMode.DIRECT_PUBLIC_URL,
            StorageBackendProfile.OperationalFootprint.STANDARD,
            List.of("MinIO-compatible fork profile")
        ));

        defs.put(StorageBackendType.MINIO_ELS, new StorageBackendProfile(
            StorageBackendType.MINIO_ELS,
            StorageCapabilities.allSupported(),
            "storage-minio-els",
            9000,
            StorageBackendProfile.PublicBucketReadMode.DIRECT_PUBLIC_URL,
            StorageBackendProfile.OperationalFootprint.STANDARD,
            List.of("Commercial extended-lifecycle MinIO bridge profile")
        ));

        defs.put(StorageBackendType.MINIO, new StorageBackendProfile(
            StorageBackendType.MINIO,
            StorageCapabilities.allSupported(),
            "storage-minio",
            9000,
            StorageBackendProfile.PublicBucketReadMode.DIRECT_PUBLIC_URL,
            StorageBackendProfile.OperationalFootprint.STANDARD,
            List.of("Transition profile preserving existing MinIO deployments")
        ));

        defs.put(StorageBackendType.AWS_S3, new StorageBackendProfile(
            StorageBackendType.AWS_S3,
            StorageCapabilities.allSupported(),
            "storage-aws-s3",
            443,
            StorageBackendProfile.PublicBucketReadMode.DIRECT_PUBLIC_URL,
            StorageBackendProfile.OperationalFootprint.STANDARD,
            List.of("Managed AWS S3 cloud profile with virtual-hosted-style addressing by default")
        ));

        this.profiles = Collections.unmodifiableMap(defs);

        EnumMap<StorageBackendType, StorageCapabilities> capsMap = new EnumMap<>(StorageBackendType.class);
        for (Map.Entry<StorageBackendType, StorageBackendProfile> entry : defs.entrySet()) {
            capsMap.put(entry.getKey(), entry.getValue().capabilities());
        }
        this.matrix = Collections.unmodifiableMap(capsMap);
    }

    public StorageBackendProfile profileFor(StorageBackendType backend) {
        Objects.requireNonNull(backend, "backend must not be null");
        return profiles.get(backend);
    }

    public StorageBackendProfile profileFor(String backendId) {
        return profileFor(StorageBackendType.fromConfigValue(backendId));
    }

    public Map<StorageBackendType, StorageBackendProfile> allProfiles() {
        return profiles;
    }

    public StorageCapabilities capabilitiesFor(StorageBackendType backend) {
        return profileFor(backend).capabilities();
    }

    public StorageCapabilities capabilitiesFor(String backendId) {
        return capabilitiesFor(StorageBackendType.fromConfigValue(backendId));
    }

    public Map<StorageBackendType, StorageCapabilities> allBackends() {
        return matrix;
    }

    /**
     * Reconciles live probe observations against the static matrix. Per v_sketch §9, when a live probe
     * contradicts the static table, a WARN is emitted and the static matrix takes precedence.
     */
    public ProbeReconciliation reconcileWithProbe(
        StorageBackendType backend,
        Map<StorageCapability, Boolean> probeResults
    ) {
        StorageCapabilities staticCaps = capabilitiesFor(backend);
        if (probeResults == null || probeResults.isEmpty()) {
            return new ProbeReconciliation(backend, staticCaps, List.of());
        }
        List<String> warnings = new ArrayList<>();
        for (Map.Entry<StorageCapability, Boolean> entry : probeResults.entrySet()) {
            StorageCapability capability = entry.getKey();
            Boolean observed = entry.getValue();
            if (capability == null || observed == null) {
                continue;
            }
            boolean expected = staticCaps.supports(capability);
            if (expected != observed) {
                String warning = "Storage capability probe contradiction for backend '" + backend.id()
                    + "' capability '" + capability.capabilityName()
                    + "': static=" + expected + ", probe=" + observed
                    + "; keeping static capability matrix";
                warnings.add(warning);
                log.warn(warning);
            }
        }
        return new ProbeReconciliation(backend, staticCaps, Collections.unmodifiableList(warnings));
    }

    /**
     * Validates required capabilities and produces graceful-degradation warnings for optional unsupported ones.
     * Fails fast with {@link UnsupportedCapabilityException} if any required capability is unsupported.
     */
    public CapabilityReport validateRequired(
        StorageBackendType backend,
        Collection<StorageCapability> required
    ) {
        StorageBackendProfile profile = profileFor(backend);
        StorageCapabilities capabilities = profile.capabilities();
        Set<StorageCapability> normalizedRequired = EnumSet.noneOf(StorageCapability.class);
        if (required != null) {
            for (StorageCapability cap : required) {
                if (cap != null) {
                    normalizedRequired.add(cap);
                }
            }
        }
        Set<StorageCapability> missingRequired = capabilities.missingFrom(normalizedRequired);
        if (!missingRequired.isEmpty()) {
            throw new UnsupportedCapabilityException(backend.id(), missingRequired);
        }

        Set<StorageCapability> unsupportedOptional = capabilities.unsupported();
        List<String> warnings = new ArrayList<>();
        if (!unsupportedOptional.isEmpty()) {
            String names = unsupportedOptional.stream()
                .map(StorageCapability::capabilityName)
                .sorted()
                .collect(Collectors.joining(", "));
            String readDegradationSuffix =
                profile.publicBucketReadMode() == StorageBackendProfile.PublicBucketReadMode.PRESIGN_GET_DEGRADATION
                    ? "; public attachment reads degrade to 120s presigned GET URLs and authenticated backend proxy streaming"
                    : "";
            warnings.add("Storage backend '" + backend.id()
                + "' does not support optional capabilities [" + names
                + "]; degrading gracefully without blocking startup" + readDegradationSuffix);
        }
        return new CapabilityReport(
            backend,
            profile,
            capabilities,
            Collections.unmodifiableSet(normalizedRequired),
            unsupportedOptional,
            Collections.unmodifiableList(warnings)
        );
    }

    public record ProbeReconciliation(
        StorageBackendType backend,
        StorageCapabilities effectiveCapabilities,
        List<String> warnings
    ) {
    }

    public record CapabilityReport(
        StorageBackendType backend,
        StorageBackendProfile profile,
        StorageCapabilities capabilities,
        Set<StorageCapability> requiredCapabilities,
        Set<StorageCapability> unsupportedOptionalCapabilities,
        List<String> warnings
    ) {
    }
}
