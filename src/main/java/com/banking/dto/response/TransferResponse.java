package com.banking.dto.response;

import com.banking.entity.enums.TransactionStatus;
import java.math.BigDecimal;
import java.time.Instant;

public record TransferResponse(long id, String referenceId, long sourceAccountId, String sourceAccountNumber,
                               long targetAccountId, String receiverAccountNumber, BigDecimal amount,
                               String currency, TransactionStatus status, String description, Instant createdAt) {}
