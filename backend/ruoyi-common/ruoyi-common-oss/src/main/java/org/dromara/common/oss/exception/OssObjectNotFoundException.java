package org.dromara.common.oss.exception;

/**
 * Explicit not-found subtype of {@link OssException} so read-through migration decorators
 * fall back ONLY on missing objects while propagating access-denied, timeout, or integrity errors (v_sketch §12.2.3).
 */
public final class OssObjectNotFoundException extends OssException {

    private static final long serialVersionUID = 1L;

    public OssObjectNotFoundException(String message) {
        super(message);
    }
}
