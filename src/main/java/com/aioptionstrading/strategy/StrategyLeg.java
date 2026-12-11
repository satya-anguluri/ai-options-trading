package com.aioptionstrading.strategy;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import java.util.Objects;

/** One leg of a strategy: an option contract (or, when the contract is null, shares of the underlying). */
@Entity
@Table(name = "strategy_legs")
public class StrategyLeg {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "strategy_id", nullable = false)
    private Strategy strategy;

    @Column(name = "leg_index", nullable = false)
    private int legIndex;

    @Column(name = "instrument_id", nullable = false)
    private Long instrumentId;

    @Column(name = "option_contract_id")
    private Long optionContractId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 4)
    private LegSide side;

    @Column(name = "ratio_quantity", nullable = false)
    private int ratioQuantity;

    protected StrategyLeg() {
    }

    StrategyLeg(Strategy strategy, int legIndex, Long instrumentId, Long optionContractId, LegSide side,
            int ratioQuantity) {
        if (ratioQuantity <= 0) {
            throw new IllegalArgumentException("Leg ratio must be positive");
        }
        this.strategy = strategy;
        this.legIndex = legIndex;
        this.instrumentId = Objects.requireNonNull(instrumentId, "instrumentId");
        this.optionContractId = optionContractId;
        this.side = Objects.requireNonNull(side, "side");
        this.ratioQuantity = ratioQuantity;
    }

    public Long getId() {
        return id;
    }

    public int getLegIndex() {
        return legIndex;
    }

    public Long getInstrumentId() {
        return instrumentId;
    }

    public Long getOptionContractId() {
        return optionContractId;
    }

    public LegSide getSide() {
        return side;
    }

    public int getRatioQuantity() {
        return ratioQuantity;
    }
}
