package com.aioptionstrading.broker;

import com.aioptionstrading.market.OccSymbol;
import com.aioptionstrading.order.OrderType;
import com.aioptionstrading.order.PositionEffect;
import com.aioptionstrading.order.TimeInForce;
import com.aioptionstrading.strategy.LegSide;
import java.math.BigDecimal;
import java.util.List;
import java.util.Objects;
import java.util.regex.Pattern;

/**
 * An options order to send to a broker, single- or multi-leg.
 *
 * <p>{@code clientOrderId} is the idempotency key: the same id is sent on any resubmission, and a
 * submission whose outcome is unknown is looked up by it before anything is retried.
 *
 * @param limitPrice for one leg, the price per option; for several legs, the net price per unit of
 *                   the combination, positive for a debit and negative for a credit
 * @param quantity   whole units of the order; each leg trades {@code quantity * ratio} contracts
 */
public record BrokerOrderRequest(
        String clientOrderId,
        OrderType type,
        TimeInForce timeInForce,
        BigDecimal limitPrice,
        int quantity,
        List<Leg> legs) {

    private static final Pattern CLIENT_ID = Pattern.compile("^[A-Za-z0-9_\\-:.]{1,64}$");

    public BrokerOrderRequest {
        Objects.requireNonNull(clientOrderId, "clientOrderId");
        if (!CLIENT_ID.matcher(clientOrderId).matches()) {
            throw new IllegalArgumentException(
                    "clientOrderId must be 1-64 letters, digits or _-:. characters");
        }
        Objects.requireNonNull(type, "type");
        Objects.requireNonNull(timeInForce, "timeInForce");
        if (type == OrderType.LIMIT && limitPrice == null) {
            throw new IllegalArgumentException("A limit order needs a limit price");
        }
        if (type == OrderType.MARKET && limitPrice != null) {
            throw new IllegalArgumentException("A market order cannot have a limit price");
        }
        if (quantity <= 0) {
            throw new IllegalArgumentException("Order quantity must be positive");
        }
        legs = List.copyOf(Objects.requireNonNull(legs, "legs"));
        if (legs.isEmpty()) {
            throw new IllegalArgumentException("An order needs at least one leg");
        }
        if (legs.size() == 1 && limitPrice != null && limitPrice.signum() <= 0) {
            throw new IllegalArgumentException("A single-leg limit price must be positive");
        }
    }

    public boolean isMultiLeg() {
        return legs.size() > 1;
    }

    /** One option leg. */
    public record Leg(OccSymbol contract, LegSide side, PositionEffect effect, int ratio) {

        public Leg {
            Objects.requireNonNull(contract, "contract");
            Objects.requireNonNull(side, "side");
            Objects.requireNonNull(effect, "effect");
            if (ratio <= 0) {
                throw new IllegalArgumentException("Leg ratio must be positive");
            }
        }

        public boolean opensShort() {
            return side == LegSide.SELL && effect == PositionEffect.OPEN;
        }

        public boolean opensLong() {
            return side == LegSide.BUY && effect == PositionEffect.OPEN;
        }
    }
}
