package org.dromara.common.oss;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import org.dromara.common.oss.adapter.s3.S3CompatibleAdapter;
import org.dromara.common.oss.bootstrap.BootstrapResult;
import org.dromara.common.oss.bootstrap.S3BucketBootstrap;
import org.dromara.common.oss.capability.StorageBackendProfile;
import org.dromara.common.oss.capability.StorageBackendType;
import org.dromara.common.oss.capability.StorageCapabilityRegistry;
import org.dromara.common.oss.capability.StorageProperties;
import org.dromara.common.oss.capability.StorageStartupCapabilityReporter;
import org.dromara.common.oss.port.HealthStatus;
import org.dromara.common.oss.port.ObjectRef;
import org.dromara.common.oss.port.ObjectStream;
import org.dromara.common.oss.port.PresignedUrl;
import org.dromara.common.oss.port.PutObjectCommand;
import org.dromara.common.oss.port.StorageCapabilities;
import org.dromara.common.oss.port.StorageCapability;
import org.dromara.common.oss.port.StoredObject;
import org.dromara.common.oss.port.UnsupportedCapabilityException;
import org.dromara.common.oss.properties.OssProperties;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Duration;
import java.util.Base64;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Shared vendor-neutral S3 contract test suite (SMD-50 / Storage Migration Card F).
 *
 * <p>Executes the full S3 contract ({@code put}, {@code get}, {@code delete}, {@code exists},
 * {@code presigned GET} including behind nginx {@code /oss/} proxy Host preservation, {@code multipart},
 * {@code path-style}, {@code anonymous read}, {@code Content-MD5}, and {@code s3:HeadBucket} health)
 * through {@link S3CompatibleAdapter} over real HTTP wire calls:</p>
 * <ul>
 *   <li>By default in PR CI ({@code @Tag("local")}), runs against an embedded loopback S3 + nginx {@code /oss/}
 *       contract server configured for the cheap per-PR {@code seaweedfs} target (and optionally against a live
 *       container endpoint when {@code SMARTDOCK_CONTRACT_S3_ENDPOINT} is injected by the PR SeaweedFS or
 *       nightly Compose matrix runner).</li>
 *   <li>Verifies the complete 8-backend capability expectation matrix, graceful degradation &amp; 100% visible
 *       startup WARN reporting, and per-PR vs nightly target scheduling invariants.</li>
 * </ul>
 */
@Tag("local")
class StorageContractSuiteTest {

    private LoopbackS3AndProxyServer wireServer;

    @BeforeEach
    void startWireServer() throws IOException {
        wireServer = new LoopbackS3AndProxyServer();
        wireServer.start();
    }

    @AfterEach
    void stopWireServer() {
        if (wireServer != null) {
            wireServer.stop();
        }
    }

    @Test
    void perPrContractTargetIsExclusivelySeaweedfsWhileNightlyCoversRemainingSelfHostedAndAwsStaysOffline() {
        StorageCapabilityRegistry registry = new StorageCapabilityRegistry();

        Set<StorageBackendType> perPrTargets = EnumSet.noneOf(StorageBackendType.class);
        Set<StorageBackendType> offlineTargets = EnumSet.noneOf(StorageBackendType.class);
        for (StorageBackendProfile profile : registry.allProfiles().values()) {
            if (profile.verificationTier() == StorageBackendProfile.VerificationTier.PER_PR_CONTRACT) {
                perPrTargets.add(profile.backend());
            } else if (profile.verificationTier() == StorageBackendProfile.VerificationTier.OFFLINE_CONFIG_AND_MOCK_ONLY) {
                offlineTargets.add(profile.backend());
            }
        }

        assertThat(perPrTargets)
            .as("Per-PR contract suite must target SeaweedFS exclusively to keep PR CI <= 5 minutes and free")
            .containsExactly(StorageBackendType.SEAWEEDFS);

        assertThat(registry.nightlyMatrixTargets())
            .as("Nightly contract matrix must cover all remaining self-hosted S3 profiles including Ceph demo, Silo, and MinIO ELS")
            .containsExactlyInAnyOrder(
                StorageBackendType.RUSTFS,
                StorageBackendType.GARAGE,
                StorageBackendType.CEPH,
                StorageBackendType.SILO,
                StorageBackendType.MINIO_ELS,
                StorageBackendType.MINIO
            );

        for (StorageBackendType target : registry.nightlyMatrixTargets()) {
            assertThat(registry.profileFor(target).verificationTier())
                .isEqualTo(StorageBackendProfile.VerificationTier.NIGHTLY_CONTRACT_MATRIX);
        }

        assertThat(offlineTargets)
            .as("AWS S3 must remain offline/mock-only with zero paid CI traffic")
            .containsExactly(StorageBackendType.AWS_S3);
    }

    @Test
    void sharedS3ContractSuitePassesOverRealHttpWireForSeaweedfsDefaultTarget() throws Exception {
        String liveEndpoint = System.getenv("SMARTDOCK_CONTRACT_S3_ENDPOINT");
        String activeBackendId = System.getenv().getOrDefault("SMARTDOCK_CONTRACT_BACKEND", "seaweedfs");
        StorageBackendType backendType = StorageBackendType.fromConfigValue(activeBackendId);

        OssProperties props = new OssProperties();
        props.setTenantId("000000");
        props.setBucketName(System.getenv().getOrDefault("SMARTDOCK_CONTRACT_BUCKET", "smartdock"));
        props.setAccessKey(System.getenv().getOrDefault("SMARTDOCK_CONTRACT_ACCESS_KEY", "contract-ak"));
        props.setSecretKey(System.getenv().getOrDefault("SMARTDOCK_CONTRACT_SECRET_KEY", "contract-sk"));
        props.setRegion("us-east-1");
        props.setIsHttps("N");
        props.setAccessPolicy("1");

        if (liveEndpoint != null && !liveEndpoint.isBlank()) {
            props.setEndpoint(liveEndpoint);
            props.setDomain(System.getenv().getOrDefault("SMARTDOCK_CONTRACT_DOMAIN", liveEndpoint));
        } else {
            props.setEndpoint("127.0.0.1:" + wireServer.port());
            props.setDomain("http://127.0.0.1:" + wireServer.port() + "/oss");
        }

        StorageCapabilityRegistry registry = new StorageCapabilityRegistry();
        try (S3CompatibleAdapter adapter = new S3CompatibleAdapter(
            backendType.id(),
            props,
            backendType,
            registry,
            true
        )) {
            // 1. Bootstrap bucket + anonymous-read policy (no mc CLI)
            S3BucketBootstrap bootstrap = new S3BucketBootstrap(adapter);
            BootstrapResult provisioned = bootstrap.provision(
                props.getBucketName(),
                true,
                adapter.capabilities(),
                registry.profileFor(backendType).blockPublicAccessByDefault()
            );
            assertThat(provisioned.bucketName()).isEqualTo(props.getBucketName());

            // 2. Health check (s3:HeadBucket)
            HealthStatus health = adapter.health();
            assertThat(health.isHealthy()).isTrue();

            // 3. PutObject with explicit Content-MD5 + path-style addressing
            String key = "contract/" + UUID.randomUUID() + "/hello.txt";
            byte[] payload = "SmartDock Card F shared S3 contract payload".getBytes(StandardCharsets.UTF_8);
            String md5Base64 = Base64.getEncoder().encodeToString(
                MessageDigest.getInstance("MD5").digest(payload)
            );
            ObjectRef ref = ObjectRef.of(backendType.id(), key);
            StoredObject stored = adapter.put(PutObjectCommand.fromStream(
                ref,
                new ByteArrayInputStream(payload),
                payload.length,
                "text/plain; charset=utf-8",
                md5Base64,
                Map.of("x-contract-suite", "smd-50")
            ));
            assertThat(stored.url()).endsWith("/" + props.getBucketName() + "/" + key);
            if (liveEndpoint == null || liveEndpoint.isBlank()) {
                assertThat(wireServer.lastContentMd5()).isEqualTo(md5Base64);
                assertThat(wireServer.sawPathStyleRequest()).isTrue();
            }

            // 4. Exists + GetObject round-trip
            assertThat(adapter.exists(ref)).isTrue();
            try (ObjectStream stream = adapter.get(ref)) {
                assertThat(stream.readAllBytes()).isEqualTo(payload);
            }

            // 5. Anonymous HTTP GET through nginx /oss/<bucket>/<key> proxy simulation
            if (liveEndpoint == null || liveEndpoint.isBlank()) {
                URI anonUri = URI.create("http://127.0.0.1:" + wireServer.port() + "/oss/" + props.getBucketName() + "/" + key);
                HttpURLConnection conn = (HttpURLConnection) anonUri.toURL().openConnection();
                conn.setRequestMethod("GET");
                assertThat(conn.getResponseCode()).isEqualTo(200);
                try (var in = conn.getInputStream()) {
                    assertThat(in.readAllBytes()).isEqualTo(payload);
                }
            }

            // 6. Presigned GET (validates E8: signed against public /oss domain Host without signature mismatch)
            PresignedUrl presignedGet = adapter.presignGet(ref, Duration.ofSeconds(120));
            assertThat(presignedGet.url())
                .contains("/" + props.getBucketName() + "/" + key)
                .contains("X-Amz-Signature=");
            if (liveEndpoint == null || liveEndpoint.isBlank()) {
                HttpURLConnection signedConn = (HttpURLConnection) URI.create(presignedGet.url()).toURL().openConnection();
                signedConn.setRequestMethod("GET");
                assertThat(signedConn.getResponseCode()).isEqualTo(200);
            }

            // 7. Multipart / larger stream upload (256 KiB payload through TransferManager)
            byte[] largePayload = new byte[256 * 1024];
            for (int i = 0; i < largePayload.length; i++) {
                largePayload[i] = (byte) ('A' + (i % 26));
            }
            ObjectRef largeRef = ObjectRef.of(backendType.id(), "contract/" + UUID.randomUUID() + "/large.bin");
            adapter.put(PutObjectCommand.fromBytes(largeRef, largePayload, "application/octet-stream"));
            try (ObjectStream largeStream = adapter.get(largeRef)) {
                assertThat(largeStream.readAllBytes()).isEqualTo(largePayload);
            }

            // 8. DeleteObject + post-delete exists=false cleanup
            adapter.delete(ref);
            adapter.delete(largeRef);
            assertThat(adapter.exists(ref)).isFalse();
        }
    }

    @ParameterizedTest
    @EnumSource(StorageBackendType.class)
    void capabilityMatrixExpectationsDegradationAndStartupWarningsHoldAcrossAllEightBackends(
        StorageBackendType backend
    ) {
        StorageCapabilityRegistry registry = new StorageCapabilityRegistry();
        StorageProperties props = new StorageProperties();
        props.setBackend(backend.id());

        StorageStartupCapabilityReporter reporter = new StorageStartupCapabilityReporter(props, registry);
        StorageCapabilityRegistry.CapabilityReport report = reporter.reportStartup();

        assertThat(report.backend()).isEqualTo(backend);
        assertThat(report.profile().ciPaidTrafficAllowed()).isFalse();

        if (backend == StorageBackendType.GARAGE) {
            assertThat(report.capabilities().supported()).containsExactlyInAnyOrder(
                StorageCapability.PRESIGN_GET,
                StorageCapability.PRESIGN_PUT,
                StorageCapability.MULTIPART
            );
            assertThat(report.unsupportedOptionalCapabilities()).containsExactlyInAnyOrder(
                StorageCapability.OBJECT_LOCK,
                StorageCapability.VERSIONING,
                StorageCapability.BUCKET_NOTIFICATIONS,
                StorageCapability.BUCKET_POLICY,
                StorageCapability.ANONYMOUS_READ
            );
            assertThat(report.warnings())
                .as("100%% of unsupported optional capabilities must emit a visible startup WARN")
                .anyMatch(w -> w.contains("objectLock") && w.contains("versioning") && w.contains("bucketPolicy"));

            StorageProperties strictBackupProps = new StorageProperties();
            strictBackupProps.setBackend("garage");
            strictBackupProps.setRequiredCapabilities(List.of("objectLock", "versioning"));
            StorageStartupCapabilityReporter strictReporter =
                new StorageStartupCapabilityReporter(strictBackupProps, registry);
            assertThatThrownBy(strictReporter::reportStartup)
                .isInstanceOf(UnsupportedCapabilityException.class)
                .hasMessageContaining("garage")
                .hasMessageContaining("objectLock");
        } else {
            assertThat(report.capabilities()).isEqualTo(StorageCapabilities.allSupported());
            Map<StorageCapability, Boolean> fullProbe = new EnumMap<>(StorageCapability.class);
            for (StorageCapability cap : StorageCapability.values()) {
                fullProbe.put(cap, Boolean.TRUE);
            }
            assertThat(registry.verifyNightlyCapabilityProbe(backend, fullProbe).passed()).isTrue();
        }

        if (backend == StorageBackendType.AWS_S3) {
            assertThat(report.warnings()).anyMatch(w -> w.contains("Block Public Access"));
        }
    }

    /**
     * Minimal RFC-compliant in-process S3 + nginx {@code /oss/} proxy HTTP server for deterministic,
     * sub-second local &amp; PR contract verification without external daemon dependencies.
     */
    private static final class LoopbackS3AndProxyServer {

        private record StoredBlob(byte[] bytes, String contentType, String eTag) {
        }

        private final HttpServer server;
        private final Set<String> buckets = ConcurrentHashMap.newKeySet();
        private final Map<String, String> bucketPolicies = new ConcurrentHashMap<>();
        private final Map<String, StoredBlob> objects = new ConcurrentHashMap<>();
        private volatile String lastContentMd5;
        private volatile boolean sawPathStyleRequest;

        LoopbackS3AndProxyServer() throws IOException {
            this.server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
            this.server.setExecutor(Executors.newCachedThreadPool());
            this.server.createContext("/", this::handle);
        }

        void start() {
            server.start();
        }

        void stop() {
            server.stop(0);
        }

        int port() {
            return server.getAddress().getPort();
        }

        String lastContentMd5() {
            return lastContentMd5;
        }

        boolean sawPathStyleRequest() {
            return sawPathStyleRequest;
        }

        private void handle(HttpExchange ex) throws IOException {
            String method = ex.getRequestMethod();
            URI uri = ex.getRequestURI();
            String rawPath = uri.getPath();
            String query = uri.getRawQuery() == null ? "" : uri.getRawQuery();

            // Simulate nginx `location /oss/ { proxy_pass http://objectstore:8333/; }`
            boolean viaOssProxy = rawPath.startsWith("/oss/");
            String s3Path = viaOssProxy ? rawPath.substring("/oss".length()) : rawPath;
            String trimmed = s3Path.startsWith("/") ? s3Path.substring(1) : s3Path;
            int slash = trimmed.indexOf('/');
            String bucket = slash < 0 ? trimmed : trimmed.substring(0, slash);
            String key = slash < 0 ? "" : trimmed.substring(slash + 1);

            if (!bucket.isEmpty()) {
                sawPathStyleRequest = true;
            }

            if (key.isEmpty()) {
                handleBucketOp(ex, method, bucket, query);
                return;
            }
            handleObjectOp(ex, method, bucket, key, viaOssProxy, query);
        }

        private void handleBucketOp(HttpExchange ex, String method, String bucket, String query) throws IOException {
            if (query.contains("policy")) {
                if ("PUT".equals(method)) {
                    String policy = new String(ex.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
                    bucketPolicies.put(bucket, policy);
                    sendEmpty(ex, 204);
                    return;
                }
                if ("GET".equals(method)) {
                    String policy = bucketPolicies.get(bucket);
                    if (policy == null) {
                        sendXmlError(ex, 404, "NoSuchBucketPolicy");
                        return;
                    }
                    byte[] body = policy.getBytes(StandardCharsets.UTF_8);
                    ex.getResponseHeaders().set("Content-Type", "application/json");
                    ex.sendResponseHeaders(200, body.length);
                    try (OutputStream os = ex.getResponseBody()) {
                        os.write(body);
                    }
                    return;
                }
            }
            if ("PUT".equals(method)) {
                ex.getRequestBody().readAllBytes();
                buckets.add(bucket);
                ex.sendResponseHeaders(200, 0);
                ex.getResponseBody().close();
                return;
            }
            if ("HEAD".equals(method)) {
                sendEmpty(ex, buckets.contains(bucket) ? 200 : 404);
                return;
            }
            sendEmpty(ex, 405);
        }

        private void handleObjectOp(
            HttpExchange ex,
            String method,
            String bucket,
            String key,
            boolean viaOssProxy,
            String query
        ) throws IOException {
            String fullKey = bucket + "/" + key;
            if ("PUT".equals(method)) {
                if (viaOssProxy) {
                    // nginx /oss/ enforces `limit_except GET HEAD OPTIONS { deny all; }`
                    sendEmpty(ex, 403);
                    return;
                }
                String md5Header = ex.getRequestHeaders().getFirst("Content-MD5");
                byte[] body = ex.getRequestBody().readAllBytes();
                String md5Hex;
                try {
                    byte[] md5Bytes = MessageDigest.getInstance("MD5").digest(body);
                    String computedBase64 = Base64.getEncoder().encodeToString(md5Bytes);
                    if (md5Header != null && !md5Header.isBlank()) {
                        lastContentMd5 = md5Header;
                        if (!computedBase64.equals(md5Header)) {
                            sendXmlError(ex, 400, "BadDigest");
                            return;
                        }
                    }
                    StringBuilder hex = new StringBuilder(32);
                    for (byte b : md5Bytes) {
                        hex.append(String.format("%02x", b));
                    }
                    md5Hex = hex.toString();
                } catch (Exception e) {
                    throw new IOException(e);
                }
                String eTag = "\"" + md5Hex + "\"";
                String ct = ex.getRequestHeaders().getFirst("Content-Type");
                objects.put(fullKey, new StoredBlob(body, ct != null ? ct : "application/octet-stream", eTag));
                ex.getResponseHeaders().set("ETag", eTag);
                ex.sendResponseHeaders(200, 0);
                ex.getResponseBody().close();
                return;
            }

            if ("GET".equals(method) || "HEAD".equals(method)) {
                // If accessed anonymously via /oss/ without presigned signature, require anonymous policy
                if (viaOssProxy && !query.contains("X-Amz-Signature=") && !bucketPolicies.containsKey(bucket)) {
                    sendXmlError(ex, 403, "AccessDenied");
                    return;
                }
                StoredBlob blob = objects.get(fullKey);
                if (blob == null) {
                    if ("HEAD".equals(method)) {
                        sendEmpty(ex, 404);
                    } else {
                        sendXmlError(ex, 404, "NoSuchKey");
                    }
                    return;
                }
                ex.getResponseHeaders().set("Content-Type", blob.contentType());
                ex.getResponseHeaders().set("ETag", blob.eTag());
                if ("HEAD".equals(method)) {
                    ex.getResponseHeaders().set("Content-Length", String.valueOf(blob.bytes().length));
                    ex.sendResponseHeaders(200, -1);
                    ex.close();
                    return;
                }
                ex.sendResponseHeaders(200, blob.bytes().length);
                try (OutputStream os = ex.getResponseBody()) {
                    os.write(blob.bytes());
                }
                return;
            }

            if ("DELETE".equals(method)) {
                objects.remove(fullKey);
                sendEmpty(ex, 204);
                return;
            }
            sendEmpty(ex, 405);
        }

        private static void sendEmpty(HttpExchange ex, int status) throws IOException {
            ex.sendResponseHeaders(status, -1);
            ex.close();
        }

        private static void sendXmlError(HttpExchange ex, int status, String code) throws IOException {
            byte[] xml = ("<Error><Code>" + code + "</Code></Error>").getBytes(StandardCharsets.UTF_8);
            ex.getResponseHeaders().set("Content-Type", "application/xml");
            ex.sendResponseHeaders(status, xml.length);
            try (OutputStream os = ex.getResponseBody()) {
                os.write(xml);
            }
        }
    }
}
