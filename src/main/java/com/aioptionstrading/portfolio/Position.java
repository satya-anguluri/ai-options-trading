package com.aioptionstrading.portfolio;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.util.Objects;

/**
 * A holding in one account: shares of an instrument, or option contracts when
 * {@code optionContractId} is set. Quantity is signed (negative is short).
 *
 * <p>Accounting rules, applied by {@link #applyFill}:
 * <ul>
 *   <li>Fills in the direction of the position change the average price (weighted by quantity).</li>
 *   <li>Fills against the position realize P&amp;L on the closed quantity at
 *       {@code (exit - average) * quantity * multiplier}, sign-adjusted for shorts. A fill larger
 *       than the position closes it and opens the remainder at the fill price.</li>
 *   <li>Fees are charged to realized P&amp;L when they occur and never hidden in the average price.</li>
 * </ul>
 */
@Entity
@Table(name = "positions")
public class Position {

    /** Scale of the stored average price; matches {@code DECIMAL(19,6)}. */
    public static final int PRICE_SCALE = 6;
    private static final int MONEY_SCALE = 4;

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "account_id", nullable = false)
    private Long accountId;

    @Column(name = "instrument_id", nullable = false)
    private Long instrumentId;

    @Column(name = "option_contract_id")
    private Long optionContractId;

    @Column(nullable = false)
    private int quantity;

    @Column(name = "average_price", nullable = false, precision = 19, scale = 6)
    private BigDecimal averagePrice;

    @Column(name = "realized_pnl", nullable = false, precision = 19, scale = 4)
    private BigDecimal realizedPnl;

    @Column(name = "opened_at", nullable = false)
    private Instant openedAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    @Version
    private long version;

    protected Position() {
    }

    public Position(Long accountId, Long instrumentId, Long optionContractId, Instant now) {
        this.accountId = Objects.requireNonNull(accountId, "accountId");
        this.instrumentId = Objects.requireNonNull(instrumentId, "instrumentId");
        this.optionContractId = optionContractId;
        this.quantity = 0;
        this.averagePrice = BigDecimal.ZERO.setScale(PRICE_SCALE);
        this.realizedPnl = BigDecimal.ZERO.setScale(MONEY_SCALE);
        this.openedAt = Objects.requireNonNull(now, "now");
        this.updatedAt = now;
    }

    /**
     * Applies an execution to this position.
     *
     * @param signedQuantity positive for a buy, negative for a sell
     * @param price price per share or per option, before the multiplier
     * @param fees total fees and commissions for the fill, zero or more
     * @param multiplier contract multiplier (1 for shares)
     * @return the realized P&amp;L this fill produced, net of its fees
     */
    public BigDecimal applyFill(int signedQuantity, BigDecimal price, BigDecimal fees, int multiplier, Instant now) {
        if (signedQuantity == 0) {
            throw new IllegalArgumentException("Fill quantity cannot be zero");
        }
        if (price.signum() < 0 || fees.signum() < 0) {
            throw new IllegalArgumentException("Price and fees cannot be negative");
        }
        if (multiplier <= 0) {
            throw new IllegalArgumentException("Multiplier must be positive");
        }
        BigDecimal realized = BigDecimal.ZERO;
        boolean sameDirection = quantity == 0 || Integer.signum(quantity) == Integer.signum(signedQuantity);
        if (sameDirection) {
            int newQuantity = Math.addExact(quantity, signedQuantity);
            BigDecimal totalCost = averagePrice.multiply(BigDecimal.valueOf(Math.abs(quantity)))
                    .add(price.multiply(BigDecimal.valueOf(Math.abs(signedQuantity))));
            averagePrice = totalCost.divide(BigDecimal.valueOf(Math.abs(newQuantity)), PRICE_SCALE, RoundingMode.HALF_EVEN);
            quantity = newQuantity;
        } else {
            int closing = Math.min(Math.abs(quantity), Math.abs(signedQuantity));
            int direction = Integer.signum(quantity);
            realized = price.subtract(averagePrice)
                    .multiply(BigDecimal.valueOf((long) closing * multiplier))
                    .multiply(BigDecimal.valueOf(direction));
            int remainder = Math.abs(signedQuantity) - closing;
            quantity = Math.addExact(quantity, signedQuantity);
            if (quantity == 0) {
                averagePrice = BigDecimal.ZERO.setScale(PRICE_SCALE);
            } else if (remainder > 0) {
                averagePrice = price.setScale(PRICE_SCALE, RoundingMode.HALF_EVEN);
            }
        }
        realized = realized.subtract(fees).setScale(MONEY_SCALE, RoundingMode.HALF_EVEN);
        realizedPnl = realizedPnl.add(realized);
        updatedAt = Objects.requireNonNull(now, "now");
        return realized;
    }

    /** Unrealized P&amp;L at {@code markPrice}, before any exit costs. */
    public BigDecimal unrealizedPnl(BigDecimal markPrice, int multiplier) {
        return markPrice.subtract(averagePrice)
                .multiply(BigDecimal.valueOf((long) quantity * multiplier))
                .setScale(MONEY_SCALE, RoundingMode.HALF_EVEN);
    }

    public boolean isFlat() {
        return quantity == 0;
    }

    public Long getId() {
        return id;
    }

    public Long getAccountId() {
        return accountId;
    }

    public Long getInstrumentId() {
        return instrumentId;
    }

    public Long getOptionContractId() {
        return optionContractId;
    }

    public int getQuantity() {
        return quantity;
    }

    public BigDecimal getAveragePrice() {
        return averagePrice;
    }

    public BigDecimal getRealizedPnl() {
        return realizedPnl;
    }

    public Instant getOpenedAt() {
        return openedAt;
    }

    public Instant getUpdatedAt() {
        return updatedAt;
    }
}
