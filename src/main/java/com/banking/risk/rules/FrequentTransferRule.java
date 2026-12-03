package com.banking.risk.rules;

import com.banking.risk.RiskContext;
import com.banking.risk.RiskRule;
import org.springframework.stereotype.Component;

@Component
public class FrequentTransferRule implements RiskRule {
    @Override
    public int evaluate(RiskContext context) {
        return context.recentTransfers() >= 3 ? 25 : 0;
    }
}
