package org.dromara.common.oss.port;

import java.time.Instant;
import java.util.Objects;

/**
 * Backend-neutral storage health check outcome.
 */
public record HealthStatus(
    Status status,
    String backend,
    String checkMethod,
    String detail,
    Instant checkedAt,
    StorageCapabilities capabilities
) {

    public enum Status {
        UP,
        DEGRADED,
        DOWN
    }

    public HealthStatus {
        Objects.requireNonNull(status, "HealthStatus status must not be null");
        if (backend == null || backend.isBlank()) {
            throw new IllegalArgumentException("HealthStatus backend must not be blank");
        }
        if (checkMethod == null || checkMethod.isBlank()) {
            throw new IllegalArgumentException("HealthStatus checkMethod must not be blank");
        }
        Objects.requireNonNull(checkedAt, "HealthStatus checkedAt must not be null");
        Objects.requireNonNull(capabilities, "HealthStatus capabilities must not be null");
    }

    public boolean isHealthy() {
        return status == Status.UP || status == Status.DEGRADED;
    }

    public static HealthStatus up(String backend, String checkMethod, String detail, StorageCapabilities capabilities) {
        return new HealthStatus(Status.UP, backend, checkMethod, detail, Instant.now(), capabilities);
    }

    public static HealthStatus degraded(String backend, String checkMethod, String detail, StorageCapabilities capabilities) {
        return new HealthStatus(Status.DEGRADED, backend, checkMethod, detail, Instant.now(), capabilities);
    }

    public static HealthStatus down(String backend, String checkMethod, String detail, StorageCapabilities capabilities) {
        return new HealthStatus(Status.DOWN, backend, checkMethod, detail, Instant.now(), capabilities);
    }
}
