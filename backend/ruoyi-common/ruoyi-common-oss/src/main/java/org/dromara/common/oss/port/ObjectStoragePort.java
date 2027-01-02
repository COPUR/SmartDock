package org.dromara.common.oss.port;

import org.dromara.common.oss.enums.AccessPolicyType;

import java.time.Duration;
import java.util.Map;

/**
 * Hexagonal object storage port isolating domain and application services from S3/vendor SDKs.
 */
public interface ObjectStoragePort {

    StoredObject put(PutObjectCommand cmd);

    ObjectStream get(ObjectRef ref);

    void delete(ObjectRef ref);

    boolean exists(ObjectRef ref);

    PresignedUrl presignGet(ObjectRef ref, Duration ttl);

    PresignedUrl presignPut(ObjectRef ref, Duration ttl, Map<String, String> metadata);

    String publicUrl(ObjectRef ref);

    StorageCapabilities capabilities();

    HealthStatus health();

    /**
     * Profile or legacy {@code configKey} identifying this port instance.
     */
    String profileName();

    /**
     * Configured access policy for URL generation (e.g., private presigned GET vs public URL).
     */
    AccessPolicyType accessPolicy();

    /**
     * Generates a unique object key honoring configured prefix and file suffix.
     */
    String generateKey(String suffix);

    /**
     * Extracts the object key from either a raw key or a legacy full URL containing this port's public base URL.
     */
    String resolveKey(String pathOrUrl);
}
