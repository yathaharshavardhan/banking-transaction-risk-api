package com.banking.risk;

public interface RiskRule {
    int evaluate(RiskContext context);
}
