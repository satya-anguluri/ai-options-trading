package com.aioptionstrading.order;

import com.aioptionstrading.strategy.LegSide;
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

/** One leg of an order. The leg's quantity is the order quantity times {@code ratioQuantity}. */
@Entity
@Table(name = "order_legs")
public class OrderLeg {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "order_id", nullable = false)
    private TradeOrder order;

    @Column(name = "leg_index", nullable = false)
    private int legIndex;

    @Column(name = "instrument_id", nullable = false)
    private Long instrumentId;

    @Column(name = "option_contract_id")
    private Long optionContractId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 4)
    private LegSide side;

    @Enumerated(EnumType.STRING)
    @Column(name = "position_effect", nullable = false, length = 10)
    private PositionEffect positionEffect;

    @Column(name = "ratio_quantity", nullable = false)
    private int ratioQuantity;

    protected OrderLeg() {
    }

    OrderLeg(TradeOrder order, int legIndex, Long instrumentId, Long optionContractId, LegSide side,
            PositionEffect positionEffect, int ratioQuantity) {
        if (ratioQuantity <= 0) {
            throw new IllegalArgumentException("Leg ratio must be positive");
        }
        this.order = order;
        this.legIndex = legIndex;
        this.instrumentId = Objects.requireNonNull(instrumentId, "instrumentId");
        this.optionContractId = optionContractId;
        this.side = Objects.requireNonNull(side, "side");
        this.positionEffect = Objects.requireNonNull(positionEffect, "positionEffect");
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

    public PositionEffect getPositionEffect() {
        return positionEffect;
    }

    public int getRatioQuantity() {
        return ratioQuantity;
    }
}
