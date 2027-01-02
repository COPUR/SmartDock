package org.dromara.common.oss.port;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.Objects;

/**
 * Streaming object read handle returned by {@link ObjectStoragePort#get(ObjectRef)}.
 */
public final class ObjectStream implements AutoCloseable {

    private final ObjectRef ref;
    private final InputStream inputStream;
    private final long contentLength;
    private final String contentType;
    private final String eTag;

    public ObjectStream(ObjectRef ref, InputStream inputStream, long contentLength, String contentType, String eTag) {
        this.ref = Objects.requireNonNull(ref, "ObjectStream ref must not be null");
        this.inputStream = Objects.requireNonNull(inputStream, "ObjectStream inputStream must not be null");
        this.contentLength = contentLength;
        this.contentType = contentType;
        this.eTag = eTag;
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
