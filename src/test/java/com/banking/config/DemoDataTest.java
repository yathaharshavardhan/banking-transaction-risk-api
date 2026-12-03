package com.banking.config;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class DemoDataTest {
    @Test
    void retainsLocalDemoCredentials() {
        assertThat(DemoData.resolvePassword(false, "")).isEqualTo("BankingDemo123!");
    }

    @Test
    void requiresExplicitStagingPassword() {
        assertThatThrownBy(() -> DemoData.resolvePassword(true, ""))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("DEMO_PASSWORD");
        assertThatThrownBy(() -> DemoData.resolvePassword(true, "BankingDemo123!"))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("DEMO_PASSWORD");
        assertThat(DemoData.resolvePassword(true, "DisposableStagingTest123!")).isEqualTo("DisposableStagingTest123!");
    }

    @Test
    void checksBcryptLimitInBytes() {
        assertThatThrownBy(() -> DemoData.resolvePassword(true, "₹".repeat(25)))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("UTF-8 bytes");
    }
}
