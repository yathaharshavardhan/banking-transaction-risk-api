package com.banking.risk;

import static org.assertj.core.api.Assertions.assertThat;

import com.banking.entity.enums.RiskLevel;
import com.banking.risk.rules.FrequentTransferRule;
import com.banking.risk.rules.HighAmountRule;
import com.banking.risk.rules.NewBeneficiaryRule;
import java.math.BigDecimal;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class RiskAssessmentServiceTest {
    private final List<RiskRule> rules = List.of(new HighAmountRule(), new FrequentTransferRule(), new NewBeneficiaryRule());
    private final RiskAssessmentService service = new RiskAssessmentService(rules);

    @Test
    void appliesIndividualRuleBoundaries() {
        assertThat(rules.get(0).evaluate(context("50000.00", 0, true))).isZero();
        assertThat(rules.get(0).evaluate(context("50000.01", 0, true))).isEqualTo(30);
        assertThat(rules.get(1).evaluate(context("1.00", 2, true))).isZero();
        assertThat(rules.get(1).evaluate(context("1.00", 3, true))).isEqualTo(25);
        assertThat(rules.get(2).evaluate(context("1.00", 0, true))).isZero();
        assertThat(rules.get(2).evaluate(context("1.00", 0, false))).isEqualTo(15);
    }

    @ParameterizedTest
    @CsvSource({"0, LOW", "29, LOW", "30, MEDIUM", "59, MEDIUM", "60, HIGH", "70, HIGH"})
    void classifiesScores(int score, RiskLevel expected) {
        var assessor = new RiskAssessmentService(List.of(context -> score));
        assertThat(assessor.assess(context("1.00", 0, true)).level()).isEqualTo(expected);
    }

    @Test
    void reportsAllTriggeredRules() {
        assertThat(service.assess(context("50000.01", 3, false)))
                .isEqualTo(new RiskAssessment(70, RiskLevel.HIGH,
                        "HighAmountRule, FrequentTransferRule, NewBeneficiaryRule"));
    }

    private static RiskContext context(String amount, long recent, boolean known) {
        return new RiskContext(new BigDecimal(amount), recent, known);
    }
}
