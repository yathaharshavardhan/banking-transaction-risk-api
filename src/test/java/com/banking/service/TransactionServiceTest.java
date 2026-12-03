package com.banking.service;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import com.banking.dto.request.TransferRequest;
import com.banking.entity.Account;
import com.banking.entity.RiskAlert;
import com.banking.entity.Transaction;
import com.banking.entity.enums.RiskLevel;
import com.banking.entity.enums.TransactionStatus;
import com.banking.exception.DuplicateTransactionException;
import com.banking.repository.*;
import com.banking.risk.RiskAssessment;
import com.banking.risk.RiskAssessmentService;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.data.domain.PageImpl;
import org.springframework.test.util.ReflectionTestUtils;

class TransactionServiceTest {
    private final AccountRepository accounts = mock(AccountRepository.class);
    private final TransactionRepository transactions = mock(TransactionRepository.class);
    private final RiskAlertRepository alerts = mock(RiskAlertRepository.class);
    private final IdempotencyLock lock = mock(IdempotencyLock.class);
    private final RiskAssessmentService risk = mock(RiskAssessmentService.class);
    private final TransactionService service = new TransactionService(accounts, transactions, alerts, lock, risk, Clock.systemUTC());
    private final UUID key = UUID.randomUUID();
    private final Account source = account(1L, 10L);
    private final Account target = account(2L, 20L);

    @BeforeEach
    void setup() {
        source.credit(new BigDecimal("100.00"));
    }

    @Test
    void flagsAndSettlesMediumRiskTransfer() {
        stubNewTransfer(RiskLevel.MEDIUM, 35);
        assertThat(service.transfer(10, request("10.00")).status()).isEqualTo(TransactionStatus.FLAGGED);
        assertThat(source.getBalance()).isEqualByComparingTo("90.00");
        assertThat(target.getBalance()).isEqualByComparingTo("10.00");
        verify(alerts).save(argThat((RiskAlert alert) -> alert.getRiskScore() == 35));
        var order = inOrder(lock, accounts);
        order.verify(lock).acquire(key);
        order.verify(accounts).lockForTransfer(1, 2);
    }

    @Test
    void returnsBlockedOutcomeWithoutMovingMoney() {
        stubNewTransfer(RiskLevel.HIGH, 70);
        assertThat(service.transfer(10, request("10.00")).status()).isEqualTo(TransactionStatus.BLOCKED);
        assertThat(source.getBalance()).isEqualByComparingTo("100.00");
        assertThat(target.getBalance()).isEqualByComparingTo("0.00");
        verify(alerts).save(argThat((RiskAlert alert) -> alert.getRiskLevel() == RiskLevel.HIGH));
    }

    @Test
    void replaysOnlyMatchingRequestFromOriginalCustomer() {
        when(transactions.findByReferenceId(key.toString())).thenReturn(Optional.of(existing()));
        assertThat(service.transfer(10, request("10.0")).id()).isEqualTo(3L);
        assertThatThrownBy(() -> service.transfer(10, request("11.00"))).isInstanceOf(DuplicateTransactionException.class);
        assertThatThrownBy(() -> service.transfer(20, request("10.00"))).isInstanceOf(DuplicateTransactionException.class);
        verifyNoInteractions(accounts, risk, alerts);
    }

    @Test
    void mapsVisibleTransactionAndHistory() {
        Transaction transaction = existing();
        when(transactions.findVisibleById(eq(3L), eq(10L), any())).thenReturn(Optional.of(transaction));
        when(transactions.findVisibleHistory(eq(10L), any(), any())).thenReturn(new PageImpl<>(List.of(transaction)));
        assertThat(service.history(10, 0, 20).content()).containsExactly(service.get(10, 3L));
    }

    private void stubNewTransfer(RiskLevel level, int score) {
        when(accounts.existsByIdAndUserId(1, 10)).thenReturn(true);
        when(accounts.findIdByAccountNumber("A2")).thenReturn(Optional.of(2L));
        when(accounts.lockForTransfer(1, 2)).thenReturn(List.of(source, target));
        when(risk.assess(any())).thenReturn(new RiskAssessment(score, level, "Rule"));
        when(transactions.save(any(Transaction.class))).thenAnswer(call -> {
            Transaction transaction = call.getArgument(0);
            ReflectionTestUtils.setField(transaction, "id", 3L);
            return transaction;
        });
    }

    private TransferRequest request(String amount) {
        return new TransferRequest(1L, "A2", new BigDecimal(amount), null, key);
    }

    private Transaction existing() {
        Transaction transaction = new Transaction(key.toString(), source, target, new BigDecimal("10.00"),
                TransactionStatus.SUCCESS, null, Instant.now());
        ReflectionTestUtils.setField(transaction, "id", 3L);
        return transaction;
    }

    private static Account account(long id, long owner) {
        Account account = new Account("A" + id, owner, Instant.now());
        ReflectionTestUtils.setField(account, "id", id);
        return account;
    }
}
