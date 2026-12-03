package com.banking.service;

import com.banking.dto.request.ReviewRequest;
import com.banking.dto.response.PageResponse;
import com.banking.dto.response.RiskAlertResponse;
import com.banking.entity.RiskAlert;
import com.banking.entity.enums.ReviewStatus;
import com.banking.exception.BankingException;
import com.banking.repository.RiskAlertRepository;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class AdminRiskService {
    private final RiskAlertRepository alerts;

    public AdminRiskService(RiskAlertRepository alerts) {
        this.alerts = alerts;
    }

    @Transactional(readOnly = true)
    public PageResponse<RiskAlertResponse> list(int page, int size) {
        var pageable = PageRequest.of(page, size, Sort.by(Sort.Direction.DESC, "createdAt", "id"));
        return PageResponse.from(alerts.findAll(pageable).map(AdminRiskService::response));
    }

    @Transactional
    public RiskAlertResponse review(long id, ReviewRequest.Decision decision) {
        RiskAlert alert = alerts.lockById(id)
                .orElseThrow(() -> new BankingException(HttpStatus.NOT_FOUND, "Risk alert not found"));
        ReviewStatus status = ReviewStatus.valueOf(decision.name());
        if (alert.getReviewStatus() != ReviewStatus.PENDING_REVIEW && alert.getReviewStatus() != status) {
            throw new BankingException(HttpStatus.CONFLICT, "Risk alert was already reviewed");
        }
        alert.review(status);
        return response(alert);
    }

    private static RiskAlertResponse response(RiskAlert alert) {
        return new RiskAlertResponse(alert.getId(), alert.getTransaction().getId(), alert.getTransaction().getReferenceId(),
                alert.getTransaction().getStatus(), alert.getRiskScore(), alert.getRiskLevel(), alert.getReason(),
                alert.getReviewStatus(), alert.getCreatedAt());
    }
}
