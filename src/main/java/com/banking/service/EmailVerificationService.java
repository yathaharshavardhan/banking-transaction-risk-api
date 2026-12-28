package com.banking.service;

import com.banking.exception.BankingException;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.env.Environment;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class EmailVerificationService {
    private static final Duration LIFETIME = Duration.ofMinutes(30);
    private static final Duration COOLDOWN = Duration.ofMinutes(1);
    private static final int INBOX_PAGE_SIZE = 20;

    private final JdbcTemplate jdbc;
    private final Clock clock;
    private final boolean enabled;
    private final boolean capture;
    private final AccountEmail email;

    public EmailVerificationService(JdbcTemplate jdbc, Clock clock, Environment environment,
            AccountEmail email,
            @Value("${banking.email-verification.enabled}") boolean enabled,
            @Value("${banking.email-verification.capture}") boolean capture) {
        this.jdbc = jdbc;
        this.clock = clock;
        this.enabled = enabled;
        this.capture = capture;
        this.email = email;
        if (capture && (!environment.matchesProfiles("staging") || environment.matchesProfiles("production"))) {
            throw new IllegalArgumentException("Email capture is restricted to staging");
        }
        if (enabled && !capture) email.requireSender();
    }

    @Transactional
    public String send(long userId) {
        requireEnabled();
        Map<String, Object> user = jdbc.queryForList("""
                SELECT email, email_verified_at FROM users WHERE id = ? FOR UPDATE
                """, userId).stream().findFirst().orElseThrow(() ->
                new BankingException(HttpStatus.UNAUTHORIZED, "Sign in again"));
        if (user.get("email_verified_at") != null) {
            return "Your email is already verified.";
        }

        var now = clock.instant();
        String token = AccountEmail.newToken();
        int issued = jdbc.update("""
                INSERT INTO email_verifications (user_id, token_hash, requested_at, expires_at, staging_token)
                VALUES (?, ?, ?, ?, ?)
                ON CONFLICT (user_id) DO UPDATE SET token_hash = EXCLUDED.token_hash,
                  requested_at = EXCLUDED.requested_at, expires_at = EXCLUDED.expires_at,
                  staging_token = EXCLUDED.staging_token
                WHERE email_verifications.requested_at <= ?
                """, userId, AccountEmail.hash(token), Timestamp.from(now), Timestamp.from(now.plus(LIFETIME)),
                capture ? token : null, Timestamp.from(now.minus(COOLDOWN)));
        if (issued == 0) {
            throw new BankingException(HttpStatus.TOO_MANY_REQUESTS, capture
                    ? "A staging link is already available to an admin. Wait one minute to create another."
                    : "Wait one minute before requesting another link.");
        }
        if (!capture) {
            email.send((String) user.get("email"), "Verify your Banking Ledger email",
                    "Confirm your email with this one-time link. It expires in 30 minutes.", linkPath(token),
                    "If you did not create a Banking Ledger sign-in, you can ignore this email.");
            return "Check your email for a verification link.";
        }
        return "Your link is ready in the admin’s staging inbox.";
    }

    @Transactional
    public void verify(String token) {
        requireEnabled();
        String digest = AccountEmail.hash(token);
        long userId = jdbc.queryForList("SELECT user_id FROM email_verifications WHERE token_hash = ?",
                Long.class, digest).stream().findFirst().orElseThrow(EmailVerificationService::invalidLink);
        // Take the same user lock as send, then recheck the token in case it was replaced or consumed.
        jdbc.queryForList("SELECT id FROM users WHERE id = ? FOR UPDATE", Long.class, userId);
        Timestamp now = Timestamp.from(clock.instant());
        int consumed = jdbc.update("DELETE FROM email_verifications WHERE user_id = ? AND token_hash = ? AND expires_at > ?",
                userId, digest, now);
        if (consumed == 0) {
            throw invalidLink();
        }
        jdbc.update("UPDATE users SET email_verified_at = ? WHERE id = ?", now, userId);
    }

    @Transactional(readOnly = true)
    public String capturedLink(String email) {
        requireInbox();
        return jdbc.queryForList("""
                SELECT v.staging_token FROM email_verifications v JOIN users u ON u.id = v.user_id
                WHERE u.email = ? AND v.expires_at > ? AND v.staging_token IS NOT NULL
                  AND u.email_verified_at IS NULL
                """, String.class, email.strip().toLowerCase(Locale.ROOT), Timestamp.from(clock.instant()))
                .stream().findFirst().map(EmailVerificationService::linkPath).orElseThrow(() ->
                        new BankingException(HttpStatus.NOT_FOUND, "No active verification email for this address"));
    }

    @Transactional(readOnly = true)
    public PendingPage pending(int page) {
        requireInbox();
        var rows = jdbc.query("""
                SELECT u.email, v.requested_at, v.expires_at
                FROM email_verifications v JOIN users u ON u.id = v.user_id
                WHERE v.expires_at > ? AND v.staging_token IS NOT NULL AND u.email_verified_at IS NULL
                ORDER BY v.requested_at DESC, v.user_id DESC
                LIMIT ? OFFSET ?
                """, (row, index) -> new PendingEmail(row.getString("email"),
                row.getTimestamp("requested_at").toInstant(), row.getTimestamp("expires_at").toInstant()),
                Timestamp.from(clock.instant()), INBOX_PAGE_SIZE + 1, (long) page * INBOX_PAGE_SIZE);
        boolean hasNext = rows.size() > INBOX_PAGE_SIZE;
        return new PendingPage(List.copyOf(rows.subList(0, Math.min(rows.size(), INBOX_PAGE_SIZE))), page, hasNext);
    }

    private void requireInbox() {
        requireEnabled();
        if (!capture) {
            throw new BankingException(HttpStatus.NOT_FOUND, "Verification inbox is unavailable");
        }
    }

    public record PendingEmail(String email, Instant requestedAt, Instant expiresAt) {}
    public record PendingPage(List<PendingEmail> content, int page, boolean hasNext) {}

    private void requireEnabled() {
        if (!enabled) {
            throw new BankingException(HttpStatus.NOT_FOUND, "Email verification is unavailable");
        }
    }

    private static String linkPath(String token) {
        return "/#verify-email?token=" + token;
    }

    private static BankingException invalidLink() {
        return new BankingException(HttpStatus.BAD_REQUEST, "This verification link is invalid or expired");
    }
}
