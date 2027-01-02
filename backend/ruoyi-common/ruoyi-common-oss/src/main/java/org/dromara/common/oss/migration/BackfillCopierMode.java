package org.dromara.common.oss.migration;

import java.util.Locale;

/**
 * Selectable background backfill engine for per-bucket migration (v_sketch §12.2.4, Exception E21 / SMD-52).
 */
public enum BackfillCopierMode {

    INTERNAL("internal"),
    RCLONE("rclone");

    private final String configValue;

    BackfillCopierMode(String configValue) {
        this.configValue = configValue;
    }

    public String configValue() {
        return configValue;
    }

    public static BackfillCopierMode fromConfigValue(String raw) {
        if (raw == null || raw.isBlank()) {
            return INTERNAL;
        }
        String normalized = raw.trim().toLowerCase(Locale.ROOT);
        return switch (normalized) {
            case "internal", "internal-copier", "internal copier" -> INTERNAL;
            case "rclone" -> RCLONE;
            default -> throw new IllegalArgumentException(
                "Unsupported backfill copier mode '" + raw + "' (allowed: internal, rclone)"
            );
        };
    }
}
