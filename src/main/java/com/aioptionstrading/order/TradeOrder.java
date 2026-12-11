package com.aioptionstrading.order;

import com.aioptionstrading.account.TradingMode;
import com.aioptionstrading.strategy.LegSide;
import jakarta.persistence.CascadeType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.OneToMany;
import jakarta.persistence.OrderBy;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;

/**
 * An order for one account, single- or multi-leg. {@code clientOrderId} is unique and is the
 * idempotency key sent to the broker, so a retry after an unknown outcome can be reconciled
 * instead of duplicated. The order's trading mode is fixed when it is created.
 */
@Entity
@Table(name = "trade_orders")
public class TradeOrder {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "account_id", nullable = false)
    private Long accountId;

    @Column(name = "decision_id")
    private Long decisionId;

    @Column(name = "client_order_id", nullable = false, length = 64)
    private String clientOrderId;

    @Column(name = "broker_order_id", length = 64)
    private String brokerOrderId;

    @Enumerated(EnumType.STRING)
    @Column(name = "trading_mode", nullable = false, length = 10)
    private TradingMode tradingMode;

    @Enumerated(EnumType.STRING)
    @Column(name = "order_type", nullable = false, length = 10)
    private OrderType orderType;

    @Enumerated(EnumType.STRING)
    @Column(name = "time_in_force", nullable = false, length = 10)
    private TimeInForce timeInForce;

    @Column(name = "limit_price", precision = 19, scale = 4)
    private BigDecimal limitPrice;

    @Column(nullable = false)
    private int quantity;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private OrderStatus status;

    @OneToMany(mappedBy = "order", cascade = CascadeType.ALL, orphanRemoval = true)
    @OrderBy("legIndex ASC")
    private List<OrderLeg> legs = new ArrayList<>();

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    @Column(name = "submitted_at")
    private Instant submittedAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    @Version
    private long version;

    protected TradeOrder() {
    }

    public TradeOrder(Long accountId, TradingMode tradingMode, String clientOrderId, OrderType orderType,
            TimeInForce timeInForce, BigDecimal limitPrice, int quantity, Instant now) {
        this.accountId = Objects.requireNonNull(accountId, "accountId");
        this.tradingMode = Objects.requireNonNull(tradingMode, "tradingMode");
        this.clientOrderId = Objects.requireNonNull(clientOrderId, "clientOrderId");
        this.orderType = Objects.requireNonNull(orderType, "orderType");
        this.timeInForce = Objects.requireNonNull(timeInForce, "timeInForce");
        if (orderType == OrderType.LIMIT && limitPrice == null) {
            throw new IllegalArgumentException("A limit order needs a limit price");
        }
        if (orderType == OrderType.MARKET && limitPrice != null) {
            throw new IllegalArgumentException("A market order cannot have a limit price");
        }
        if (quantity <= 0) {
            throw new IllegalArgumentException("Order quantity must be positive");
        }
        this.limitPrice = limitPrice;
        this.quantity = quantity;
        this.status = OrderStatus.NEW;
        this.createdAt = Objects.requireNonNull(now, "now");
        this.updatedAt = now;
    }

    public OrderLeg addLeg(Long instrumentId, Long optionContractId, LegSide side, PositionEffect effect,
            int ratioQuantity) {
        if (status != OrderStatus.NEW) {
            throw new IllegalStateException("Legs can only be added before submission");
        }
        OrderLeg leg = new OrderLeg(this, legs.size(), instrumentId, optionContractId, side, effect, ratioQuantity);
        legs.add(leg);
        return leg;
    }

    public void linkDecision(Long decisionId) {
        this.decisionId = decisionId;
    }

    /** Moves the order to {@code next}, refusing transitions the lifecycle does not allow. */
    public void transitionTo(OrderStatus next, Instant now) {
        if (!status.canTransitionTo(next)) {
            throw new IllegalOrderTransitionException(status, next);
        }
        if (next == OrderStatus.SUBMITTED && submittedAt == null) {
            submittedAt = now;
        }
        this.status = next;
        this.updatedAt = Objects.requireNonNull(now, "now");
    }

    public void recordBrokerOrderId(String brokerOrderId) {
        if (this.brokerOrderId != null && !this.brokerOrderId.equals(brokerOrderId)) {
            throw new IllegalStateException("Broker order id already recorded as " + this.brokerOrderId);
        }
        this.brokerOrderId = brokerOrderId;
    }

    public Long getId() {
        return id;
    }

    public Long getAccountId() {
        return accountId;
    }

    public Long getDecisionId() {
        return decisionId;
    }

    public String getClientOrderId() {
        return clientOrderId;
    }

    public String getBrokerOrderId() {
        return brokerOrderId;
    }

    public TradingMode getTradingMode() {
        return tradingMode;
    }

    public OrderType getOrderType() {
        return orderType;
    }

    public TimeInForce getTimeInForce() {
        return timeInForce;
    }

    public BigDecimal getLimitPrice() {
        return limitPrice;
    }

    public int getQuantity() {
        return quantity;
    }

    public OrderStatus getStatus() {
        return status;
    }

    public List<OrderLeg> getLegs() {
        return Collections.unmodifiableList(legs);
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public Instant getSubmittedAt() {
        return submittedAt;
    }

    public Instant getUpdatedAt() {
        return updatedAt;
    }
}
