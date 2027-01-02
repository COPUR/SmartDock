package org.dromara.common.oss.port;

import org.dromara.common.oss.exception.OssException;

import java.io.Serial;
import java.util.Collection;
import java.util.Collections;
import java.util.EnumSet;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Raised when startup, nightly capability verification, or runtime requires a capability unsupported by the backend.
 */
public class UnsupportedCapabilityException extends OssException {

    @Serial
    private static final long serialVersionUID = 1L;

    private final String backend;
    private final Set<StorageCapability> missingCapabilities;

    public UnsupportedCapabilityException(String backend, StorageCapability missingCapability) {
        this(backend, Set.of(missingCapability));
    }

    public UnsupportedCapabilityException(String backend, Collection<StorageCapability> missingCapabilities) {
        super(buildMessage(backend, missingCapabilities));
        this.backend = backend;
        EnumSet<StorageCapability> copy = EnumSet.noneOf(StorageCapability.class);
        if (missingCapabilities != null) {
            copy.addAll(missingCapabilities);
        }
        this.missingCapabilities = Collections.unmodifiableSet(copy);
    }

    public String backend() {
        return backend;
    }

    public Set<StorageCapability> missingCapabilities() {
        return missingCapabilities;
    }

    private static String buildMessage(String backend, Collection<StorageCapability> missing) {
        String names = missing == null ? "" : missing.stream()
            .map(StorageCapability::capabilityName)
            .sorted()
            .collect(Collectors.joining(", "));
        return "Storage backend '" + backend + "' does not support required capabilities: [" + names + "]";
    }
}
