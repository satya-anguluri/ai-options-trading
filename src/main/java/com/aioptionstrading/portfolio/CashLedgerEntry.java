package com.aioptionstrading.portfolio;

import com.aioptionstrading.common.Money;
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
import java.time.LocalDate;
import java.util.Currency;
import java.util.Objects;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

/**
 * One append-only movement of cash. Balances are always the sum of entries; a mistake is fixed
 * by appending an {@link CashEntryType#ADJUSTMENT}, never by editing history. {@code settlesOn}
 * separates settled cash from cash that is still settling.
 */
@Entity
@Table(name = "cash_ledger_entries")
public class CashLedgerEntry {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "account_id", nullable = false, updatable = false)
    private Long accountId;

    @Enumerated(EnumType.STRING)
    @Column(name = "entry_type", nullable = false, length = 20, updatable = false)
    private CashEntryType type;

    @Column(nullable = false, precision = 19, scale = 4, updatable = false)
    private BigDecimal amount;

    @JdbcTypeCode(SqlTypes.CHAR)
    @Column(nullable = false, length = 3, updatable = false)
    private String currency;

    @Column(name = "settles_on", nullable = false, updatable = false)
    private LocalDate settlesOn;

    @Column(name = "reference_type", length = 30, updatable = false)
    private String referenceType;

    @Column(name = "reference_id", updatable = false)
    private Long referenceId;

    @Column(length = 255, updatable = false)
    private String description;

    @Column(name = "occurred_at", nullable = false, updatable = false)
    private Instant occurredAt;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    protected CashLedgerEntry() {
    }

    public CashLedgerEntry(Long accountId, CashEntryType type, Money amount, LocalDate settlesOn, Instant occurredAt,
            Instant now) {
        this.accountId = Objects.requireNonNull(accountId, "accountId");
        this.type = Objects.requireNonNull(type, "type");
        this.amount = Objects.requireNonNull(amount, "amount").amount();
        this.currency = amount.currency().getCurrencyCode();
        this.settlesOn = Objects.requireNonNull(settlesOn, "settlesOn");
        this.occurredAt = Objects.requireNonNull(occurredAt, "occurredAt");
        this.createdAt = Objects.requireNonNull(now, "now");
        if (type == CashEntryType.DEPOSIT && amount.amount().signum() <= 0) {
            throw new IllegalArgumentException("A deposit must be positive");
        }
        if (type == CashEntryType.WITHDRAWAL && amount.amount().signum() >= 0) {
            throw new IllegalArgumentException("A withdrawal must be negative");
        }
    }

    public CashLedgerEntry withReference(String referenceType, Long referenceId, String description) {
        this.referenceType = referenceType;
        this.referenceId = referenceId;
        this.description = description;
        return this;
    }

    public Long getId() {
        return id;
    }

    public CashEntryType getType() {
        return type;
    }

    public Money getAmount() {
        return Money.of(amount, Currency.getInstance(currency));
    }

    public LocalDate getSettlesOn() {
        return settlesOn;
    }

    public Instant getOccurredAt() {
        return occurredAt;
    }
}
