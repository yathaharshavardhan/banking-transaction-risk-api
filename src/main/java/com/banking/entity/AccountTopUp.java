package com.banking.entity;

import com.banking.entity.enums.FundingKind;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "account_top_ups")
public class AccountTopUp {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @Column(nullable = false, unique = true)
    private UUID referenceId;
    @Column(nullable = false)
    private long accountId;
    @Column(nullable = false, precision = 15, scale = 2)
    private BigDecimal amount;
    @Column(nullable = false, precision = 15, scale = 2)
    private BigDecimal balanceAfter;
    @Column(nullable = false)
    private Instant createdAt;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private FundingKind kind;

    protected AccountTopUp() {}

    public AccountTopUp(UUID referenceId, long accountId, BigDecimal amount, BigDecimal balanceAfter, Instant createdAt) {
        this(referenceId, accountId, amount, balanceAfter, createdAt, FundingKind.DEMO_TOP_UP);
    }

    public AccountTopUp(UUID referenceId, long accountId, BigDecimal amount, BigDecimal balanceAfter, Instant createdAt,
                        FundingKind kind) {
        this.referenceId = referenceId;
        this.accountId = accountId;
        this.amount = amount;
        this.balanceAfter = balanceAfter;
        this.createdAt = createdAt;
        this.kind = kind;
    }

    public Long getId() { return id; }
    public UUID getReferenceId() { return referenceId; }
    public long getAccountId() { return accountId; }
    public BigDecimal getAmount() { return amount; }
    public BigDecimal getBalanceAfter() { return balanceAfter; }
    public Instant getCreatedAt() { return createdAt; }
    public FundingKind getKind() { return kind; }
}
