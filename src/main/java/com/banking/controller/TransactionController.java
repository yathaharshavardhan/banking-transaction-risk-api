package com.banking.controller;

import com.banking.dto.request.TransferRequest;
import com.banking.dto.response.PageResponse;
import com.banking.dto.response.TransferResponse;
import com.banking.entity.enums.TransactionStatus;
import com.banking.exception.RiskRuleViolationException;
import com.banking.service.TransactionService;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.PositiveOrZero;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/transactions")
@SecurityRequirement(name = "bearerAuth")
public class TransactionController {
    private final TransactionService transactions;

    public TransactionController(TransactionService transactions) {
        this.transactions = transactions;
    }

    @PostMapping("/transfer")
    public TransferResponse transfer(@AuthenticationPrincipal Jwt jwt, @Valid @RequestBody TransferRequest request) {
        TransferResponse transfer = transactions.transfer(Long.parseLong(jwt.getSubject()), request);
        // Translate the result only after the transactional service has committed the audit records.
        if (transfer.status() == TransactionStatus.BLOCKED) {
            throw new RiskRuleViolationException(transfer.referenceId());
        }
        return transfer;
    }

    @GetMapping("/{id}")
    public TransferResponse get(@AuthenticationPrincipal Jwt jwt, @PathVariable @Positive long id) {
        return transactions.get(Long.parseLong(jwt.getSubject()), id);
    }

    @GetMapping("/history")
    public PageResponse<TransferResponse> history(@AuthenticationPrincipal Jwt jwt,
            @RequestParam(defaultValue = "0") @PositiveOrZero int page,
            @RequestParam(defaultValue = "20") @Positive @Max(100) int size) {
        return transactions.history(Long.parseLong(jwt.getSubject()), page, size);
    }
}
