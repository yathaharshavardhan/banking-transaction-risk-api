package com.banking.risk;

import java.math.BigDecimal;

public record RiskContext(BigDecimal amount, long recentTransfers, boolean knownBeneficiary) {}
