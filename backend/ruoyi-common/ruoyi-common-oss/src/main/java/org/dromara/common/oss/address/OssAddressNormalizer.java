package org.dromara.common.oss.address;

import org.dromara.common.oss.port.ObjectRef;

import java.net.URI;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.function.BiPredicate;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Vendor-neutral URL parser, presigned-query scrubber, rich-text URL scanner, and legacy record
 * classifier for address-independent {@code profile + key} storage references
 * (v_sketch §12.3, Exceptions E9, E23–E26 / SMD-53).
 */
public class OssAddressNormalizer {

    private static final Pattern SAFE_KEY_RE = Pattern.compile("^[A-Za-z0-9._/\\-]+$");
    private static final Pattern URL_TOKEN_RE = Pattern.compile("https?://[^\\s\"'<>)]+");
    private static final Set<String> PRESIGNED_QUERY_MARKERS = Set.of(
        "x-amz-signature",
        "x-amz-credential",
        "x-amz-security-token",
        "x-amz-algorithm",
        "x-amz-date",
        "x-amz-expires",
        "x-amz-signedheaders",
        "signature",
        "awsaccesskeyid"
    );

    /**
     * Known prefix rule mapping a current or historical public base URL, {@code /oss/<bucket>/} route,
     * path-style endpoint ({@code http://host:port/<bucket>/}), or virtual-host endpoint
     * ({@code https://<bucket>.s3.<region>.amazonaws.com/}) to a canonical profile name.
     */
    public record KnownEndpointRule(
        String profileName,
        String basePrefix,
        String physicalBucket
    ) {
        public KnownEndpointRule {
            if (profileName == null || profileName.isBlank()) {
                throw new IllegalArgumentException("KnownEndpointRule profileName must not be blank");
            }
            if (basePrefix == null || basePrefix.isBlank()) {
                throw new IllegalArgumentException("KnownEndpointRule basePrefix must not be blank");
            }
            profileName = profileName.trim();
            basePrefix = stripTrailingSlashes(basePrefix.trim());
            physicalBucket = (physicalBucket == null || physicalBucket.isBlank()) ? null : physicalBucket.trim();
        }
    }

    public record LegacyOssRecord(
        long ossId,
        String tenantId,
        String service,
        String fileName,
        String url,
        String storageProfile,
        String objectKey,
        AddressMigrationState addressState,
        String quarantineReason
    ) {
    }

    public record ClassificationOutcome(
        AddressMigrationState state,
        String resolvedProfile,
        String resolvedObjectKey,
        String sanitizedRollbackUrl,
        String noteOrQuarantineReason,
        boolean usedVerifiedFileNameFallback
    ) {
    }

    private final Map<String, String> legacyServiceAliases;
    private final List<KnownEndpointRule> endpointRules;
    private final Set<String> managedHosts;

    public OssAddressNormalizer(
        Map<String, String> legacyServiceAliases,
        Collection<KnownEndpointRule> endpointRules
    ) {
        Map<String, String> aliases = new LinkedHashMap<>();
        if (legacyServiceAliases != null) {
            for (Map.Entry<String, String> e : legacyServiceAliases.entrySet()) {
                if (e.getKey() != null && !e.getKey().isBlank() && e.getValue() != null && !e.getValue().isBlank()) {
                    aliases.put(e.getKey().trim().toLowerCase(Locale.ROOT), e.getValue().trim());
                }
            }
        }
        this.legacyServiceAliases = Map.copyOf(aliases);
        this.endpointRules = endpointRules == null ? List.of() : List.copyOf(endpointRules);

        Set<String> hosts = new LinkedHashSet<>();
        for (KnownEndpointRule rule : this.endpointRules) {
            extractHost(rule.basePrefix()).ifPresent(h -> hosts.add(h.toLowerCase(Locale.ROOT)));
        }
        this.managedHosts = Set.copyOf(hosts);
    }

    /**
     * Scrubs presigned S3 query parameters (and any query string carrying signature/credential tokens)
     * so rollback mapping tables and logs never store secret or expired signature material (v_sketch §12.3).
     */
    public static String scrubPresignedQuery(String rawUrl) {
        if (rawUrl == null || rawUrl.isBlank()) {
            return "";
        }
        String trimmed = rawUrl.trim();
        int qIdx = trimmed.indexOf('?');
        if (qIdx < 0) {
            return trimmed;
        }
        String query = trimmed.substring(qIdx + 1).toLowerCase(Locale.ROOT);
        for (String marker : PRESIGNED_QUERY_MARKERS) {
            if (query.contains(marker)) {
                return trimmed.substring(0, qIdx);
            }
        }
        return trimmed.substring(0, qIdx);
    }

    /**
     * Percent-decodes an extracted URL path segment exactly once without double-decoding literal {@code %25}
     * sequences (v_sketch §12.3 Migrate rule).
     */
    public static String decodeOnce(String rawKey) {
        if (rawKey == null || rawKey.isBlank()) {
            return "";
        }
        // Preserve '+' as literal '+' in S3 object keys rather than form-urlencoded space
        String protectedPlus = rawKey.replace("+", "%2B");
        String decoded = URLDecoder.decode(protectedPlus, StandardCharsets.UTF_8);
        return stripLeadingSlashes(decoded.trim());
    }

    /**
     * Attempts to resolve an incoming URL (for search/filter queries or URL normalization) into a canonical
     * {@link ObjectRef} ({@code profile + key}). Returns {@link Optional#empty()} if unrecognized or ambiguous.
     */
    public Optional<ObjectRef> tryResolveUrl(String rawUrl, String serviceHint) {
        if (rawUrl == null || rawUrl.isBlank()) {
            return Optional.empty();
        }
        List<ObjectRef> matches = findMatchingRefs(rawUrl.trim());
        if (matches.size() == 1) {
            return Optional.of(matches.get(0));
        }
        if (matches.size() > 1 && serviceHint != null && !serviceHint.isBlank()) {
            String mapped = resolveAliasProfile(serviceHint).orElse(serviceHint.trim());
            List<ObjectRef> filtered = matches.stream()
                .filter(r -> r.profile().equals(mapped))
                .toList();
            if (filtered.size() == 1) {
                return Optional.of(filtered.get(0));
            }
        }
        return Optional.empty();
    }

    /**
     * Classifies a single {@code sys_oss} row according to v_sketch §12.3 and Exceptions E23–E25.
     *
     * @param record          row under inspection
     * @param storageVerifier predicate {@code (profileName, objectKey) -> existsInBucket} used when URL carries an
     *                        unknown historical prefix on a managed host or service but {@code file_name} holds a
     *                        trustworthy key
     */
    public ClassificationOutcome classify(
        LegacyOssRecord record,
        BiPredicate<String, String> storageVerifier
    ) {
        Objects.requireNonNull(record, "record must not be null");
        Objects.requireNonNull(storageVerifier, "storageVerifier must not be null");

        String rawUrl = record.url() == null ? "" : record.url().trim();
        String sanitizedUrl = scrubPresignedQuery(rawUrl);
        String cleanFileName = normalizeCandidateKey(record.fileName());
        Optional<String> aliasProfile = resolveAliasProfile(record.service());

        if (rawUrl.isEmpty()) {
            if (!cleanFileName.isEmpty() && isReliableObjectKey(cleanFileName) && aliasProfile.isPresent()
                && storageVerifier.test(aliasProfile.get(), cleanFileName)) {
                return new ClassificationOutcome(
                    AddressMigrationState.MIGRATED,
                    aliasProfile.get(),
                    cleanFileName,
                    sanitizedUrl,
                    "resolved from reliable file_name + verified object existence",
                    true
                );
            }
            return new ClassificationOutcome(
                AddressMigrationState.QUARANTINED,
                null,
                null,
                sanitizedUrl,
                "E23: empty URL without verifiable file_name and profile alias",
                false
            );
        }

        List<ObjectRef> urlMatches = findMatchingRefs(rawUrl);

        // Disambiguate multiple prefix matches using service alias when possible; otherwise quarantine as ambiguous (E23)
        if (urlMatches.size() > 1 && aliasProfile.isPresent()) {
            List<ObjectRef> narrowed = urlMatches.stream()
                .filter(m -> m.profile().equals(aliasProfile.get()))
                .toList();
            if (narrowed.size() == 1) {
                urlMatches = narrowed;
            }
        }

        if (urlMatches.size() > 1) {
            return new ClassificationOutcome(
                AddressMigrationState.QUARANTINED,
                null,
                null,
                sanitizedUrl,
                "E23: ambiguous URL matches multiple storage profiles",
                false
            );
        }

        if (urlMatches.size() == 1) {
            ObjectRef matched = urlMatches.get(0);
            if (matched.key().contains("..")) {
                return new ClassificationOutcome(
                    AddressMigrationState.QUARANTINED,
                    null,
                    null,
                    sanitizedUrl,
                    "E23: path traversal detected in extracted URL key",
                    false
                );
            }
            // E24: if file_name is populated and looks like a managed key (not a full URL), it MUST match extracted key
            if (!cleanFileName.isEmpty() && !looksLikeHttpUrl(record.fileName())
                && !cleanFileName.equals(matched.key())) {
                return new ClassificationOutcome(
                    AddressMigrationState.QUARANTINED,
                    null,
                    null,
                    sanitizedUrl,
                    "E24: sys_oss.url key '" + matched.key() + "' conflicts with sys_oss.file_name '" + cleanFileName + "'",
                    false
                );
            }
            String chosenProfile = aliasProfile
                .filter(ap -> ap.equals(matched.profile()))
                .orElse(matched.profile());
            return new ClassificationOutcome(
                AddressMigrationState.MIGRATED,
                chosenProfile,
                matched.key(),
                sanitizedUrl,
                "matched known endpoint/public base URL",
                false
            );
        }

        // URL did not match any known prefix. Determine whether it is an EXTERNAL third-party URL (E25)
        // or an unrecognized/historical SmartDock URL (E23).
        boolean looksExternal = looksLikeHttpUrl(rawUrl) && !isLikelyManagedUrl(rawUrl);

        if (looksExternal && (cleanFileName.isEmpty() || looksLikeHttpUrl(record.fileName()) || rawUrl.endsWith("/" + cleanFileName))) {
            // If file_name is absent or merely echoes the external filename and no object exists in our alias profile, preserve as EXTERNAL (E25)
            boolean existsInManaged = !cleanFileName.isEmpty()
                && aliasProfile.isPresent()
                && storageVerifier.test(aliasProfile.get(), cleanFileName);
            if (!existsInManaged) {
                return new ClassificationOutcome(
                    AddressMigrationState.EXTERNAL,
                    null,
                    null,
                    rawUrl,
                    "E25: preserved external non-SmartDock URL",
                    false
                );
            }
        }

        // Unknown older SmartDock prefix, but file_name holds a reliable key verified in the aliased profile (§12.3 Migrate rule 4)
        if (!cleanFileName.isEmpty() && isReliableObjectKey(cleanFileName) && aliasProfile.isPresent()
            && storageVerifier.test(aliasProfile.get(), cleanFileName)) {
            if (urlPathConflictsWithFileName(sanitizedUrl, cleanFileName)) {
                return new ClassificationOutcome(
                    AddressMigrationState.QUARANTINED,
                    null,
                    null,
                    sanitizedUrl,
                    "E24: historical URL suffix conflicts with file_name '" + cleanFileName + "'",
                    false
                );
            }
            return new ClassificationOutcome(
                AddressMigrationState.MIGRATED,
                aliasProfile.get(),
                cleanFileName,
                sanitizedUrl,
                "recovered via reliable file_name verified in profile '" + aliasProfile.get() + "'",
                true
            );
        }

        return new ClassificationOutcome(
            AddressMigrationState.QUARANTINED,
            null,
            null,
            sanitizedUrl,
            "E23: unrecognized storage URL prefix and unverified file_name",
            false
        );
    }

    /**
     * Inventories managed SmartDock storage URLs embedded inside rich-text or other table columns during
     * dry-run discovery (v_sketch §12.3 step 2).
     */
    public List<ObjectRef> scanRichTextManagedUrls(String richText) {
        if (richText == null || richText.isBlank()) {
            return List.of();
        }
        List<ObjectRef> found = new ArrayList<>();
        Matcher matcher = URL_TOKEN_RE.matcher(richText);
        while (matcher.find()) {
            String candidate = matcher.group();
            tryResolveUrl(candidate, null).ifPresent(found::add);
        }
        return List.copyOf(found);
    }

    public Optional<String> resolveAliasProfile(String legacyService) {
        if (legacyService == null || legacyService.isBlank()) {
            return Optional.empty();
        }
        return Optional.ofNullable(legacyServiceAliases.get(legacyService.trim().toLowerCase(Locale.ROOT)));
    }

    private List<ObjectRef> findMatchingRefs(String rawUrl) {
        String cleanUrl = scrubPresignedQuery(rawUrl);
        Set<ObjectRef> refs = new LinkedHashSet<>();

        for (KnownEndpointRule rule : endpointRules) {
            String base = rule.basePrefix();
            // 1. Direct prefix match (e.g. https://cdn.example.org/oss/smartdock/<key> or /oss/attachments/<key> or virtual-host)
            if (cleanUrl.startsWith(base + "/")) {
                String remainder = cleanUrl.substring(base.length() + 1);
                if (rule.physicalBucket() != null && remainder.startsWith(rule.physicalBucket() + "/")) {
                    remainder = remainder.substring(rule.physicalBucket().length() + 1);
                }
                String decoded = decodeOnce(remainder);
                if (!decoded.isEmpty()) {
                    refs.add(ObjectRef.of(rule.profileName(), decoded));
                }
            }
        }
        return List.copyOf(refs);
    }

    private boolean isLikelyManagedUrl(String rawUrl) {
        String clean = scrubPresignedQuery(rawUrl);
        if (clean.startsWith("/oss/") || clean.contains("/oss/")) {
            return true;
        }
        Optional<String> hostOpt = extractHost(clean);
        return hostOpt.isPresent() && managedHosts.contains(hostOpt.get().toLowerCase(Locale.ROOT));
    }

    private static boolean urlPathConflictsWithFileName(String sanitizedUrl, String cleanFileName) {
        try {
            String path = sanitizedUrl.startsWith("http://") || sanitizedUrl.startsWith("https://")
                ? URI.create(sanitizedUrl).getRawPath()
                : sanitizedUrl;
            if (path == null || path.isBlank()) {
                return false;
            }
            String decodedPath = decodeOnce(path);
            return !decodedPath.endsWith(cleanFileName);
        } catch (Exception e) {
            return true;
        }
    }

    private static Optional<String> extractHost(String urlOrPrefix) {
        if (!looksLikeHttpUrl(urlOrPrefix)) {
            return Optional.empty();
        }
        try {
            URI uri = URI.create(urlOrPrefix);
            return Optional.ofNullable(uri.getHost());
        } catch (Exception ignored) {
            return Optional.empty();
        }
    }

    private static boolean looksLikeHttpUrl(String s) {
        if (s == null) {
            return false;
        }
        String lower = s.trim().toLowerCase(Locale.ROOT);
        return lower.startsWith("http://") || lower.startsWith("https://");
    }

    private static String normalizeCandidateKey(String raw) {
        if (raw == null || raw.isBlank()) {
            return "";
        }
        String trimmed = raw.trim();
        if (looksLikeHttpUrl(trimmed)) {
            return trimmed;
        }
        return stripLeadingSlashes(trimmed);
    }

    private static boolean isReliableObjectKey(String key) {
        return !key.isEmpty()
            && !key.contains("..")
            && !looksLikeHttpUrl(key)
            && SAFE_KEY_RE.matcher(key).matches();
    }

    private static String stripTrailingSlashes(String s) {
        int end = s.length();
        while (end > 0 && s.charAt(end - 1) == '/') {
            end--;
        }
        return s.substring(0, end);
    }

    private static String stripLeadingSlashes(String s) {
        int idx = 0;
        while (idx < s.length() && s.charAt(idx) == '/') {
            idx++;
        }
        return s.substring(idx);
    }
}
