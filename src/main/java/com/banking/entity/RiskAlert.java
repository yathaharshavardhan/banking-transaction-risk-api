package com.banking.entity;

import com.banking.entity.enums.ReviewStatus;
import com.banking.entity.enums.RiskLevel;
import jakarta.persistence.*;
import java.time.Instant;

@Entity
@Table(name = "risk_alerts")
public class RiskAlert {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @OneToOne(fetch = FetchType.LAZY, optional = false)
    private Transaction transaction;
    @Column(nullable = false)
    private int riskScore;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private RiskLevel riskLevel;
    @Column(nullable = false, columnDefinition = "text")
    private String reason;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private ReviewStatus reviewStatus;
    @Column(nullable = false)
    private Instant createdAt;

    protected RiskAlert() {}

    public RiskAlert(Transaction transaction, int riskScore, RiskLevel riskLevel, String reason, Instant createdAt) {
        this.transaction = transaction;
        this.riskScore = riskScore;
        this.riskLevel = riskLevel;
        this.reason = reason;
        this.reviewStatus = ReviewStatus.PENDING_REVIEW;
        this.createdAt = createdAt;
    }

    public void review(ReviewStatus status) { reviewStatus = status; }
    public Long getId() { return id; }
    public Transaction getTransaction() { return transaction; }
    public int getRiskScore() { return riskScore; }
    public RiskLevel getRiskLevel() { return riskLevel; }
    public String getReason() { return reason; }
    public ReviewStatus getReviewStatus() { return reviewStatus; }
    public Instant getCreatedAt() { return createdAt; }
}
