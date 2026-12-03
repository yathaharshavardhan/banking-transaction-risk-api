package com.banking.dto.response;

import com.banking.entity.enums.AccountStatus;
import java.math.BigDecimal;
import java.time.Instant;

public record AccountResponse(long id, String accountNumber, BigDecimal balance, String currency,
                              AccountStatus status, Instant createdAt) {}
