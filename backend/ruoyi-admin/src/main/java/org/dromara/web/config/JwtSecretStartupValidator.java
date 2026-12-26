package org.dromara.web.config;

import jakarta.annotation.PostConstruct;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;

import java.util.Arrays;
import java.util.Locale;
import java.util.Set;

/**
 * Fails non-local/production startup when SMARTDOCK_JWT_SECRET is missing, weak, or equal to the sample default.
 *
 * Trace: UC-SMD-03 / SMD-FS-03 / SMD-F10 (SMD-14).
 */
@Component
public class JwtSecretStartupValidator {

    private static final int MIN_SECRET_LENGTH = 32;
    private static final String SAMPLE_DEFAULT = "abcdefghij" + "klmnopqrst" + "uvwxyz";
    private static final Set<String> LOCAL_PROFILES = Set.of("local", "test");

    private final Environment environment;
    private final String jwtSecret;

    public JwtSecretStartupValidator(
        Environment environment,
        @Value("${sa-token.jwt-secret-key:}") String jwtSecret
    ) {
        this.environment = environment;
        this.jwtSecret = jwtSecret;
    }

    @PostConstruct
    public void validate() {
        String[] active = environment.getActiveProfiles();
        boolean isLocalOnly = active.length > 0 && Arrays.stream(active)
            .map(p -> p.trim().toLowerCase(Locale.ROOT))
            .allMatch(LOCAL_PROFILES::contains);
        if (isLocalOnly) {
            return;
        }
        String trimmed = jwtSecret == null ? "" : jwtSecret.trim();
        if (trimmed.isEmpty() || SAMPLE_DEFAULT.equals(trimmed) || trimmed.length() < MIN_SECRET_LENGTH) {
            throw new IllegalStateException(
                "Refusing to start in non-local/production profile: SMARTDOCK_JWT_SECRET must be set to a "
                    + "strong random value (>= " + MIN_SECRET_LENGTH + " characters) and must not use the sample default."
            );
        }
    }
}
