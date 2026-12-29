package com.banking.config;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.mock.env.MockEnvironment;

import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ProductionSettingsTest {
    private final MockEnvironment env = new MockEnvironment()
            .withProperty("banking.email-verification.enabled", "true")
            .withProperty("banking.password-reset.enabled", "true")
            .withProperty("spring.mail.username", "sender@example.invalid")
            .withProperty("spring.mail.password", "test-only")
            .withProperty("banking.email-verification.from", "sender@example.invalid");

    @ParameterizedTest
    @ValueSource(strings = {"demo", "staging"})
    void rejectsMixedProfiles(String profile) {
        env.setActiveProfiles("production", profile);
        assertThatThrownBy(() -> new ProductionSettings(env)).isInstanceOf(IllegalStateException.class);
    }

    @Test
    void rejectsCapturedVerificationLinks() {
        env.setActiveProfiles("production");
        env.setProperty("banking.email-verification.capture", "true");
        assertThatThrownBy(() -> new ProductionSettings(env)).isInstanceOf(IllegalStateException.class);
    }

    @ParameterizedTest
    @ValueSource(strings = {"spring.mail.username", "spring.mail.password", "banking.email-verification.from"})
    void rejectsMissingSenderSettings(String key) {
        env.setActiveProfiles("production");
        env.setProperty(key, " ");
        assertThatThrownBy(() -> new ProductionSettings(env))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining(key);
    }

    @ParameterizedTest
    @ValueSource(strings = {"banking.email-verification.enabled", "banking.password-reset.enabled"})
    void rejectsDisabledEmailFlows(String key) {
        env.setActiveProfiles("production");
        env.setProperty(key, "false");
        assertThatThrownBy(() -> new ProductionSettings(env)).isInstanceOf(IllegalStateException.class);
    }
}
