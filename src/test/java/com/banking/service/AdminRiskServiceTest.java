package com.banking.service;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

import com.banking.dto.request.ReviewRequest.Decision;
import com.banking.entity.RiskAlert;
import com.banking.entity.Transaction;
import com.banking.entity.enums.ReviewStatus;
import com.banking.entity.enums.RiskLevel;
import com.banking.entity.enums.TransactionStatus;
import com.banking.exception.BankingException;
import com.banking.repository.RiskAlertRepository;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;
import org.springframework.test.util.ReflectionTestUtils;

class AdminRiskServiceTest {
    private final RiskAlertRepository alerts = mock(RiskAlertRepository.class);
    private final AdminRiskService service = new AdminRiskService(alerts);

    @Test
    void listsAlertsAsDtos() {
        RiskAlert alert = alert();
        when(alerts.findAll(any(Pageable.class))).thenReturn(new PageImpl<>(List.of(alert)));
        assertThat(service.list(0, 20).content()).singleElement().satisfies(result -> {
            assertThat(result.riskScore()).isEqualTo(70);
            assertThat(result.transactionStatus()).isEqualTo(TransactionStatus.BLOCKED);
        });
    }

    @Test
    void finalizesReviewWithoutChangingTransactionStatus() {
        RiskAlert alert = alert();
        when(alerts.lockById(1L)).thenReturn(Optional.of(alert));
        var reviewed = service.review(1, Decision.REJECTED);
        assertThat(reviewed.reviewStatus()).isEqualTo(ReviewStatus.REJECTED);
        assertThat(reviewed.transactionStatus()).isEqualTo(TransactionStatus.BLOCKED);
        assertThat(service.review(1, Decision.REJECTED)).isEqualTo(reviewed);
        assertThatThrownBy(() -> service.review(1, Decision.APPROVED)).isInstanceOf(BankingException.class);
    }

    private static RiskAlert alert() {
        var tx = mock(Transaction.class);
        when(tx.getId()).thenReturn(3L);
        when(tx.getStatus()).thenReturn(TransactionStatus.BLOCKED);
        RiskAlert alert = new RiskAlert(tx, 70, RiskLevel.HIGH, "Triggered rules", Instant.now());
        ReflectionTestUtils.setField(alert, "id", 1L);
        return alert;
    }
}
