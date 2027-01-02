package org.dromara.common.oss.port;

import java.util.Locale;

/**
 * Capabilities declared per object storage backend in {@code StorageCapabilityRegistry}.
 */
public enum StorageCapability {

    OBJECT_LOCK("objectLock"),
    VERSIONING("versioning"),
    PRESIGN_GET("presignGet"),
    PRESIGN_PUT("presignPut"),
    MULTIPART("multipart"),
    BUCKET_NOTIFICATIONS("bucketNotifications"),
    BUCKET_POLICY("bucketPolicy"),
    ANONYMOUS_READ("anonymousRead");

    private final String capabilityName;

    StorageCapability(String capabilityName) {
        this.capabilityName = capabilityName;
    }

    public String capabilityName() {
        return capabilityName;
    }

    /**
     * Parses camelCase, snake_case, or kebab-case capability identifiers fail-closed.
     */
    public static StorageCapability fromName(String raw) {
        if (raw == null || raw.isBlank()) {
            throw new IllegalArgumentException("Storage capability name must not be blank");
        }
        String normalized = normalize(raw);
        for (StorageCapability capability : values()) {
            if (normalize(capability.capabilityName).equals(normalized)
                || normalize(capability.name()).equals(normalized)) {
                return capability;
            }
        }
        throw new IllegalArgumentException("Unknown storage capability: " + raw);
    }

    private static String normalize(String value) {
        return value.trim()
            .replace("-", "")
            .replace("_", "")
            .toLowerCase(Locale.ROOT);
    }
}
