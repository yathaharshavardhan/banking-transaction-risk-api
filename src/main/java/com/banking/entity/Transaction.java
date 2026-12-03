package com.banking.entity;

import com.banking.entity.enums.TransactionStatus;
import jakarta.persistence.*;
import java.math.BigDecimal;
import java.time.Instant;

@Entity
@Table(name = "transactions")
public class Transaction {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @Column(nullable = false, unique = true, length = 36)
    private String referenceId;
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    private Account sourceAccount;
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    private Account targetAccount;
    @Column(nullable = false, precision = 15, scale = 2)
    private BigDecimal amount;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private TransactionStatus status;
    private String description;
    @Column(nullable = false)
    private Instant createdAt;

    protected Transaction() {}

    public Transaction(String referenceId, Account sourceAccount, Account targetAccount,
                       BigDecimal amount, TransactionStatus status, String description, Instant createdAt) {
        this.referenceId = referenceId;
        this.sourceAccount = sourceAccount;
        this.targetAccount = targetAccount;
        this.amount = amount;
        this.status = status;
        this.description = description;
        this.createdAt = createdAt;
    }

    public Long getId() { return id; }
    public String getReferenceId() { return referenceId; }
    public Account getSourceAccount() { return sourceAccount; }
    public Account getTargetAccount() { return targetAccount; }
    public BigDecimal getAmount() { return amount; }
    public TransactionStatus getStatus() { return status; }
    public String getDescription() { return description; }
    public Instant getCreatedAt() { return createdAt; }
}
