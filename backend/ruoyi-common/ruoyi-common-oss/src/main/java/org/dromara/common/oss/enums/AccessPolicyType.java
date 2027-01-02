package org.dromara.common.oss.enums;

import lombok.AllArgsConstructor;
import lombok.Getter;

/**
 * Bucket access policy configuration (vendor-neutral domain enum).
 */
@Getter
@AllArgsConstructor
public enum AccessPolicyType {

    /**
     * Private bucket: downloads require presigned URLs or authenticated backend streaming.
     */
    PRIVATE("0"),

    /**
     * Public bucket: anonymous read permitted when supported by the backend.
     */
    PUBLIC("1"),

    /**
     * Custom bucket policy managed out-of-band.
     */
    CUSTOM("2");

    /**
     * Database representation stored in {@code sys_oss_config.access_policy}.
     */
    private final String type;

    public static AccessPolicyType getByType(String type) {
        for (AccessPolicyType value : values()) {
            if (value.getType().equals(type)) {
                return value;
            }
        }
        throw new IllegalArgumentException("'type' not found By " + type);
    }

}
