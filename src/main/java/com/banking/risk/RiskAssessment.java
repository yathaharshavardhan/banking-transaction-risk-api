package com.banking.risk;

import com.banking.entity.enums.RiskLevel;

public record RiskAssessment(int score, RiskLevel level, String reason) {}
