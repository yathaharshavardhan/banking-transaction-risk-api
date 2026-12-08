package com.banking.controller;

import com.banking.dto.response.AccountResponse;
import com.banking.dto.response.PageResponse;
import com.banking.dto.response.TopUpResponse;
import com.banking.service.AccountService;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.PositiveOrZero;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/accounts")
@SecurityRequirement(name = "bearerAuth")
public class AccountController {
    private final AccountService accounts;

    public AccountController(AccountService accounts) {
        this.accounts = accounts;
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public AccountResponse open(@AuthenticationPrincipal Jwt jwt) {
        return accounts.open(Long.parseLong(jwt.getSubject()));
    }

    @GetMapping("/me")
    public List<AccountResponse> list(@AuthenticationPrincipal Jwt jwt) {
        return accounts.list(Long.parseLong(jwt.getSubject()));
    }

    @GetMapping("/{id}")
    public AccountResponse get(@AuthenticationPrincipal Jwt jwt, @PathVariable @Positive long id) {
        return accounts.get(Long.parseLong(jwt.getSubject()), id);
    }

    @GetMapping("/{id}/funding")
    public PageResponse<TopUpResponse> funding(@AuthenticationPrincipal Jwt jwt, @PathVariable @Positive long id,
            @RequestParam(defaultValue = "0") @PositiveOrZero int page,
            @RequestParam(defaultValue = "20") @Positive @Max(100) int size) {
        return accounts.fundingHistory(Long.parseLong(jwt.getSubject()), id, page, size);
    }
}
