package com.banking.config;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.context.annotation.Profile;
import org.springframework.core.env.Environment;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

@Component
@Profile("demo")
public class DemoData implements ApplicationRunner {
    private static final String LOCAL_PASSWORD = "BankingDemo123!";
    private final JdbcTemplate jdbc;
    private final PasswordEncoder passwords;
    private final String demoPassword;

    public DemoData(JdbcTemplate jdbc, PasswordEncoder passwords, Environment environment,
                    @Value("${banking.demo.password}") String configuredPassword) {
        this.jdbc = jdbc;
        this.passwords = passwords;
        this.demoPassword = resolvePassword(environment.matchesProfiles("staging"), configuredPassword);
    }

    static String resolvePassword(boolean staging, String configuredPassword) {
        if (configuredPassword.isBlank() && !staging) {
            return LOCAL_PASSWORD;
        }
        int bytes = configuredPassword.getBytes(StandardCharsets.UTF_8).length;
        if (staging && (configuredPassword.isBlank() || bytes < 16 || bytes > 72)) {
            throw new IllegalArgumentException("DEMO_PASSWORD must contain 16 to 72 UTF-8 bytes in staging");
        }
        if (bytes > 72) {
            throw new IllegalArgumentException("DEMO_PASSWORD must contain at most 72 UTF-8 bytes");
        }
        return configuredPassword;
    }

    @Override
    @Transactional
    public void run(ApplicationArguments args) {
        seedUser("Demo Alice", "alice@banking.example", "CUSTOMER");
        seedUser("Demo Bob", "bob@banking.example", "CUSTOMER");
        seedUser("Demo Admin", "admin@banking.example", "ADMIN");
        seedAccount("DEMO-ALICE-1", "alice@banking.example", "250000.00");
        seedAccount("DEMO-ALICE-2", "alice@banking.example", "5000.00");
        seedAccount("DEMO-BOB-1", "bob@banking.example", "10000.00");
    }

    private void seedUser(String name, String email, String role) {
        jdbc.update("""
                INSERT INTO users (name, email, password_hash, role, created_at)
                VALUES (?, ?, ?, ?, now())
                ON CONFLICT (email) DO NOTHING
                """, name, email, passwords.encode(demoPassword), role);
    }

    private void seedAccount(String number, String email, String balance) {
        jdbc.update("""
                INSERT INTO accounts (account_number, user_id, balance, status, created_at)
                SELECT ?, id, ?, 'ACTIVE', now() FROM users WHERE email = ?
                ON CONFLICT (account_number) DO NOTHING
                """, number, new BigDecimal(balance), email);
    }
}
