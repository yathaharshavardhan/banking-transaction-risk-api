package com.banking.dto.request;

import jakarta.validation.constraints.NotNull;

public record ReviewRequest(@NotNull Decision reviewStatus) {
    public enum Decision { APPROVED, REJECTED }
}
