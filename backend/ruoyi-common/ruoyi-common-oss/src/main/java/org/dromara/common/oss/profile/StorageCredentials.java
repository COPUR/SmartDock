package org.dromara.common.oss.profile;

/**
 * Resolved accessKey / secretKey pair obtained from a {@code credentialRef} without logging or serializing secrets.
 */
public record StorageCredentials(String credentialRef, String accessKey, String secretKey) {

    public StorageCredentials {
        if (credentialRef == null || credentialRef.isBlank()) {
            throw new IllegalArgumentException("credentialRef must not be blank");
        }
        if (accessKey == null || accessKey.isBlank()) {
            throw new IllegalArgumentException("Resolved accessKey must not be blank for ref '" + credentialRef + "'");
        }
        if (secretKey == null || secretKey.isBlank()) {
            throw new IllegalArgumentException("Resolved secretKey must not be blank for ref '" + credentialRef + "'");
        }
    }

    @Override
    public String toString() {
        return "StorageCredentials[ref=" + credentialRef + ", redacted=true]";
    }
}
