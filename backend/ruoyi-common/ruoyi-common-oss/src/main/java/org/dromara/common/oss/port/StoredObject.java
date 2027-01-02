package org.dromara.common.oss.port;

import java.util.Objects;

/**
 * Metadata returned after storing an object through {@link ObjectStoragePort}.
 */
public record StoredObject(
    ObjectRef ref,
    String eTag,
    String url,
    long contentLength,
    String contentType
) {

    public StoredObject {
        Objects.requireNonNull(ref, "StoredObject ref must not be null");
        if (url == null || url.isBlank()) {
            throw new IllegalArgumentException("StoredObject url must not be blank");
        }
    }
}
