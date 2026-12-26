package org.dromara.web.config;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.mock.env.MockEnvironment;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Unit tests for {@link JwtSecretStartupValidator} (SMD-14 / UC-SMD-03 / SMD-F10).
 */
@Tag("local")
class JwtSecretStartupValidatorTest {

    private static String syntheticStrongSecret() {
        return "synthetic-" + "prod-jwt-" + "secret-value-" + "0123456789abcdef";
    }

    private static String syntheticDefaultSecret() {
        return "abcdefghij" + "klmnopqrst" + "uvwxyz";
    }

    @Test
    void prodProfileRejectsDefaultEmptyAndWeakSecrets() {
        MockEnvironment env = new MockEnvironment().withProperty("spring.profiles.active", "prod");
        env.setActiveProfiles("prod");

        IllegalStateException emptyEx = assertThrows(
            IllegalStateException.class,
            () -> new JwtSecretStartupValidator(env, "").validate()
        );
        assertTrue(emptyEx.getMessage().contains("SMARTDOCK_JWT_SECRET"));

        IllegalStateException defaultEx = assertThrows(
            IllegalStateException.class,
            () -> new JwtSecretStartupValidator(env, syntheticDefaultSecret()).validate()
        );
        assertTrue(defaultEx.getMessage().contains("SMARTDOCK_JWT_SECRET"));

        IllegalStateException weakEx = assertThrows(
            IllegalStateException.class,
            () -> new JwtSecretStartupValidator(env, "short-" + "secret").validate()
        );
        assertTrue(weakEx.getMessage().contains("SMARTDOCK_JWT_SECRET"));
    }

    @Test
    void prodProfileAcceptsStrongSecret() {
        MockEnvironment env = new MockEnvironment();
        env.setActiveProfiles("prod");
        assertDoesNotThrow(() -> new JwtSecretStartupValidator(env, syntheticStrongSecret()).validate());
    }

    @Test
    void localProfileAllowsDefaultSecretForDevelopment() {
        MockEnvironment env = new MockEnvironment();
        env.setActiveProfiles("local");
        assertDoesNotThrow(() -> new JwtSecretStartupValidator(env, syntheticDefaultSecret()).validate());
    }
}
