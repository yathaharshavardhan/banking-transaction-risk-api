package com.banking.dto.response;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

public record TopUpResponse(long id, UUID referenceId, long accountId, BigDecimal amount,
                            BigDecimal balanceAfter, String currency, Instant createdAt) {}
