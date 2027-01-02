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

    String profileName();

    AccessPolicyType accessPolicy();

    String generateKey(String suffix);

    String resolveKey(String pathOrUrl);
}
