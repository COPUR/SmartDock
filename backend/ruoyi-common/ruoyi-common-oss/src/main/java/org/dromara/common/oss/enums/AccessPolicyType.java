package org.dromara.common.oss.enums;

import lombok.AllArgsConstructor;
import lombok.Getter;

/**
 * Bucket access policy configuration (vendor-neutral domain enum).
 */
@Getter
@AllArgsConstructor
public enum AccessPolicyType {

    PRIVATE("0"),
    PUBLIC("1"),
    CUSTOM("2");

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
