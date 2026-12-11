package com.aioptionstrading.capital;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.Currency;
import java.util.Objects;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

/**
 * Extension point for later phases: a contribution of capital to an (entity) account, with the
 * units issued and the NAV per unit when unit accounting is introduced. Nothing in the core
 * backlog writes these rows, and no investor onboarding exists.
 */
@Entity
@Table(name = "capital_contributions")
public class CapitalContribution {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "account_id", nullable = false)
    private Long accountId;

    @Column(name = "contributor_ref", nullable = false, length = 64)
    private String contributorRef;

    @Column(nullable = false, precision = 19, scale = 4)
    private BigDecimal amount;

    @JdbcTypeCode(SqlTypes.CHAR)
    @Column(nullable = false, length = 3)
    private String currency;

    @Column(name = "units_issued", precision = 24, scale = 8)
    private BigDecimal unitsIssued;

    @Column(name = "nav_per_unit", precision = 19, scale = 8)
    private BigDecimal navPerUnit;

    @Column(name = "contributed_at", nullable = false)
    private Instant contributedAt;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    protected CapitalContribution() {
    }

    public CapitalContribution(Long accountId, String contributorRef, BigDecimal amount, Currency currency,
            Instant contributedAt, Instant now) {
        this.accountId = Objects.requireNonNull(accountId, "accountId");
        this.contributorRef = Objects.requireNonNull(contributorRef, "contributorRef");
        this.amount = Objects.requireNonNull(amount, "amount");
        this.currency = currency.getCurrencyCode();
        this.contributedAt = Objects.requireNonNull(contributedAt, "contributedAt");
        this.createdAt = Objects.requireNonNull(now, "now");
    }

    public Long getId() {
        return id;
    }
}
