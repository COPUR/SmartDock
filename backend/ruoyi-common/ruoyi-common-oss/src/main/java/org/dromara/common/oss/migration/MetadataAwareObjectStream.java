package org.dromara.common.oss.migration;

import org.dromara.common.oss.port.ObjectRef;
import org.dromara.common.oss.port.ObjectStream;

import java.io.InputStream;
import java.util.Map;

/**
 * Extended {@link ObjectStream} carrying optional user metadata for SHA-256 + Content-Type + metadata
 * backfill verification (v_sketch §12.2.4 / SMD-52).
 */
public final class MetadataAwareObjectStream extends ObjectStream {

    public MetadataAwareObjectStream(
        ObjectRef ref,
        InputStream inputStream,
        long contentLength,
        String contentType,
        String eTag,
        Map<String, String> metadata
    ) {
        super(ref, inputStream, contentLength, contentType, eTag, metadata);
    }

    public static Map<String, String> extractMetadata(ObjectStream stream) {
        return stream != null ? stream.metadata() : Map.of();
    }
}
