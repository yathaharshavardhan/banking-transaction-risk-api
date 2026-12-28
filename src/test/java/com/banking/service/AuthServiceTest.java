package com.banking.service;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

import com.banking.dto.request.LoginRequest;
import com.banking.dto.request.RegisterRequest;
import com.banking.dto.response.LoginResponse;
import com.banking.entity.User;
import com.banking.entity.enums.Role;
import com.banking.exception.BankingException;
import com.banking.exception.LoginFailure;
import com.banking.repository.UserRepository;
import com.banking.security.JwtTokens;
import java.time.Clock;
import java.time.Instant;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.util.ReflectionTestUtils;

class AuthServiceTest {
    private final UserRepository users = mock(UserRepository.class);
    private final PasswordEncoder passwords = mock(PasswordEncoder.class);
    private final JwtTokens tokens = mock(JwtTokens.class);
    private final SignInAttempts attempts = mock(SignInAttempts.class);
    private final AuthService service = new AuthService(users, passwords, tokens, Clock.systemUTC(), attempts, false, false);

    @Test
    void registersNormalizedCustomerUsingPasswordHash() {
        when(passwords.encode("Password123")).thenReturn("hash");
        when(users.saveAndFlush(any(User.class))).thenAnswer(call -> {
            User user = call.getArgument(0);
            ReflectionTestUtils.setField(user, "id", 1L);
            assertThat(user.getPasswordHash()).isEqualTo("hash");
            assertThat(ReflectionTestUtils.getField(user, "welcomeCreditPending")).isEqualTo(false);
            return user;
        });
        var result = service.register(new RegisterRequest(" Alice ", "ALICE@example.com", "Password123"));
        assertThat(result.email()).isEqualTo("alice@example.com");
        assertThat(result.name()).isEqualTo("Alice");
        assertThat(result.role()).isEqualTo(Role.CUSTOMER);
    }

    @Test
    void enrollsNewCustomersWhenWelcomeCreditIsEnabled() {
        var enabledService = new AuthService(users, passwords, tokens, Clock.systemUTC(), attempts, true, false);
        when(users.saveAndFlush(any(User.class))).thenAnswer(call -> {
            User user = call.getArgument(0);
            ReflectionTestUtils.setField(user, "id", 1L);
            assertThat(ReflectionTestUtils.getField(user, "welcomeCreditPending")).isEqualTo(true);
            return user;
        });
        enabledService.register(new RegisterRequest("Alice", "alice@example.com", "Password123"));
    }

    @Test
    void rejectsDuplicateEmailAndPasswordsOverBcryptByteLimit() {
        when(users.saveAndFlush(any(User.class))).thenThrow(new DataIntegrityViolationException("duplicate"));
        assertThatThrownBy(() -> service.register(new RegisterRequest("Alice", "alice@example.com", "Password123")))
                .isInstanceOf(BankingException.class).hasMessageContaining("already registered");
        assertThatThrownBy(() -> service.register(new RegisterRequest("Alice", "alice@example.com", "₹".repeat(25))))
                .isInstanceOf(BankingException.class).hasMessageContaining("UTF-8");
    }

    @Test
    void issuesTokenOnlyAfterPasswordVerification() {
        User user = new User("Alice", "alice@example.com", "hash", Role.CUSTOMER, Instant.now());
        when(users.findByEmail("alice@example.com")).thenReturn(Optional.of(user));
        when(passwords.matches("Password123", "hash")).thenReturn(true);
        when(attempts.failure("alice@example.com")).thenReturn(new LoginFailure());
        var token = new LoginResponse("token", "Bearer", 1800);
        when(tokens.issue(user)).thenReturn(token);
        assertThat(service.login(new LoginRequest("ALICE@example.com", "Password123"))).isEqualTo(token);
        assertThatThrownBy(() -> service.login(new LoginRequest("alice@example.com", "Wrong123")))
                .isInstanceOf(BankingException.class).hasMessage("Invalid email or password");
        verify(tokens, times(1)).issue(user);
    }
}
