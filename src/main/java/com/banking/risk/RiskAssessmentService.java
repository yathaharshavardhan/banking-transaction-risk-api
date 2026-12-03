package com.banking.risk;

import com.banking.entity.enums.RiskLevel;
import java.util.ArrayList;
import java.util.List;
import org.springframework.stereotype.Service;

@Service
public class RiskAssessmentService {
    private final List<RiskRule> rules;

    public RiskAssessmentService(List<RiskRule> rules) {
        this.rules = List.copyOf(rules);
    }

    public RiskAssessment assess(RiskContext context) {
        int score = 0;
        List<String> triggeredRules = new ArrayList<>();
        for (RiskRule rule : rules) {
            int points = rule.evaluate(context);
            if (points > 0) {
                score += points;
                triggeredRules.add(rule.getClass().getSimpleName());
            }
        }
        RiskLevel level = RiskLevel.LOW;
        if (score >= 60) {
            level = RiskLevel.HIGH;
        } else if (score >= 30) {
            level = RiskLevel.MEDIUM;
        }
        return new RiskAssessment(score, level, String.join(", ", triggeredRules));
    }
}
