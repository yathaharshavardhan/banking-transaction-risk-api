package com.banking.service;

import com.banking.dto.request.LoginRequest;
import com.banking.dto.request.RegisterRequest;
import com.banking.dto.response.LoginResponse;
import com.banking.dto.response.UserResponse;
import com.banking.entity.User;
import com.banking.entity.enums.Role;
import com.banking.exception.BankingException;
import com.banking.exception.LoginFailure;
import com.banking.repository.UserRepository;
import com.banking.security.JwtTokens;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.util.Locale;
import java.util.UUID;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class AuthService {
    private static final int MAX_BCRYPT_BYTES = 72;

    private final UserRepository users;
    private final PasswordEncoder passwords;
    private final JwtTokens tokens;
    private final Clock clock;
    private final boolean welcomeCreditEnabled;
    private final boolean emailVerificationEnabled;
    private final String dummyPasswordHash;
    private final SignInAttempts attempts;

    public AuthService(UserRepository users, PasswordEncoder passwords, JwtTokens tokens, Clock clock, SignInAttempts attempts,
                       @Value("${banking.welcome-credit.enabled}") boolean welcomeCreditEnabled,
                       @Value("${banking.email-verification.enabled}") boolean emailVerificationEnabled) {
        this.users = users;
        this.passwords = passwords;
        this.tokens = tokens;
        this.clock = clock;
        this.attempts = attempts;
        this.welcomeCreditEnabled = welcomeCreditEnabled;
        this.emailVerificationEnabled = emailVerificationEnabled;
        this.dummyPasswordHash = passwords.encode(UUID.randomUUID().toString());
    }

    @Transactional
    public UserResponse register(RegisterRequest request) {
        String email = normalize(request.email());
        validatePasswordBytes(request.password());
        if (email.length() > 150) {
            throw new BankingException(HttpStatus.BAD_REQUEST, "Normalized email must use at most 150 characters");
        }
        User user = new User(request.name().strip(), email, passwords.encode(request.password()), Role.CUSTOMER, clock.instant());
        if (welcomeCreditEnabled) {
            user.markEligibleForWelcomeCredit();
        }
        if (emailVerificationEnabled) {
            user.requireEmailVerification();
        }
        try {
            User registered = users.saveAndFlush(user);
            return new UserResponse(registered.getId(), registered.getName(), registered.getEmail(), registered.getRole());
        } catch (DataIntegrityViolationException exception) {
            throw new BankingException(HttpStatus.CONFLICT, "Email is already registered");
        }
    }

    // Failed password checks must commit their counter even though the API returns an error.
    @Transactional(noRollbackFor = LoginFailure.class)
    public LoginResponse login(LoginRequest request) {
        String email = normalize(request.email());
        attempts.check(email);
        User user = users.findByEmail(email).orElse(null);
        String hash = user == null ? dummyPasswordHash : user.getPasswordHash();
        if (passwordTooLong(request.password()) || !passwords.matches(request.password(), hash) || user == null) {
            throw attempts.failure(email);
        }
        attempts.clear(email);
        return tokens.issue(user);
    }

    @Transactional(readOnly = true)
    public User currentUser(long userId) {
        return users.findById(userId).orElseThrow(() ->
                new BankingException(HttpStatus.UNAUTHORIZED, "Sign in again"));
    }

    static String normalize(String email) {
        return email.strip().toLowerCase(Locale.ROOT);
    }

    static void validatePasswordBytes(String password) {
        if (passwordTooLong(password)) {
            throw new BankingException(HttpStatus.BAD_REQUEST, "Password must use at most 72 UTF-8 bytes");
        }
    }

    private static boolean passwordTooLong(String password) {
        return password.getBytes(StandardCharsets.UTF_8).length > MAX_BCRYPT_BYTES;
    }
}
