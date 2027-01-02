package org.dromara.common.oss.port;

/**
 * Vendor-neutral address of a stored object: profile + key (+ optional versionId).
 */
public record ObjectRef(String profile, String key, String versionId) {

    public ObjectRef {
        if (profile == null || profile.isBlank()) {
            throw new IllegalArgumentException("ObjectRef profile must not be blank");
        }
        if (key == null || key.isBlank()) {
            throw new IllegalArgumentException("ObjectRef key must not be blank");
        }
        profile = profile.trim();
        key = key.trim();
        versionId = (versionId == null || versionId.isBlank()) ? null : versionId.trim();
    }

    public static ObjectRef of(String profile, String key) {
        return new ObjectRef(profile, key, null);
    }

    public static ObjectRef of(String profile, String key, String versionId) {
        return new ObjectRef(profile, key, versionId);
    }
}
