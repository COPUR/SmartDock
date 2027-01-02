package org.dromara.common.oss.profile;

import org.dromara.common.oss.enums.AccessPolicyType;
import org.dromara.common.oss.exception.OssException;
import org.dromara.common.oss.port.ObjectRef;
import org.dromara.common.oss.port.ObjectStream;

import java.io.IOException;
import java.util.Objects;
import java.util.function.BiPredicate;

/**
 * Routes public {@code /oss/<logical-bucket>/<key>} (and legacy {@code /oss/smartdock/<key>}) reads to the
 * tenant's bound {@link StorageProfileDefinition} while enforcing {@code AccessPolicyType.PUBLIC} and
 * review-visibility checks (v_sketch §12.1 / SMD-51).
 */
public class PublicOssReadRouter {

    private final StorageBindingRegistry bindingRegistry;
    private final BiPredicate<String, String> visibilityGate;

    public PublicOssReadRouter(StorageBindingRegistry bindingRegistry) {
        this(bindingRegistry, (logicalBucket, objectKey) -> true);
    }

    public PublicOssReadRouter(
        StorageBindingRegistry bindingRegistry,
        BiPredicate<String, String> visibilityGate
    ) {
        this.bindingRegistry = Objects.requireNonNull(bindingRegistry, "bindingRegistry must not be null");
        this.visibilityGate = Objects.requireNonNull(visibilityGate, "visibilityGate must not be null");
    }

    public RoutedOssObject routePublicRead(String tenantId, String ossRequestPath) {
        ParsedOssPath parsed = parseOssPath(ossRequestPath);
        if (!visibilityGate.test(parsed.logicalBucket(), parsed.objectKey())) {
            throw new OssException("Object '" + parsed.objectKey() + "' is blocked by file review / guard policy");
        }

        StorageBindingRegistry.ResolvedStorageBinding resolved =
            bindingRegistry.resolve(tenantId, parsed.logicalBucket());

        if (resolved.profile().accessPolicy() == AccessPolicyType.PRIVATE
            || !resolved.port().capabilities().anonymousRead()) {
            throw new OssException(
                "Anonymous /oss/ read is not allowed for private or non-anonymous profile '"
                    + resolved.profile().name() + "'"
            );
        }

        ObjectRef ref = ObjectRef.of(resolved.profile().name(), parsed.objectKey());
        ObjectStream stream = resolved.port().get(ref);
        return new RoutedOssObject(
            resolved.profile().name(),
            resolved.binding().logicalBucket(),
            resolved.binding().physicalBucket(),
            parsed.objectKey(),
            stream
        );
    }

    public static ParsedOssPath parseOssPath(String rawPath) {
        if (rawPath == null || rawPath.isBlank()) {
            throw new IllegalArgumentException("OSS request path must not be blank");
        }
        String normalized = rawPath.trim();
        if (normalized.startsWith("/oss/")) {
            normalized = normalized.substring("/oss/".length());
        } else if (normalized.startsWith("oss/")) {
            normalized = normalized.substring("oss/".length());
        } else if (normalized.startsWith("/")) {
            normalized = normalized.substring(1);
        }
        if (normalized.contains("..")) {
            throw new IllegalArgumentException("Path traversal '..' is forbidden in /oss/ path");
        }
        int slash = normalized.indexOf('/');
        if (slash <= 0 || slash == normalized.length() - 1) {
            throw new IllegalArgumentException(
                "Expected '/oss/<logical-bucket>/<object-key>' path, got: " + rawPath
            );
        }
        String bucket = normalized.substring(0, slash).trim();
        String key = normalized.substring(slash + 1).trim();
        if (bucket.isEmpty() || key.isEmpty()) {
            throw new IllegalArgumentException("Bucket and object key must both be non-empty in /oss/ path");
        }
        return new ParsedOssPath(bucket, key);
    }

    public record ParsedOssPath(String logicalBucket, String objectKey) {
    }

    public record RoutedOssObject(
        String profileName,
        String logicalBucket,
        String physicalBucket,
        String objectKey,
        ObjectStream stream
    ) implements AutoCloseable {

        @Override
        public void close() throws IOException {
            stream.close();
        }
    }
}
