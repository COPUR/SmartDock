package org.dromara.common.oss.migration;

import java.util.Locale;

/**
 * Single runtime setting controlling per-bucket migration direction (v_sketch §12.2 / SMD-52):
 * {@code smartdock.storage.bindings.<logical-bucket>.migration.direction = forward | rollback}.
 */
public enum MigrationDirection {

    FORWARD("forward"),
    ROLLBACK("rollback");

    private final String configValue;

    MigrationDirection(String configValue) {
        this.configValue = configValue;
    }

    public String configValue() {
        return configValue;
    }

    public static MigrationDirection fromConfigValue(String raw) {
        if (raw == null || raw.isBlank()) {
            return FORWARD;
        }
        String normalized = raw.trim().toLowerCase(Locale.ROOT);
        return switch (normalized) {
            case "forward" -> FORWARD;
            case "rollback" -> ROLLBACK;
            default -> throw new IllegalArgumentException(
                "Unsupported migration direction '" + raw + "' (allowed: forward, rollback)"
            );
        };
    }
}
