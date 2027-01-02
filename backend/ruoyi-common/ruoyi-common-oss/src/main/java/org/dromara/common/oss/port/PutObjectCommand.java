package org.dromara.common.oss.port;

import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;

/**
 * Command payload for writing an object through {@link ObjectStoragePort}.
 */
public final class PutObjectCommand {

    private final ObjectRef ref;
    private final InputStream content;
    private final Path sourceFile;
    private final long contentLength;
    private final String contentType;
    private final String contentMd5;
    private final Map<String, String> metadata;

    private PutObjectCommand(
        ObjectRef ref,
        InputStream content,
        Path sourceFile,
        long contentLength,
        String contentType,
        String contentMd5,
        Map<String, String> metadata
    ) {
        this.ref = Objects.requireNonNull(ref, "PutObjectCommand ref must not be null");
        if (content == null && sourceFile == null) {
            throw new IllegalArgumentException("PutObjectCommand requires either content stream or sourceFile");
        }
        if (contentLength < 0) {
            throw new IllegalArgumentException("PutObjectCommand contentLength must not be negative");
        }
        this.content = content;
        this.sourceFile = sourceFile;
        this.contentLength = contentLength;
        this.contentType = contentType;
        this.contentMd5 = (contentMd5 == null || contentMd5.isBlank()) ? null : contentMd5.trim();
        this.metadata = metadata == null || metadata.isEmpty()
            ? Map.of()
            : Collections.unmodifiableMap(new LinkedHashMap<>(metadata));
    }

    public static PutObjectCommand fromBytes(ObjectRef ref, byte[] bytes, String contentType) {
        return fromBytes(ref, bytes, contentType, Map.of());
    }

    public static PutObjectCommand fromBytes(
        ObjectRef ref,
        byte[] bytes,
        String contentType,
        Map<String, String> metadata
    ) {
        Objects.requireNonNull(bytes, "bytes must not be null");
        return new PutObjectCommand(ref, new ByteArrayInputStream(bytes), null, bytes.length, contentType, null, metadata);
    }

    public static PutObjectCommand fromStream(ObjectRef ref, InputStream stream, long contentLength, String contentType) {
        return fromStream(ref, stream, contentLength, contentType, null, Map.of());
    }

    public static PutObjectCommand fromStream(
        ObjectRef ref,
        InputStream stream,
        long contentLength,
        String contentType,
        String contentMd5,
        Map<String, String> metadata
    ) {
        Objects.requireNonNull(stream, "stream must not be null");
        return new PutObjectCommand(ref, stream, null, contentLength, contentType, contentMd5, metadata);
    }

    public static PutObjectCommand fromFile(ObjectRef ref, Path sourceFile, String contentType, String contentMd5) {
        return fromFile(ref, sourceFile, contentType, contentMd5, Map.of());
    }

    public static PutObjectCommand fromFile(
        ObjectRef ref,
        Path sourceFile,
        String contentType,
        String contentMd5,
        Map<String, String> metadata
    ) {
        Objects.requireNonNull(sourceFile, "sourceFile must not be null");
        long length = 0L;
        if (Files.isRegularFile(sourceFile)) {
            try {
                length = Files.size(sourceFile);
            } catch (Exception ignored) {
                length = 0L;
            }
        }
        return new PutObjectCommand(ref, null, sourceFile, length, contentType, contentMd5, metadata);
    }

    public ObjectRef ref() {
        return ref;
    }

    public InputStream content() {
        return content;
    }

    public Path sourceFile() {
        return sourceFile;
    }

    public long contentLength() {
        return contentLength;
    }

    public String contentType() {
        return contentType;
    }

    public String contentMd5() {
        return contentMd5;
    }

    public Map<String, String> metadata() {
        return metadata;
    }

    public boolean isFileUpload() {
        return sourceFile != null;
    }
}
