package org.dromara.common.oss.migration;

import java.util.Locale;

/**
 * Policy governing secondary-side write/delete errors during dual-write (v_sketch §12.2.2, Exception E16 / SMD-52).
 */
public enum SecondaryFailurePolicy {

    /**
     * Default for standard buckets: primary success returns success to the caller while secondary failure
     * is persisted to the repair journal with exponential backoff; pending repairs block cutover.
     */
    ASYNC_REPAIR("async-repair"),

    /**
     * Default for {@code backups}: secondary failure raises an error to the caller and marks the operation
     * {@code INCOMPLETE} in the journal for idempotent reconciliation.
     */
    STRICT("strict");

    private final String configValue;

    SecondaryFailurePolicy(String configValue) {
        this.configValue = configValue;
    }

    public String configValue() {
        return configValue;
    }

    public static SecondaryFailurePolicy fromConfigValue(String raw, String logicalBucket) {
        if (raw == null || raw.isBlank()) {
            return "backups".equalsIgnoreCase(logicalBucket) ? STRICT : ASYNC_REPAIR;
        }
        String normalized = raw.trim().toLowerCase(Locale.ROOT);
        return switch (normalized) {
            case "async-repair", "async_repair" -> ASYNC_REPAIR;
            case "strict" -> STRICT;
            default -> throw new IllegalArgumentException(
                "Unsupported secondaryFailurePolicy '" + raw + "' (allowed: async-repair, strict)"
            );
        };
    }
}
