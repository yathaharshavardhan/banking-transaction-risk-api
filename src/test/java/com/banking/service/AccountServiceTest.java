package com.banking.service;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

import com.banking.entity.Account;
import com.banking.entity.User;
import com.banking.entity.enums.Role;
import com.banking.exception.AccountNotFoundException;
import com.banking.repository.AccountRepository;
import com.banking.repository.AccountTopUpRepository;
import com.banking.repository.UserRepository;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.util.ReflectionTestUtils;

class AccountServiceTest {
    private final AccountRepository accounts = mock(AccountRepository.class);
    private final JdbcTemplate jdbc = mock(JdbcTemplate.class);
    private final UserRepository users = mock(UserRepository.class);
    private final AccountService service = new AccountService(accounts, mock(AccountTopUpRepository.class), jdbc, users,
            Clock.systemUTC());

    @Test
    void opensZeroBalanceAccountUsingDatabaseSequence() {
        when(users.findById(1L)).thenReturn(Optional.of(new User("Alice", "alice@example.com", "hash",
                Role.CUSTOMER, Instant.now())));
        when(jdbc.queryForObject("select nextval('account_numbers')", Long.class)).thenReturn(42L);
        when(accounts.save(any(Account.class))).thenAnswer(call -> {
            Account account = call.getArgument(0);
            ReflectionTestUtils.setField(account, "id", 7L);
            assertThat(account.getUserId()).isEqualTo(1);
            return account;
        });
        var opened = service.open(1L);
        assertThat(opened.accountNumber()).isEqualTo("A42");
        assertThat(opened.balance()).isEqualByComparingTo("0.00");
        assertThat(opened.currency()).isEqualTo("INR");
    }

    @Test
    void readsOnlyAccountsOwnedByTheCaller() {
        Account account = new Account("A42", 1L, Instant.now());
        ReflectionTestUtils.setField(account, "id", 7L);
        when(accounts.findAllByUserIdOrderById(1L)).thenReturn(List.of(account));
        when(accounts.findByIdAndUserId(7L, 1L)).thenReturn(Optional.of(account));
        assertThat(service.list(1L)).containsExactly(service.get(1L, 7L));
        assertThatThrownBy(() -> service.get(2L, 7L)).isInstanceOf(AccountNotFoundException.class);
    }
}
