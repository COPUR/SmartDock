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
 * Authoritative capability matrix, Card D profile registry (MinIO transition, Silo, MinIO ELS, AWS S3),
 * and nightly capability verification engine (SMD-45 / SMD-48).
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
            StorageBackendProfile.VerificationTier.PER_PR_CONTRACT,
            false,
            false,
            List.of("Default self-hosted Apache-2.0 S3 backend")
        ));

        defs.put(StorageBackendType.RUSTFS, new StorageBackendProfile(
            StorageBackendType.RUSTFS,
            StorageCapabilities.allSupported(),
            "storage-rustfs",
            9000,
            StorageBackendProfile.PublicBucketReadMode.DIRECT_PUBLIC_URL,
            StorageBackendProfile.VerificationTier.NIGHTLY_CONTRACT_MATRIX,
            false,
            false,
            List.of("Alternative Apache-2.0 S3 backend verified in nightly contract matrix")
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
            StorageBackendProfile.VerificationTier.NIGHTLY_CONTRACT_MATRIX,
            false,
            false,
            List.of("Lightweight AGPL-3.0 S3 backend without Object Lock, versioning, notifications, or bucket policy")
        ));

        defs.put(StorageBackendType.CEPH, new StorageBackendProfile(
            StorageBackendType.CEPH,
            StorageCapabilities.allSupported(),
            "storage-ceph",
            8000,
            StorageBackendProfile.PublicBucketReadMode.DIRECT_PUBLIC_URL,
            StorageBackendProfile.VerificationTier.NIGHTLY_CONTRACT_MATRIX,
            false,
            false,
            List.of("Enterprise Ceph RGW backend; single-node demo container in nightly matrix")
        ));

        defs.put(StorageBackendType.SILO, new StorageBackendProfile(
            StorageBackendType.SILO,
            StorageCapabilities.allSupported(),
            "storage-silo",
            9000,
            StorageBackendProfile.PublicBucketReadMode.DIRECT_PUBLIC_URL,
            StorageBackendProfile.VerificationTier.NIGHTLY_CONTRACT_MATRIX,
            false,
            false,
            List.of(
                "MinIO fork (pgsty/silo) preserving MinIO S3 semantics",
                "Assumed capability parity verified nightly via verifyNightlyCapabilityProbe"
            )
        ));

        defs.put(StorageBackendType.MINIO_ELS, new StorageBackendProfile(
            StorageBackendType.MINIO_ELS,
            StorageCapabilities.allSupported(),
            "storage-minio-els",
            9000,
            StorageBackendProfile.PublicBucketReadMode.DIRECT_PUBLIC_URL,
            StorageBackendProfile.VerificationTier.NIGHTLY_CONTRACT_MATRIX,
            false,
            false,
            List.of(
                "Extended-lifecycle-support MinIO commercial bridge profile",
                "Assumed capability parity verified nightly via verifyNightlyCapabilityProbe"
            )
        ));

        defs.put(StorageBackendType.MINIO, new StorageBackendProfile(
            StorageBackendType.MINIO,
            StorageCapabilities.allSupported(),
            "storage-minio",
            9000,
            StorageBackendProfile.PublicBucketReadMode.DIRECT_PUBLIC_URL,
            StorageBackendProfile.VerificationTier.NIGHTLY_CONTRACT_MATRIX,
            false,
            false,
            List.of("Transition profile keeping existing pgsty/minio deployments and /oss URLs working")
        ));

        defs.put(StorageBackendType.AWS_S3, new StorageBackendProfile(
            StorageBackendType.AWS_S3,
            StorageCapabilities.allSupported(),
            "storage-aws-s3",
            443,
            StorageBackendProfile.PublicBucketReadMode.CLOUDFRONT_OR_PRESIGN_GET_BPA_CAVEAT,
            StorageBackendProfile.VerificationTier.OFFLINE_CONFIG_AND_MOCK_ONLY,
            true,
            false,
            List.of(
                "Managed AWS S3 cloud profile: virtual-host style by default, path-style optional override",
                "AWS S3 Block Public Access is enabled by default; prefer CloudFront OAC or 120s presigned GET",
                "CI executes offline config validation and loopback mocks only — zero paid AWS S3 traffic"
            )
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
     * Returns all backends scheduled in the nightly live contract matrix (including Silo and MinIO ELS),
     * excluding {@code AWS_S3} which stays offline/mock-only to guarantee zero paid CI traffic.
     */
    public Set<StorageBackendType> nightlyMatrixTargets() {
        EnumSet<StorageBackendType> targets = EnumSet.noneOf(StorageBackendType.class);
        for (StorageBackendProfile profile : profiles.values()) {
            if (profile.verificationTier() == StorageBackendProfile.VerificationTier.NIGHTLY_CONTRACT_MATRIX) {
                targets.add(profile.backend());
            }
        }
        return Collections.unmodifiableSet(targets);
    }

    /**
     * Nightly contract matrix verifier for assumed capability parity (specifically Silo & MinIO ELS per v_sketch E5).
     * Fails closed with {@link UnsupportedCapabilityException} if any expected capability is missing or false.
     */
    public NightlyVerificationResult verifyNightlyCapabilityProbe(
        StorageBackendType backend,
        Map<StorageCapability, Boolean> observedProbe
    ) {
        StorageBackendProfile profile = profileFor(backend);
        Objects.requireNonNull(observedProbe, "observedProbe must not be null");

        Set<StorageCapability> expected = profile.capabilities().supported();
        EnumSet<StorageCapability> failedOrMissing = EnumSet.noneOf(StorageCapability.class);
        for (StorageCapability cap : expected) {
            if (!Boolean.TRUE.equals(observedProbe.get(cap))) {
                failedOrMissing.add(cap);
            }
        }
        if (!failedOrMissing.isEmpty()) {
            throw new UnsupportedCapabilityException(backend.id(), failedOrMissing);
        }
        return new NightlyVerificationResult(backend, expected, true);
    }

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
            warnings.add("Storage backend '" + backend.id()
                + "' does not support optional capabilities [" + names
                + "]; degrading gracefully without blocking startup");
        }
        if (profile.blockPublicAccessByDefault()) {
            warnings.add("Storage backend '" + backend.id()
                + "' enforces Block Public Access by default; public bucket policies are not assumed — "
                + "use CloudFront OAC or private access_policy with 120s presigned GET URLs");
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

    public record NightlyVerificationResult(
        StorageBackendType backend,
        Set<StorageCapability> verifiedCapabilities,
        boolean passed
    ) {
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
