package org.dromara.common.oss.profile;

import java.util.Locale;

/**
 * Tenant-scoped mapping of a logical bucket or business purpose (e.g. {@code attachments}, {@code avatars},
 * {@code backups}) to a named {@link StorageProfileDefinition} and physical S3 bucket (v_sketch §12.1 / SMD-51).
 */
public record StorageBindingDefinition(
    String tenantId,
    String logicalBucket,
    String profileName,
    String physicalBucket,
    String migrationTargetProfileName,
    boolean defaultBinding
) {

    public static final String PURPOSE_ATTACHMENTS = "attachments";
    public static final String PURPOSE_AVATARS = "avatars";
    public static final String PURPOSE_BACKUPS = "backups";

    public StorageBindingDefinition {
        if (tenantId == null || tenantId.isBlank()) {
            throw new IllegalArgumentException("StorageBindingDefinition tenantId must not be blank");
        }
        if (logicalBucket == null || logicalBucket.isBlank()) {
            throw new IllegalArgumentException("StorageBindingDefinition logicalBucket must not be blank");
        }
        if (profileName == null || profileName.isBlank()) {
            throw new IllegalArgumentException("StorageBindingDefinition profileName must not be blank");
        }
        if (physicalBucket == null || physicalBucket.isBlank()) {
            throw new IllegalArgumentException("StorageBindingDefinition physicalBucket must not be blank");
        }
        tenantId = tenantId.trim();
        logicalBucket = logicalBucket.trim().toLowerCase(Locale.ROOT);
        profileName = profileName.trim();
        physicalBucket = physicalBucket.trim();
        migrationTargetProfileName = (migrationTargetProfileName == null || migrationTargetProfileName.isBlank())
            ? null
            : migrationTargetProfileName.trim();
    }

    public static String mapBizSourceToPurpose(String bizSource) {
        if (bizSource != null && "AVATAR".equalsIgnoreCase(bizSource.trim())) {
            return PURPOSE_AVATARS;
        }
        if (bizSource != null && "BACKUP".equalsIgnoreCase(bizSource.trim())) {
            return PURPOSE_BACKUPS;
        }
        return PURPOSE_ATTACHMENTS;
    }

    /**
     * Maps known uppercase SmartDock upload {@code bizSource} constants ({@code AVATAR}, {@code BACKUP},
     * {@code OTHER}, {@code CHAT}, {@code FEEDBACK}, {@code MISSION_ATTACHMENT}, {@code DYNAMIC_FIELD})
     * to a purpose name, returning {@code null} for arbitrary logical bucket names so unbound buckets
     * only fall back when an explicit {@code defaultBinding} exists (v_sketch §12.1 / E14).
     */
    public static String tryMapBizSourceToPurpose(String candidate) {
        if (candidate == null || candidate.isBlank()) {
            return null;
        }
        return switch (candidate.trim().toUpperCase(Locale.ROOT)) {
            case "AVATAR" -> PURPOSE_AVATARS;
            case "BACKUP" -> PURPOSE_BACKUPS;
            case "OTHER", "CHAT", "FEEDBACK", "MISSION_ATTACHMENT", "DYNAMIC_FIELD" -> PURPOSE_ATTACHMENTS;
            default -> null;
        };
    }
}
