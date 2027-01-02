package org.dromara.common.oss.port;

import java.util.Collection;
import java.util.Collections;
import java.util.EnumSet;
import java.util.Objects;
import java.util.Set;

/**
 * Immutable capability vector advertised by an object storage backend or adapter.
 */
public record StorageCapabilities(
    boolean objectLock,
    boolean versioning,
    boolean presignGet,
    boolean presignPut,
    boolean multipart,
    boolean bucketNotifications,
    boolean bucketPolicy,
    boolean anonymousRead
) {

    public static StorageCapabilities allSupported() {
        return new StorageCapabilities(true, true, true, true, true, true, true, true);
    }

    public static StorageCapabilities of(Set<StorageCapability> supported) {
        Objects.requireNonNull(supported, "supported capabilities must not be null");
        return new StorageCapabilities(
            supported.contains(StorageCapability.OBJECT_LOCK),
            supported.contains(StorageCapability.VERSIONING),
            supported.contains(StorageCapability.PRESIGN_GET),
            supported.contains(StorageCapability.PRESIGN_PUT),
            supported.contains(StorageCapability.MULTIPART),
            supported.contains(StorageCapability.BUCKET_NOTIFICATIONS),
            supported.contains(StorageCapability.BUCKET_POLICY),
            supported.contains(StorageCapability.ANONYMOUS_READ)
        );
    }

    public boolean supports(StorageCapability capability) {
        Objects.requireNonNull(capability, "capability must not be null");
        return switch (capability) {
            case OBJECT_LOCK -> objectLock;
            case VERSIONING -> versioning;
            case PRESIGN_GET -> presignGet;
            case PRESIGN_PUT -> presignPut;
            case MULTIPART -> multipart;
            case BUCKET_NOTIFICATIONS -> bucketNotifications;
            case BUCKET_POLICY -> bucketPolicy;
            case ANONYMOUS_READ -> anonymousRead;
        };
    }

    public Set<StorageCapability> supported() {
        EnumSet<StorageCapability> result = EnumSet.noneOf(StorageCapability.class);
        for (StorageCapability capability : StorageCapability.values()) {
            if (supports(capability)) {
                result.add(capability);
            }
        }
        return Collections.unmodifiableSet(result);
    }

    public Set<StorageCapability> unsupported() {
        EnumSet<StorageCapability> result = EnumSet.noneOf(StorageCapability.class);
        for (StorageCapability capability : StorageCapability.values()) {
            if (!supports(capability)) {
                result.add(capability);
            }
        }
        return Collections.unmodifiableSet(result);
    }

    public Set<StorageCapability> missingFrom(Collection<StorageCapability> required) {
        if (required == null || required.isEmpty()) {
            return Set.of();
        }
        EnumSet<StorageCapability> missing = EnumSet.noneOf(StorageCapability.class);
        for (StorageCapability capability : required) {
            if (capability != null && !supports(capability)) {
                missing.add(capability);
            }
        }
        return Collections.unmodifiableSet(missing);
    }
}
