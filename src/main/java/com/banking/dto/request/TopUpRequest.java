package com.banking.dto.request;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import java.math.BigDecimal;
import java.util.UUID;

public record TopUpRequest(
        @NotNull @Positive @Digits(integer = 13, fraction = 2) @Schema(example = "1000.00") BigDecimal amount,
        @NotNull @Schema(description = "Client-generated UUID. Reuse it to retry the same request.") UUID idempotencyKey) {}
