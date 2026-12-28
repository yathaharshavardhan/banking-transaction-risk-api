package com.banking.service;

import com.banking.exception.BankingException;
import com.banking.exception.LoginFailure;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Service
public class AccountSecurityService {
    private final JdbcTemplate jdbc;
    private final PasswordEncoder passwords;
    private final SignInAttempts attempts;

    public AccountSecurityService(JdbcTemplate jdbc, PasswordEncoder passwords, SignInAttempts attempts) {
        this.jdbc = jdbc;
        this.passwords = passwords;
        this.attempts = attempts;
    }

    @Transactional
    public void signOutEverywhere(long userId, long sessionVersion) {
        int updated = jdbc.update("""
                UPDATE users SET session_version = session_version + 1
                WHERE id = ? AND session_version = ?
                """, userId, sessionVersion);
        if (updated != 1) throw expiredSession();
    }

    @Transactional(noRollbackFor = LoginFailure.class)
    public void changePassword(long userId, long sessionVersion, String email, String current, String replacement) {
        AuthService.validatePasswordBytes(current);
        AuthService.validatePasswordBytes(replacement);
        attempts.check(email);
        // Recheck the session under the same user lock used by password recovery.
        String hash = jdbc.queryForList("""
                SELECT password_hash FROM users WHERE id = ? AND session_version = ? FOR UPDATE
                """, String.class, userId, sessionVersion).stream().findFirst()
                .orElseThrow(AccountSecurityService::expiredSession);
        if (!passwords.matches(current, hash)) {
            throw attempts.failure(email).forPasswordChange();
        }
        if (current.equals(replacement)) {
            throw new BankingException(HttpStatus.BAD_REQUEST, "Choose a different new password.");
        }
        jdbc.update("DELETE FROM password_resets WHERE user_id = ?", userId);
        replacePassword(userId, replacement);
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public void replacePassword(long userId, String password) {
        String email = jdbc.queryForObject("""
                UPDATE users SET password_hash = ?, session_version = session_version + 1 WHERE id = ?
                RETURNING email
                """, String.class, passwords.encode(password), userId);
        attempts.clear(email);
    }

    private static BankingException expiredSession() {
        return new BankingException(HttpStatus.UNAUTHORIZED, "Your session expired. Sign in again.");
    }
}
