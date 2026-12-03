package com.banking.dto.response;

import com.banking.entity.enums.ReviewStatus;
import com.banking.entity.enums.RiskLevel;
import com.banking.entity.enums.TransactionStatus;
import java.time.Instant;

public record RiskAlertResponse(long id, long transactionId, String referenceId, TransactionStatus transactionStatus,
                                int riskScore, RiskLevel riskLevel, String reason, ReviewStatus reviewStatus,
                                Instant createdAt) {}
