package com.banking.config;

import java.math.BigDecimal;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.context.annotation.Profile;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

@Component
@Profile("demo")
public class DemoData implements ApplicationRunner {
    private final JdbcTemplate jdbc;
    private final PasswordEncoder passwords;

    public DemoData(JdbcTemplate jdbc, PasswordEncoder passwords) {
        this.jdbc = jdbc;
        this.passwords = passwords;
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
                """, name, email, passwords.encode("BankingDemo123!"), role);
    }

    private void seedAccount(String number, String email, String balance) {
        jdbc.update("""
                INSERT INTO accounts (account_number, user_id, balance, status, created_at)
                SELECT ?, id, ?, 'ACTIVE', now() FROM users WHERE email = ?
                ON CONFLICT (account_number) DO NOTHING
                """, number, new BigDecimal(balance), email);
    }
}
