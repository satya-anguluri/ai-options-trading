package com.aioptionstrading.order;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.Objects;

/**
 * An execution of part or all of one order leg. Price is per share or per option (before the
 * contract multiplier). {@code brokerFillId} is unique so the same broker execution can't be
 * recorded twice.
 */
@Entity
@Table(name = "fills")
public class Fill {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "account_id", nullable = false)
    private Long accountId;

    @Column(name = "order_id", nullable = false)
    private Long orderId;

    @Column(name = "order_leg_id", nullable = false)
    private Long orderLegId;

    @Column(name = "broker_fill_id", length = 64)
    private String brokerFillId;

    @Column(nullable = false)
    private int quantity;

    @Column(nullable = false, precision = 19, scale = 4)
    private BigDecimal price;

    @Column(nullable = false, precision = 19, scale = 4)
    private BigDecimal fees;

    @Column(name = "filled_at", nullable = false)
    private Instant filledAt;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    protected Fill() {
    }

    public Fill(Long accountId, Long orderId, Long orderLegId, String brokerFillId, int quantity, BigDecimal price,
            BigDecimal fees, Instant filledAt, Instant now) {
        if (quantity <= 0) {
            throw new IllegalArgumentException("Fill quantity must be positive");
        }
        if (price.signum() < 0 || fees.signum() < 0) {
            throw new IllegalArgumentException("Fill price and fees cannot be negative");
        }
        this.accountId = Objects.requireNonNull(accountId, "accountId");
        this.orderId = Objects.requireNonNull(orderId, "orderId");
        this.orderLegId = Objects.requireNonNull(orderLegId, "orderLegId");
        this.brokerFillId = brokerFillId;
        this.quantity = quantity;
        this.price = price;
        this.fees = fees;
        this.filledAt = Objects.requireNonNull(filledAt, "filledAt");
        this.createdAt = Objects.requireNonNull(now, "now");
    }

    public Long getId() {
        return id;
    }

    public Long getOrderId() {
        return orderId;
    }

    public Long getOrderLegId() {
        return orderLegId;
    }

    public int getQuantity() {
        return quantity;
    }

    public BigDecimal getPrice() {
        return price;
    }

    public BigDecimal getFees() {
        return fees;
    }

    public Instant getFilledAt() {
        return filledAt;
    }
}
