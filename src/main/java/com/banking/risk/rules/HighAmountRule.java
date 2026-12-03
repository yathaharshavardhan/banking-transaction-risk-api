package com.banking.risk.rules;

import com.banking.risk.RiskContext;
import com.banking.risk.RiskRule;
import java.math.BigDecimal;
import org.springframework.stereotype.Component;

@Component
public class HighAmountRule implements RiskRule {
    private static final BigDecimal THRESHOLD = new BigDecimal("50000.00");

    @Override
    public int evaluate(RiskContext context) {
        return context.amount().compareTo(THRESHOLD) > 0 ? 30 : 0;
    }
}
