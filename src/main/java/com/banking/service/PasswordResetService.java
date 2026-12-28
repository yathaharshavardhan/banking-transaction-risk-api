package com.banking.service;

import java.sql.Timestamp;
import java.time.Clock;
import java.time.Duration;
import java.util.Locale;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@ConditionalOnProperty(name = "banking.password-reset.enabled", havingValue = "true")
public class PasswordResetService {
    private static final Duration LIFETIME = Duration.ofMinutes(15);
    private static final Duration COOLDOWN = Duration.ofMinutes(1);

    private final JdbcTemplate jdbc;
    private final AccountEmail mail;
    private final Clock clock;

    public PasswordResetService(JdbcTemplate jdbc, AccountEmail mail, Clock clock) {
        this.jdbc = jdbc;
        this.mail = mail;
        this.clock = clock;
        mail.requireSender();
    }

    @Transactional
    public void request(String address) {
        String email = address.strip().toLowerCase(Locale.ROOT);
        var ids = jdbc.queryForList("SELECT id FROM users WHERE email = ? FOR UPDATE", Long.class, email);
        if (ids.isEmpty()) return;

        var now = clock.instant();
        var hourAgo = Timestamp.from(now.minus(Duration.ofHours(1)));
        String token = AccountEmail.newToken();
        int issued = jdbc.update("""
                INSERT INTO password_resets (user_id, token_hash, requested_at, expires_at, window_start, request_count)
                VALUES (?, ?, ?, ?, ?, 1)
                ON CONFLICT (user_id) DO UPDATE SET token_hash = EXCLUDED.token_hash,
                    requested_at = EXCLUDED.requested_at, expires_at = EXCLUDED.expires_at,
                    window_start = CASE WHEN password_resets.window_start <= ? THEN EXCLUDED.requested_at
                                        ELSE password_resets.window_start END,
                    request_count = CASE WHEN password_resets.window_start <= ? THEN 1
                                         ELSE password_resets.request_count + 1 END
                WHERE password_resets.requested_at <= ?
                  AND (password_resets.window_start <= ? OR password_resets.request_count < 5)
                """, ids.get(0), AccountEmail.hash(token), Timestamp.from(now), Timestamp.from(now.plus(LIFETIME)),
                Timestamp.from(now), hourAgo, hourAgo, Timestamp.from(now.minus(COOLDOWN)), hourAgo);
        if (issued == 1) {
            mail.send(email, "Reset your Banking Ledger password",
                    "Choose a new password with this one-time link. It expires in 15 minutes.",
                    "/#reset-password?token=" + token,
                    "If you did not request a password reset, you can ignore this email.");
        }
    }
}
