package com.banking.dto.response;

import com.banking.entity.AccountTopUp;
import com.banking.entity.enums.FundingKind;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

public record TopUpResponse(long id, UUID referenceId, long accountId, BigDecimal amount,
                            BigDecimal balanceAfter, String currency, Instant createdAt, FundingKind kind) {
    public static TopUpResponse from(AccountTopUp entry) {
        return new TopUpResponse(entry.getId(), entry.getReferenceId(), entry.getAccountId(), entry.getAmount(),
                entry.getBalanceAfter(), "INR", entry.getCreatedAt(), entry.getKind());
    }
}
