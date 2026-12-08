package com.banking.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

import com.banking.controller.TopUpController;
import com.banking.dto.request.TopUpRequest;
import com.banking.entity.Account;
import com.banking.entity.AccountTopUp;
import com.banking.entity.enums.AccountStatus;
import com.banking.exception.AccountNotFoundException;
import com.banking.exception.BankingException;
import com.banking.repository.AccountRepository;
import com.banking.repository.AccountTopUpRepository;
import com.banking.repository.IdempotencyLock;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.data.domain.PageImpl;
import org.springframework.test.util.ReflectionTestUtils;

class TopUpServiceTest {
    private static final Instant NOW = Instant.parse("2026-01-01T00:00:00Z");
    private final AccountRepository accounts = mock(AccountRepository.class);
    private final AccountTopUpRepository topUps = mock(AccountTopUpRepository.class);
    private final IdempotencyLock lock = mock(IdempotencyLock.class);
    private final TopUpService service = new TopUpService(accounts, topUps, lock, Clock.fixed(NOW, ZoneOffset.UTC));
    private final UUID key = UUID.randomUUID();

    @Test
    void recordsBalanceAfterCredit() {
        Account account = ownedAccount();
        when(topUps.save(any(AccountTopUp.class))).thenAnswer(invocation -> {
            AccountTopUp entry = invocation.getArgument(0);
            ReflectionTestUtils.setField(entry, "id", 8L);
            return entry;
        });

        var receipt = service.topUp(12L, 5L, request());
        assertThat(receipt.id()).isEqualTo(8L);
        assertThat(receipt.referenceId()).isEqualTo(key);
        assertThat(receipt.balanceAfter()).isEqualByComparingTo("12.50");
        assertThat(account.getBalance()).isEqualByComparingTo("12.50");
        var order = inOrder(lock, accounts);
        order.verify(lock).acquireTopUp(key);
        order.verify(accounts).lockOwnedAccount(5L, 12L);
    }

    @Test
    void rejectsFrozenAccountAndOverflow() {
        Account account = ownedAccount();
        ReflectionTestUtils.setField(account, "status", AccountStatus.FROZEN);
        assertThatThrownBy(() -> service.topUp(12L, 5L, request()))
                .isInstanceOf(BankingException.class).hasMessageContaining("must be active");
        ReflectionTestUtils.setField(account, "status", AccountStatus.ACTIVE);
        account.credit(new BigDecimal("9999999999999.99"));
        assertThatThrownBy(() -> service.topUp(12L, 5L, request()))
                .isInstanceOf(BankingException.class).hasMessageContaining("balance would exceed");
        assertThat(account.getBalance()).isEqualByComparingTo("9999999999999.99");
        verify(topUps, never()).save(any());
    }

    @Test
    void mapsHistoryForAccountOwnerOnly() {
        ownedAccount();
        var entry = new AccountTopUp(key, 5L, new BigDecimal("12.50"), new BigDecimal("12.50"), NOW);
        ReflectionTestUtils.setField(entry, "id", 8L);
        when(topUps.findByAccountIdAndKind(eq(5L), eq(entry.getKind()), any()))
                .thenReturn(new PageImpl<>(List.of(entry)));
        assertThat(service.history(12L, 5L, 0, 20).content()).singleElement()
                .satisfies(receipt -> assertThat(receipt.referenceId()).isEqualTo(key));
        assertThatThrownBy(() -> service.history(99L, 5L, 0, 20)).isInstanceOf(AccountNotFoundException.class);
    }

    @Test
    void registersNeitherFundingComponentOutsideDemoProfile() {
        new ApplicationContextRunner().withUserConfiguration(TopUpController.class, TopUpService.class)
                .run(context -> assertThat(context).doesNotHaveBean(TopUpController.class)
                        .doesNotHaveBean(TopUpService.class));
    }

    private Account ownedAccount() {
        Account account = new Account("A5", 12L, NOW);
        when(accounts.existsByIdAndUserId(5L, 12L)).thenReturn(true);
        when(accounts.lockOwnedAccount(5L, 12L)).thenReturn(Optional.of(account));
        return account;
    }

    private TopUpRequest request() {
        return new TopUpRequest(new BigDecimal("12.50"), key);
    }
}
