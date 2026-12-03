package com.banking.controller;

import com.banking.dto.request.TopUpRequest;
import com.banking.dto.response.PageResponse;
import com.banking.dto.response.TopUpResponse;
import com.banking.service.TopUpService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.PositiveOrZero;
import org.springframework.context.annotation.Profile;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@Profile("demo")
@RequestMapping("/api/accounts/{id}/top-ups")
@SecurityRequirement(name = "bearerAuth")
public class TopUpController {
    private final TopUpService topUps;

    public TopUpController(TopUpService topUps) {
        this.topUps = topUps;
    }

    @PostMapping
    @Operation(summary = "Add simulated INR funds to your account (demo only)")
    public TopUpResponse topUp(@AuthenticationPrincipal Jwt jwt, @PathVariable @Positive long id,
                              @Valid @RequestBody TopUpRequest request) {
        return topUps.topUp(Long.parseLong(jwt.getSubject()), id, request);
    }

    @GetMapping
    @Operation(summary = "List simulated top-ups for your account (demo only)")
    public PageResponse<TopUpResponse> history(@AuthenticationPrincipal Jwt jwt, @PathVariable @Positive long id,
            @RequestParam(defaultValue = "0") @PositiveOrZero int page,
            @RequestParam(defaultValue = "20") @Positive @Max(100) int size) {
        return topUps.history(Long.parseLong(jwt.getSubject()), id, page, size);
    }
}
