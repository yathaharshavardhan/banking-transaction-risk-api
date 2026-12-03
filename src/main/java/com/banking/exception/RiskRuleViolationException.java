package com.banking.exception;

import org.springframework.http.HttpStatus;

public class RiskRuleViolationException extends BankingException {
    private final String referenceId;

    public RiskRuleViolationException(String referenceId) {
        super(HttpStatus.UNPROCESSABLE_ENTITY, "Transfer blocked by risk rules");
        this.referenceId = referenceId;
    }

    public String getReferenceId() {
        return referenceId;
    }
}
