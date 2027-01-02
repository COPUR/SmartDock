package org.dromara.common.oss.capability;

import org.dromara.common.oss.exception.OssException;

import java.util.Locale;

/**
 * Prevents accidental paid test traffic to live AWS S3 endpoints ({@code *.amazonaws.com}) during CI runs (SMD-48).
 */
public final class AwsS3CiTrafficGuard {

    private AwsS3CiTrafficGuard() {
    }

    /**
     * Fails closed if {@code backendType == AWS_S3} and {@code ciMode == true} while the resolved endpoint
     * targets a live {@code amazonaws.com} host rather than an offline loopback mock.
     */
    public static void assertZeroPaidCiTraffic(
        StorageBackendType backendType,
        String resolvedEndpoint,
        boolean ciMode
    ) {
        if (!ciMode || backendType != StorageBackendType.AWS_S3) {
            return;
        }
        String lower = resolvedEndpoint == null ? "" : resolvedEndpoint.trim().toLowerCase(Locale.ROOT);
        if (lower.isEmpty() || lower.contains("amazonaws.com")) {
            throw new OssException(
                "AWS S3 live endpoint '" + resolvedEndpoint
                    + "' is blocked in CI (zero paid test traffic in CI; use offline config validation or a loopback mock)"
            );
        }
    }

    public static boolean isCiEnvironment() {
        return isTruthy(System.getenv("CI")) || isTruthy(System.getenv("GITHUB_ACTIONS"));
    }

    private static boolean isTruthy(String raw) {
        if (raw == null) {
            return false;
        }
        String v = raw.trim().toLowerCase(Locale.ROOT);
        return "true".equals(v) || "1".equals(v) || "yes".equals(v);
    }
}
