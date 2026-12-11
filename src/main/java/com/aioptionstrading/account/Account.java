package com.aioptionstrading.account;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import java.time.Instant;
import java.util.Currency;
import java.util.Objects;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

/** A trading account. Every decision, order, fill, position and cash entry belongs to exactly one. */
@Entity
@Table(name = "accounts")
public class Account {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, length = 120)
    private String name;

    @Enumerated(EnumType.STRING)
    @Column(name = "owner_type", nullable = false, length = 20)
    private AccountOwnerType ownerType;

    @Enumerated(EnumType.STRING)
    @Column(name = "trading_mode", nullable = false, length = 10)
    private TradingMode tradingMode;

    @JdbcTypeCode(SqlTypes.CHAR)
    @Column(name = "base_currency", nullable = false, length = 3)
    private String baseCurrency;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private AccountStatus status;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    @Version
    private long version;

    protected Account() {
    }

    public Account(String name, AccountOwnerType ownerType, TradingMode tradingMode, Currency baseCurrency,
            Instant now) {
        this.name = Objects.requireNonNull(name, "name");
        this.ownerType = Objects.requireNonNull(ownerType, "ownerType");
        this.tradingMode = Objects.requireNonNull(tradingMode, "tradingMode");
        this.baseCurrency = Objects.requireNonNull(baseCurrency, "baseCurrency").getCurrencyCode();
        this.status = AccountStatus.ACTIVE;
        this.createdAt = Objects.requireNonNull(now, "now");
        this.updatedAt = now;
    }

    public Long getId() {
        return id;
    }

    public String getName() {
        return name;
    }

    public AccountOwnerType getOwnerType() {
        return ownerType;
    }

    public TradingMode getTradingMode() {
        return tradingMode;
    }

    public Currency getBaseCurrency() {
        return Currency.getInstance(baseCurrency);
    }

    public AccountStatus getStatus() {
        return status;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public Instant getUpdatedAt() {
        return updatedAt;
    }
}
