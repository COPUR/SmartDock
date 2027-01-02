package org.dromara.common.oss.port;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;

/**
 * Streaming object read handle returned by {@link ObjectStoragePort#get(ObjectRef)}.
 */
public class ObjectStream implements AutoCloseable {

    private final ObjectRef ref;
    private final InputStream inputStream;
    private final long contentLength;
    private final String contentType;
    private final String eTag;
    private final Map<String, String> metadata;

    public ObjectStream(ObjectRef ref, InputStream inputStream, long contentLength, String contentType, String eTag) {
        this(ref, inputStream, contentLength, contentType, eTag, Map.of());
    }

    public ObjectStream(
        ObjectRef ref,
        InputStream inputStream,
        long contentLength,
        String contentType,
        String eTag,
        Map<String, String> metadata
    ) {
        this.ref = Objects.requireNonNull(ref, "ObjectStream ref must not be null");
        this.inputStream = Objects.requireNonNull(inputStream, "ObjectStream inputStream must not be null");
        this.contentLength = contentLength;
        this.contentType = contentType;
        this.eTag = eTag;
        this.metadata = (metadata == null || metadata.isEmpty())
            ? Map.of()
            : Collections.unmodifiableMap(new LinkedHashMap<>(metadata));
    }

    public ObjectRef ref() {
        return ref;
    }

    public InputStream inputStream() {
        return inputStream;
    }

    public long contentLength() {
        return contentLength;
    }

    public String contentType() {
        return contentType;
    }

    public String eTag() {
        return eTag;
    }

    public Map<String, String> metadata() {
        return metadata;
    }

    public long writeTo(OutputStream out) throws IOException {
        Objects.requireNonNull(out, "OutputStream must not be null");
        return inputStream.transferTo(out);
    }

    public byte[] readAllBytes() throws IOException {
        return inputStream.readAllBytes();
    }

    @Override
    public void close() throws IOException {
        inputStream.close();
    }
}
