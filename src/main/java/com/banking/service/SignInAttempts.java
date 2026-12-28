package com.banking.service;

import com.banking.exception.LoginFailure;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowCallbackHandler;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Service
@Transactional(propagation = Propagation.MANDATORY, noRollbackFor = LoginFailure.class)
public class SignInAttempts {
    private static final int LIMIT = 5;
    private static final Duration WINDOW = Duration.ofMinutes(10);
    private static final Duration COOLDOWN = Duration.ofMinutes(1);
    private final JdbcTemplate jdbc;
    private final Clock clock;

    public SignInAttempts(JdbcTemplate jdbc, Clock clock) {
        this.jdbc = jdbc;
        this.clock = clock;
    }

    // Serialize the check and password comparison even before the first failure has a row.
    public void check(String email) {
        jdbc.query("SELECT pg_advisory_xact_lock(hashtextextended(?, 0))",
                (RowCallbackHandler) row -> {}, "banking.sign-in:" + email);
        var attempts = jdbc.query("""
                SELECT window_start, blocked_until FROM sign_in_failures WHERE email_hash = ? FOR UPDATE
                """, (row, index) -> {
                    Timestamp until = row.getTimestamp("blocked_until");
                    return new Window(row.getTimestamp("window_start").toInstant(), until == null ? null : until.toInstant());
                }, AccountEmail.hash(email));
        if (attempts.isEmpty()) return;

        Window window = attempts.getFirst();
        Instant now = clock.instant();
        if (window.blockedUntil() != null && window.blockedUntil().isAfter(now)) {
            Duration remaining = Duration.between(now, window.blockedUntil());
            throw new LoginFailure(remaining.toSeconds() + (remaining.getNano() == 0 ? 0 : 1));
        }
        if (window.blockedUntil() != null || !window.start().plus(WINDOW).isAfter(now)) {
            clear(email);
        }
    }

    private record Window(Instant start, Instant blockedUntil) {}

    public LoginFailure failure(String email) {
        Instant now = clock.instant();
        // Bound cleanup work even when many unknown addresses have been submitted.
        jdbc.update("""
                DELETE FROM sign_in_failures WHERE email_hash IN (
                    SELECT email_hash FROM sign_in_failures WHERE window_start <= ?
                    AND (blocked_until IS NULL OR blocked_until <= ?)
                    ORDER BY window_start LIMIT 32 FOR UPDATE SKIP LOCKED
                )
                """, Timestamp.from(now.minus(WINDOW)), Timestamp.from(now));
        int failures = jdbc.queryForObject("""
                INSERT INTO sign_in_failures (email_hash, failure_count, window_start) VALUES (?, 1, ?)
                ON CONFLICT (email_hash) DO UPDATE SET failure_count = sign_in_failures.failure_count + 1,
                    blocked_until = CASE WHEN sign_in_failures.failure_count + 1 >= ? THEN CAST(? AS TIMESTAMPTZ) END
                RETURNING failure_count
                """, Integer.class, AccountEmail.hash(email), Timestamp.from(now), LIMIT, Timestamp.from(now.plus(COOLDOWN)));
        return failures >= LIMIT ? new LoginFailure(COOLDOWN.toSeconds()) : new LoginFailure();
    }

    public void clear(String email) {
        jdbc.update("DELETE FROM sign_in_failures WHERE email_hash = ?", AccountEmail.hash(email));
    }
}
