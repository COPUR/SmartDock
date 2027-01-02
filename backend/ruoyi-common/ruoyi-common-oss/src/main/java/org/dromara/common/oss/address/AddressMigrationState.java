package org.dromara.common.oss.address;

/**
 * Classification state of a {@code sys_oss} record during and after expand/migrate/contract
 * address normalization (v_sketch §12.3, Exceptions E23–E26 / SMD-53).
 */
public enum AddressMigrationState {

    /**
     * Legacy row not yet processed by the one-time address normalizer ({@code object_key IS NULL}).
     */
    PENDING,

    /**
     * Managed SmartDock storage object canonically addressed by {@code storage_profile + object_key}.
     */
    MIGRATED,

    /**
     * External third-party URL outside SmartDock storage; preserved verbatim (Exception E25).
     */
    EXTERNAL,

    /**
     * Unrecognized, ambiguous, or {@code file_name}-conflicting record held in quarantine with
     * original columns untouched; deletion and contract phase are blocked until resolved (Exceptions E23, E24).
     */
    QUARANTINED
}
