package org.dromara.common.oss.port;

import java.time.Duration;
import java.time.Instant;
import java.util.Objects;

/**
 * Time-bounded presigned URL returned by {@link ObjectStoragePort}.
 */
public record PresignedUrl(String url, Duration ttl, Instant expiresAt) {

    public PresignedUrl {
        if (url == null || url.isBlank()) {
            throw new IllegalArgumentException("PresignedUrl url must not be blank");
        }
        Objects.requireNonNull(ttl, "PresignedUrl ttl must not be null");
        if (ttl.isZero() || ttl.isNegative()) {
            throw new IllegalArgumentException("PresignedUrl ttl must be positive");
        }
        Objects.requireNonNull(expiresAt, "PresignedUrl expiresAt must not be null");
    }
}
