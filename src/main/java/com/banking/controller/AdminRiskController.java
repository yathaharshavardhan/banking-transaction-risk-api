package com.banking.controller;

import com.banking.dto.request.ReviewRequest;
import com.banking.dto.response.PageResponse;
import com.banking.dto.response.RiskAlertResponse;
import com.banking.service.AdminRiskService;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.PositiveOrZero;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/admin/risk/alerts")
@SecurityRequirement(name = "bearerAuth")
public class AdminRiskController {
    private final AdminRiskService risk;

    public AdminRiskController(AdminRiskService risk) {
        this.risk = risk;
    }

    @GetMapping
    public PageResponse<RiskAlertResponse> list(
            @RequestParam(defaultValue = "0") @PositiveOrZero int page,
            @RequestParam(defaultValue = "20") @Positive @Max(100) int size) {
        return risk.list(page, size);
    }

    @PatchMapping("/{id}")
    public RiskAlertResponse review(@PathVariable @Positive long id, @Valid @RequestBody ReviewRequest request) {
        return risk.review(id, request.reviewStatus());
    }
}
