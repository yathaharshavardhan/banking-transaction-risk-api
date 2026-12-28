package com.banking.entity;

import com.banking.entity.enums.Role;
import jakarta.persistence.*;
import java.time.Instant;

@Entity
@Table(name = "users")
public class User {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @Column(nullable = false, length = 100)
    private String name;
    @Column(nullable = false, unique = true, length = 150)
    private String email;
    @Column(nullable = false)
    private String passwordHash;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private Role role;
    @Column(nullable = false)
    private Instant createdAt;
    @Column(nullable = false)
    private boolean welcomeCreditPending;
    @Column(nullable = false)
    private boolean emailVerificationRequired;
    private Instant emailVerifiedAt;
    @Column(nullable = false)
    private long sessionVersion;

    protected User() {}

    public User(String name, String email, String passwordHash, Role role, Instant createdAt) {
        this.name = name;
        this.email = email;
        this.passwordHash = passwordHash;
        this.role = role;
        this.createdAt = createdAt;
    }

    public void markEligibleForWelcomeCredit() {
        welcomeCreditPending = true;
    }

    public void requireEmailVerification() {
        emailVerificationRequired = true;
    }

    public boolean isEmailVerified() { return emailVerifiedAt != null; }
    public boolean needsEmailVerification() { return emailVerificationRequired && !isEmailVerified(); }

    public Long getId() { return id; }
    public String getName() { return name; }
    public String getEmail() { return email; }
    public String getPasswordHash() { return passwordHash; }
    public Role getRole() { return role; }
    public long getSessionVersion() { return sessionVersion; }
}
