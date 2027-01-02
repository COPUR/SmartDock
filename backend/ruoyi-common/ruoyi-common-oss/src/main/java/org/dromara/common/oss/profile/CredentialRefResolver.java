package org.dromara.common.oss.profile;

import org.dromara.common.oss.exception.OssException;

import java.util.Objects;
import java.util.function.Function;

/**
 * Resolves {@code credentialRef} pointers ({@code env:<VAR>}, {@code aws:default-chain}, {@code legacy:sys_oss_config:<key>})
 * without ever exposing secret values in error messages or logs (SMD-51 / Exception E12).
 */
public class CredentialRefResolver {

    public static final String ENV_PREFIX = "env:";
    public static final String AWS_DEFAULT_CHAIN = "aws:default-chain";
    public static final String LEGACY_SYS_OSS_PREFIX = "legacy:sys_oss_config:";

    private final Function<String, String> envLookup;
    private final Function<String, StorageCredentials> legacyConfigLookup;

    public CredentialRefResolver() {
        this(System::getenv, ref -> null);
    }

    public CredentialRefResolver(
        Function<String, String> envLookup,
        Function<String, StorageCredentials> legacyConfigLookup
    ) {
        this.envLookup = Objects.requireNonNull(envLookup, "envLookup must not be null");
        this.legacyConfigLookup = Objects.requireNonNull(legacyConfigLookup, "legacyConfigLookup must not be null");
    }

    /**
     * Resolves a credential reference fail-closed. Error messages contain ONLY the reference name, never any secret.
     */
    public StorageCredentials resolve(String credentialRef) {
        if (credentialRef == null || credentialRef.isBlank()) {
            throw new OssException("Storage profile credentialRef must not be blank (E12)");
        }
        String trimmed = credentialRef.trim();

        if (trimmed.startsWith(ENV_PREFIX)) {
            String varName = trimmed.substring(ENV_PREFIX.length()).trim();
            if (varName.isEmpty()) {
                throw new OssException("Invalid empty environment variable in credentialRef '" + trimmed + "' (E12)");
            }
            String combined = envLookup.apply(varName);
            if (combined != null && !combined.isBlank()) {
                int colon = combined.indexOf(':');
                if (colon <= 0 || colon == combined.length() - 1) {
                    throw new OssException(
                        "Malformed credential format for credentialRef '" + trimmed
                            + "' (expected '<accessKey>:<secretKey>' or '" + varName + "_ACCESS_KEY' + '"
                            + varName + "_SECRET_KEY') (E12)"
                    );
                }
                return new StorageCredentials(
                    trimmed,
                    combined.substring(0, colon).trim(),
                    combined.substring(colon + 1).trim()
                );
            }
            String ak = envLookup.apply(varName + "_ACCESS_KEY");
            String sk = envLookup.apply(varName + "_SECRET_KEY");
            if (ak != null && !ak.isBlank() && sk != null && !sk.isBlank()) {
                return new StorageCredentials(trimmed, ak.trim(), sk.trim());
            }
            throw new OssException("Unresolvable credential reference '" + trimmed + "' (E12)");
        }

        if (AWS_DEFAULT_CHAIN.equals(trimmed)) {
            String ak = firstNonBlank(envLookup.apply("AWS_ACCESS_KEY_ID"), envLookup.apply("STORAGE_ACCESS_KEY"));
            String sk = firstNonBlank(envLookup.apply("AWS_SECRET_ACCESS_KEY"), envLookup.apply("STORAGE_SECRET_KEY"));
            if (ak != null && sk != null) {
                return new StorageCredentials(trimmed, ak, sk);
            }
            throw new OssException("Unresolvable credential reference '" + trimmed + "' (E12)");
        }

        if (trimmed.startsWith(LEGACY_SYS_OSS_PREFIX)) {
            String configKey = trimmed.substring(LEGACY_SYS_OSS_PREFIX.length()).trim();
            StorageCredentials resolved = configKey.isEmpty() ? null : legacyConfigLookup.apply(configKey);
            if (resolved != null) {
                return resolved;
            }
            throw new OssException("Unresolvable legacy credential reference '" + trimmed + "' (E12)");
        }

        throw new OssException("Unsupported credential reference scheme '" + trimmed + "' (E12)");
    }

    private static String firstNonBlank(String primary, String secondary) {
        if (primary != null && !primary.isBlank()) {
            return primary.trim();
        }
        if (secondary != null && !secondary.isBlank()) {
            return secondary.trim();
        }
        return null;
    }
}
