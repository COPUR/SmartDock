package org.dromara.common.oss.migration;

import org.dromara.common.oss.exception.OssException;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;

/**
 * Repeatable temporary disk spool that drains an upload stream or file once while computing its SHA-256 digest,
 * allowing dual-write and verification to read the exact bytes multiple times without re-consuming the caller's
 * {@link InputStream} (v_sketch §12.2.1 / SMD-52).
 */
public final class RepeatableContentSpool implements AutoCloseable {

    private final Path tempFile;
    private final long byteLength;
    private final String sha256Hex;

    private RepeatableContentSpool(Path tempFile, long byteLength, String sha256Hex) {
        this.tempFile = tempFile;
        this.byteLength = byteLength;
        this.sha256Hex = sha256Hex;
    }

    public static RepeatableContentSpool fromStream(InputStream source) {
        try {
            Path spool = Files.createTempFile("smartdock-oss-mig-", ".spool");
            MessageDigest digest = sha256Digest();
            long total = 0L;
            byte[] buf = new byte[65536];
            try (OutputStream out = Files.newOutputStream(spool)) {
                int read;
                while ((read = source.read(buf)) != -1) {
                    out.write(buf, 0, read);
                    digest.update(buf, 0, read);
                    total += read;
                }
            }
            return new RepeatableContentSpool(spool, total, HexFormat.of().formatHex(digest.digest()));
        } catch (IOException e) {
            throw new OssException("Failed to spool dual-write object content: " + e.getMessage());
        }
    }

    public static RepeatableContentSpool fromFile(Path sourceFile) {
        try (InputStream in = Files.newInputStream(sourceFile)) {
            return fromStream(in);
        } catch (IOException e) {
            throw new OssException("Failed to spool source file for dual-write: " + e.getMessage());
        }
    }

    public InputStream openStream() {
        try {
            return Files.newInputStream(tempFile);
        } catch (IOException e) {
            throw new OssException("Failed to reopen spooled object content: " + e.getMessage());
        }
    }

    public byte[] readAllBytes() {
        try {
            return Files.readAllBytes(tempFile);
        } catch (IOException e) {
            throw new OssException("Failed to read spooled object bytes: " + e.getMessage());
        }
    }

    public Path tempFile() {
        return tempFile;
    }

    public long byteLength() {
        return byteLength;
    }

    public String sha256Hex() {
        return sha256Hex;
    }

    public static String sha256Hex(byte[] bytes) {
        MessageDigest md = sha256Digest();
        return HexFormat.of().formatHex(md.digest(bytes));
    }

    @Override
    public void close() {
        try {
            Files.deleteIfExists(tempFile);
        } catch (IOException ignored) {
            // Best-effort temp spool cleanup
        }
    }

    private static MessageDigest sha256Digest() {
        try {
            return MessageDigest.getInstance("SHA-256");
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 MessageDigest unavailable", e);
        }
    }
}
