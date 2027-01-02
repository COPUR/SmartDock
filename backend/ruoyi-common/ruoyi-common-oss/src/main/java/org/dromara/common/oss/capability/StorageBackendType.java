package org.dromara.common.oss.capability;

import java.util.Locale;

/**
 * First-class selectable S3-compatible object storage backends (v_sketch §2.3 & §3).
 */
public enum StorageBackendType {

    SEAWEEDFS("seaweedfs", true, false),
    RUSTFS("rustfs", true, false),
    GARAGE("garage", true, false),
    CEPH("ceph", true, false),
    SILO("silo", true, true),
    MINIO_ELS("minio-els", true, true),
    MINIO("minio", true, true),
    AWS_S3("aws-s3", false, false);

    private final String id;
    private final boolean defaultPathStyle;
    private final boolean minioCompatible;

    StorageBackendType(String id, boolean defaultPathStyle, boolean minioCompatible) {
        this.id = id;
        this.defaultPathStyle = defaultPathStyle;
        this.minioCompatible = minioCompatible;
    }

    public String id() {
        return id;
    }

    public boolean defaultPathStyle() {
        return defaultPathStyle;
    }

    public boolean isMinioCompatible() {
        return minioCompatible;
    }

    /**
     * Parses {@code SMARTDOCK_STORAGE_BACKEND} fail-closed.
     */
    public static StorageBackendType fromConfigValue(String raw) {
        if (raw == null || raw.isBlank()) {
            throw new IllegalArgumentException("Storage backend must not be blank");
        }
        String normalized = raw.trim().toLowerCase(Locale.ROOT).replace('_', '-');
        for (StorageBackendType type : values()) {
            if (type.id.equals(normalized)) {
                return type;
            }
        }
        throw new IllegalArgumentException("Unsupported storage backend: " + raw);
    }

    /**
     * Resolves backend default: explicit config wins; otherwise existing MinIO installation stays on
     * {@link #MINIO} during transition, and new installations default to {@link #SEAWEEDFS}.
     */
    public static StorageBackendType resolveDefault(String configuredBackend, boolean existingMinioInstallation) {
        if (configuredBackend != null && !configuredBackend.isBlank()) {
            return fromConfigValue(configuredBackend);
        }
        return existingMinioInstallation ? MINIO : SEAWEEDFS;
    }
}
