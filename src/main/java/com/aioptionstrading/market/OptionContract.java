package com.aioptionstrading.market;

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
import java.util.Objects;

/**
 * A listed option contract, identified exactly by its OCC symbol. The multiplier is stored per
 * contract rather than assumed to be 100, because adjusted contracts after corporate actions differ.
 */
@Entity
@Table(name = "option_contracts")
public class OptionContract {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "underlying_id", nullable = false)
    private Long underlyingId;

    @Column(name = "occ_symbol", nullable = false, length = 32)
    private String occSymbol;

    @Column(name = "expiration_date", nullable = false)
    private LocalDate expirationDate;

    @Column(name = "strike_price", nullable = false, precision = 19, scale = 4)
    private BigDecimal strikePrice;

    @Enumerated(EnumType.STRING)
    @Column(name = "option_right", nullable = false, length = 4)
    private OptionRight right;

    @Enumerated(EnumType.STRING)
    @Column(name = "exercise_style", nullable = false, length = 10)
    private ExerciseStyle exerciseStyle;

    @Column(name = "contract_multiplier", nullable = false)
    private int multiplier;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    protected OptionContract() {
    }

    public OptionContract(Instrument underlying, OccSymbol symbol, ExerciseStyle style, int multiplier, Instant now) {
        Objects.requireNonNull(underlying.getId(), "underlying must be persisted");
        if (multiplier <= 0) {
            throw new IllegalArgumentException("Contract multiplier must be positive");
        }
        this.underlyingId = underlying.getId();
        this.occSymbol = symbol.canonical();
        this.expirationDate = symbol.expiration();
        this.strikePrice = symbol.strike();
        this.right = symbol.right();
        this.exerciseStyle = Objects.requireNonNull(style, "style");
        this.multiplier = multiplier;
        this.createdAt = Objects.requireNonNull(now, "now");
    }

    public Long getId() {
        return id;
    }

    public Long getUnderlyingId() {
        return underlyingId;
    }

    public OccSymbol getOccSymbol() {
        return OccSymbol.parse(occSymbol);
    }

    public LocalDate getExpirationDate() {
        return expirationDate;
    }

    public BigDecimal getStrikePrice() {
        return strikePrice;
    }

    public OptionRight getRight() {
        return right;
    }

    public ExerciseStyle getExerciseStyle() {
        return exerciseStyle;
    }

    public int getMultiplier() {
        return multiplier;
    }
}
