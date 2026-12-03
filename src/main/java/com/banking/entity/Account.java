package com.banking.entity;

import com.banking.entity.enums.AccountStatus;
import jakarta.persistence.*;
import java.math.BigDecimal;
import java.time.Instant;

@Entity
@Table(name = "accounts")
public class Account {
    private static final BigDecimal MAX_BALANCE = new BigDecimal("9999999999999.99");

    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @Column(nullable = false, unique = true, length = 20)
    private String accountNumber;
    @Column(nullable = false)
    private Long userId;
    @Column(nullable = false, precision = 15, scale = 2)
    private BigDecimal balance;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private AccountStatus status;
    @Version
    private Long version;
    @Column(nullable = false)
    private Instant createdAt;

    protected Account() {}

    public Account(String accountNumber, Long userId, Instant createdAt) {
        this.accountNumber = accountNumber;
        this.userId = userId;
        this.balance = BigDecimal.ZERO.setScale(2);
        this.status = AccountStatus.ACTIVE;
        this.createdAt = createdAt;
    }

    public void debit(BigDecimal amount) { balance = balance.subtract(amount); }
    public void credit(BigDecimal amount) { balance = balance.add(amount); }

    public boolean canCredit(BigDecimal amount) {
        return balance.add(amount).compareTo(MAX_BALANCE) <= 0;
    }

    public Long getId() { return id; }
    public String getAccountNumber() { return accountNumber; }
    public Long getUserId() { return userId; }
    public BigDecimal getBalance() { return balance; }
    public AccountStatus getStatus() { return status; }
    public Instant getCreatedAt() { return createdAt; }
}
