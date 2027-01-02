package org.dromara.common.oss.port;

import java.util.List;

/**
 * Optional keyset-paginated object listing capability for background backfill and reconciliation (v_sketch §12.2.4).
 */
public interface ListableObjectStoragePort {

    /**
     * Lists up to {@code limit} object keys in strictly ascending lexicographical order after {@code startAfterKey}.
     *
     * @param startAfterKey exclusive keyset cursor ({@code null} or empty starts from the beginning)
     * @param limit         positive page size cap
     */
    List<String> listKeys(String startAfterKey, int limit);
}
