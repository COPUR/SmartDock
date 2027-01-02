package org.dromara.common.oss.migration;

/**
 * Per-bucket temporary migration state machine (v_sketch §12.2 / SMD-52).
 *
 * <p>Forward progression:
 * {@code PREPARING -> DUAL_WRITE -> VERIFYING -> VERIFIED -> CUTOVER -> FINALIZING -> COMPLETED}.
 * Rollback from any active (non-completed) state transitions to {@code ROLLED_BACK}; once
 * {@code COMPLETED} (decorator removed after the observation window), single-setting rollback is
 * rejected per Exception E22.</p>
 */
public enum MigrationState {

    PREPARING(true),
    DUAL_WRITE(true),
    VERIFYING(true),
    VERIFIED(true),
    CUTOVER(true),
    FINALIZING(true),
    COMPLETED(false),
    ROLLED_BACK(true);

    private final boolean decoratorActive;

    MigrationState(boolean decoratorActive) {
        this.decoratorActive = decoratorActive;
    }

    public boolean isDecoratorActive() {
        return decoratorActive;
    }

    public boolean isPostCutoverForward() {
        return this == CUTOVER || this == FINALIZING;
    }
}
