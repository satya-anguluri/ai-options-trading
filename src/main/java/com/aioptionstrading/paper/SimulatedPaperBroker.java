package com.aioptionstrading.paper;

import com.aioptionstrading.broker.Broker;
import com.aioptionstrading.broker.BrokerAccount;
import com.aioptionstrading.broker.BrokerCapabilities;
import com.aioptionstrading.broker.BrokerException;
import com.aioptionstrading.broker.BrokerFill;
import com.aioptionstrading.broker.BrokerOptionContract;
import com.aioptionstrading.broker.BrokerOrder;
import com.aioptionstrading.broker.BrokerOrderRequest;
import com.aioptionstrading.broker.BrokerPosition;
import com.aioptionstrading.broker.MarketClock;
import com.aioptionstrading.broker.OptionEvent;
import com.aioptionstrading.broker.OptionsLevel;
import com.aioptionstrading.broker.Replacement;
import com.aioptionstrading.broker.TradingDay;
import com.aioptionstrading.common.MarketTime;
import com.aioptionstrading.market.OccSymbol;
import com.aioptionstrading.market.OptionRight;
import com.aioptionstrading.order.OrderStatus;
import com.aioptionstrading.order.OrderType;
import com.aioptionstrading.order.PositionEffect;
import com.aioptionstrading.order.TimeInForce;
import com.aioptionstrading.strategy.LegSide;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/**
 * An in-process paper broker. It holds its own cash, positions, orders and fills, fills orders against
 * a {@link QuoteSource} under a disclosed {@link FillModel}, keeps regular sessions and holidays from a
 * {@link PaperSessionCalendar}, and settles contracts at expiration. It needs no account, network or
 * credentials, so the whole paper lifecycle can run and be replayed deterministically.
 *
 * <p>Resting orders are matched when {@link #match()} runs; the paper job calls it before each engine
 * tick. Tests can also simulate an outage and a lost order reply.
 */
public class SimulatedPaperBroker implements Broker, PaperVenue {

    private static final BigDecimal MULTIPLIER = BigDecimal.valueOf(100);
    private static final BrokerCapabilities CAPABILITIES = new BrokerCapabilities("simulated-paper", true, 1, false,
            false, 0, List.of("multi-leg orders", "selling to open", "option contract lookup", "early assignment"));

    private final String accountId;
    private final QuoteSource quotes;
    private final PaperSessionCalendar calendar;
    private final FillModel fillModel;
    private final Clock clock;

    private BigDecimal cash;
    private final Map<String, SimOrder> orders = new LinkedHashMap<>();
    private final Map<String, Holding> holdings = new LinkedHashMap<>();
    private final List<BrokerFill> fills = new ArrayList<>();
    private final List<RecordedEvent> events = new ArrayList<>();
    private long sequence;
    private boolean outage;
    private boolean loseNextSubmitReply;

    public SimulatedPaperBroker(String accountId, BigDecimal startingCash, QuoteSource quotes,
            PaperSessionCalendar calendar, FillModel fillModel, Clock clock) {
        this.accountId = Objects.requireNonNull(accountId, "accountId");
        this.cash = Objects.requireNonNull(startingCash, "startingCash");
        this.quotes = Objects.requireNonNull(quotes, "quotes");
        this.calendar = Objects.requireNonNull(calendar, "calendar");
        this.fillModel = Objects.requireNonNull(fillModel, "fillModel");
        this.clock = Objects.requireNonNull(clock, "clock");
    }

    public FillModel fillModel() {
        return fillModel;
    }

    /** While on, every call fails as if the broker were unreachable. */
    public synchronized void setOutage(boolean outage) {
        this.outage = outage;
    }

    /** The next order is accepted, but its reply is lost, as after a timeout. */
    public synchronized void loseNextSubmitReply() {
        this.loseNextSubmitReply = true;
    }

    /** Puts a position into the account from outside, as a manual trade would. */
    synchronized void putPosition(OccSymbol contract, long quantity, BigDecimal avgPrice) {
        holdings.put(contract.compact(), new Holding(contract, quantity,
                avgPrice.multiply(BigDecimal.valueOf(quantity)).multiply(MULTIPLIER)));
    }

    @Override
    public BrokerCapabilities capabilities() {
        return CAPABILITIES;
    }

    @Override
    public synchronized BrokerAccount account() {
        available();
        Instant now = clock.instant();
        BigDecimal power = buyingPower();
        return new BrokerAccount(accountId, "PAPER-" + accountId, "USD", "ACTIVE", equity(now), cash, cash, power,
                power, OptionsLevel.LONG, OptionsLevel.LONG, true, now);
    }

    @Override
    public synchronized List<BrokerPosition> positions() {
        available();
        Instant now = clock.instant();
        List<BrokerPosition> out = new ArrayList<>();
        for (Holding h : holdings.values()) {
            if (h.quantity == 0) {
                continue;
            }
            BigDecimal qty = BigDecimal.valueOf(h.quantity);
            BigDecimal avg = h.costBasis.divide(qty.multiply(MULTIPLIER), 4, RoundingMode.HALF_EVEN);
            out.add(new BrokerPosition(h.contract.compact(), h.contract, h.quantity, 100, avg,
                    mark(h, now).multiply(qty).multiply(MULTIPLIER), h.costBasis));
        }
        return out;
    }

    @Override
    public synchronized List<BrokerOrder> openOrders() {
        available();
        return orders.values().stream().filter(SimOrder::open).map(SimOrder::snapshot).toList();
    }

    @Override
    public synchronized Optional<BrokerOrder> order(String brokerOrderId) {
        available();
        return Optional.ofNullable(orders.get(brokerOrderId)).map(SimOrder::snapshot);
    }

    @Override
    public synchronized Optional<BrokerOrder> orderByClientOrderId(String clientOrderId) {
        available();
        return orders.values().stream().filter(o -> o.clientOrderId.equals(clientOrderId)).findFirst()
                .map(SimOrder::snapshot);
    }

    @Override
    public synchronized BrokerOrder submit(BrokerOrderRequest request) {
        available();
        Instant now = clock.instant();
        if (orders.values().stream().anyMatch(o -> o.clientOrderId.equals(request.clientOrderId()))) {
            throw new BrokerException.Rejected("client order id " + request.clientOrderId() + " is already used", 422);
        }
        if (request.isMultiLeg()) {
            throw new BrokerException.Rejected("The simulated paper broker takes single-leg orders only", 422);
        }
        BrokerOrderRequest.Leg leg = request.legs().get(0);
        if (leg.opensShort()) {
            throw new BrokerException.Rejected("The simulated paper account cannot sell options to open", 403);
        }
        if (leg.effect() == PositionEffect.CLOSE && leg.side() == LegSide.BUY) {
            throw new BrokerException.Rejected("The simulated paper account holds no short positions to buy back", 403);
        }
        if (request.type() == OrderType.MARKET && !calendar.isOpen(now)) {
            throw new BrokerException.Rejected("Market orders are accepted only during the session", 422);
        }
        String key = leg.contract().compact();
        if (leg.side() == LegSide.SELL) {
            long held = Optional.ofNullable(holdings.get(key)).map(h -> h.quantity).orElse(0L);
            long working = orders.values().stream()
                    .filter(o -> o.open() && o.side == LegSide.SELL && o.contract.compact().equals(key))
                    .mapToLong(SimOrder::remaining).sum();
            if (request.quantity() > held - working) {
                throw new BrokerException.Rejected("Selling " + request.quantity() + " " + key + " needs that many held;"
                        + " " + (held - working) + " are free", 403);
            }
        } else {
            BigDecimal price = request.limitPrice() != null ? request.limitPrice()
                    : quotes.option(leg.contract(), now).map(PaperQuote::ask).orElseThrow(
                            () -> new BrokerException.Rejected("No quote for " + key, 422));
            BigDecimal cost = cost(price, request.quantity());
            if (cost.compareTo(buyingPower()) > 0) {
                throw new BrokerException.Rejected("Insufficient buying power for " + cost.toPlainString(), 403);
            }
        }
        SimOrder order = new SimOrder("sim-ord-" + (++sequence), request.clientOrderId(), leg.contract(), leg.side(),
                request.type(), request.timeInForce(), request.limitPrice(), request.quantity(), now,
                now.atZone(MarketTime.ZONE).toLocalDate(), null);
        orders.put(order.id, order);
        if (calendar.isOpen(now)) {
            tryFill(order, now);
        }
        if (loseNextSubmitReply) {
            loseNextSubmitReply = false;
            throw new BrokerException.OutcomeUnknown("The reply to order " + request.clientOrderId() + " was lost", 0,
                    null);
        }
        return order.snapshot();
    }

    @Override
    public synchronized BrokerOrder replace(String brokerOrderId, Replacement replacement) {
        available();
        SimOrder old = orders.get(brokerOrderId);
        if (old == null) {
            throw new BrokerException.NotFound("No order " + brokerOrderId);
        }
        if (!old.open()) {
            throw new BrokerException.Rejected("Order " + brokerOrderId + " is " + old.status + " and cannot be replaced",
                    422);
        }
        Instant now = clock.instant();
        int quantity = replacement.quantity() != null ? replacement.quantity() : old.remaining();
        BigDecimal limit = replacement.limitPrice() != null ? replacement.limitPrice() : old.limit;
        TimeInForce tif = replacement.timeInForce() != null ? replacement.timeInForce() : old.timeInForce;
        String clientId = replacement.newClientOrderId() != null ? replacement.newClientOrderId()
                : old.clientOrderId + "-r";
        old.status = OrderStatus.CANCELED;
        old.updatedAt = now;
        SimOrder next = new SimOrder("sim-ord-" + (++sequence), clientId, old.contract, old.side, old.type, tif, limit,
                quantity, now, now.atZone(MarketTime.ZONE).toLocalDate(), old.id);
        old.replacedBy = next.id;
        orders.put(next.id, next);
        if (calendar.isOpen(now)) {
            tryFill(next, now);
        }
        return next.snapshot();
    }

    @Override
    public synchronized boolean cancel(String brokerOrderId) {
        available();
        SimOrder order = orders.get(brokerOrderId);
        if (order == null) {
            throw new BrokerException.NotFound("No order " + brokerOrderId);
        }
        if (!order.open()) {
            return false;
        }
        order.status = OrderStatus.CANCELED;
        order.updatedAt = clock.instant();
        return true;
    }

    @Override
    public synchronized List<BrokerFill> fills(BrokerOrder order) {
        available();
        return fills.stream().filter(f -> f.brokerOrderId().equals(order.brokerOrderId())).toList();
    }

    @Override
    public synchronized List<OptionEvent> optionEvents(Instant after) {
        available();
        return events.stream().filter(e -> after == null || e.recordedAt.isAfter(after)).map(e -> e.event).toList();
    }

    @Override
    public synchronized MarketClock clock() {
        available();
        return calendar.clock(clock.instant());
    }

    @Override
    public List<TradingDay> calendar(LocalDate from, LocalDate to) {
        available();
        return calendar.between(from, to);
    }

    @Override
    public List<BrokerOptionContract> optionContracts(String underlying, LocalDate from, LocalDate to) {
        available();
        return List.of();
    }

    /** Expires day orders after their session, settles expired contracts and fills what is marketable. */
    @Override
    public synchronized void match() {
        if (outage) {
            return;
        }
        Instant now = clock.instant();
        expireDayOrders(now);
        settleExpirations(now);
        if (!calendar.isOpen(now)) {
            return;
        }
        for (SimOrder order : List.copyOf(orders.values())) {
            if (order.open()) {
                tryFill(order, now);
            }
        }
    }

    private void expireDayOrders(Instant now) {
        for (SimOrder order : orders.values()) {
            if (!order.open() || order.timeInForce != TimeInForce.DAY) {
                continue;
            }
            Instant close = calendar.closeOf(order.tradeDate)
                    .orElse(order.tradeDate.plusDays(1).atStartOfDay(MarketTime.ZONE).toInstant());
            if (order.submittedAt.isBefore(close) && !now.isBefore(close)
                    || now.atZone(MarketTime.ZONE).toLocalDate().isAfter(order.tradeDate)) {
                order.status = OrderStatus.EXPIRED;
                order.updatedAt = now;
            }
        }
    }

    private void settleExpirations(Instant now) {
        Iterator<Holding> it = holdings.values().iterator();
        while (it.hasNext()) {
            Holding h = it.next();
            LocalDate expiry = h.contract.expiration();
            Instant settleAt = calendar.closeOf(expiry)
                    .orElse(expiry.plusDays(1).atStartOfDay(MarketTime.ZONE).toInstant());
            if (h.quantity == 0 || now.isBefore(settleAt)) {
                continue;
            }
            Optional<BigDecimal> spot = quotes.underlying(h.contract.root(), now);
            if (spot.isEmpty()) {
                continue; // cannot settle without the underlying's price; retried on the next pass
            }
            BigDecimal strike = h.contract.strike();
            BigDecimal intrinsic = (h.contract.right() == OptionRight.CALL ? spot.get().subtract(strike)
                    : strike.subtract(spot.get())).max(BigDecimal.ZERO);
            BigDecimal amount = intrinsic.multiply(BigDecimal.valueOf(h.quantity)).multiply(MULTIPLIER);
            cash = cash.add(amount);
            OptionEvent event = new OptionEvent("sim-evt-" + (++sequence),
                    intrinsic.signum() > 0 ? OptionEvent.Type.EXERCISE : OptionEvent.Type.EXPIRATION, expiry,
                    h.contract.compact(), BigDecimal.valueOf(h.quantity), amount, intrinsic,
                    intrinsic.signum() > 0 ? "Settled in cash at intrinsic value" : "Expired worthless");
            events.add(new RecordedEvent(event, now));
            it.remove();
        }
    }

    private void tryFill(SimOrder order, Instant now) {
        Optional<PaperQuote> quote = quotes.option(order.contract, now);
        if (quote.isEmpty()) {
            return;
        }
        BigDecimal price = order.side == LegSide.BUY ? quote.get().ask() : quote.get().bid();
        if (price.signum() <= 0) {
            return;
        }
        boolean marketable = order.type == OrderType.MARKET
                || (order.side == LegSide.BUY ? order.limit.compareTo(price) >= 0 : order.limit.compareTo(price) <= 0);
        if (!marketable) {
            return;
        }
        int quantity = order.remaining();
        if (fillModel.maxContractsPerMatch() > 0) {
            quantity = Math.min(quantity, fillModel.maxContractsPerMatch());
        }
        String key = order.contract.compact();
        Holding h = holdings.computeIfAbsent(key, k -> new Holding(order.contract, 0, BigDecimal.ZERO));
        if (order.side == LegSide.SELL) {
            quantity = (int) Math.min(quantity, h.quantity);
            if (quantity <= 0) {
                return;
            }
        }
        BigDecimal gross = price.multiply(BigDecimal.valueOf(quantity)).multiply(MULTIPLIER);
        BigDecimal commission = fillModel.commissionPerContract().multiply(BigDecimal.valueOf(quantity));
        if (order.side == LegSide.BUY) {
            cash = cash.subtract(gross).subtract(commission);
            h.quantity += quantity;
            h.costBasis = h.costBasis.add(gross);
        } else {
            cash = cash.add(gross).subtract(commission);
            BigDecimal released = h.costBasis.multiply(BigDecimal.valueOf(quantity))
                    .divide(BigDecimal.valueOf(h.quantity), 4, RoundingMode.HALF_EVEN);
            h.quantity -= quantity;
            h.costBasis = h.quantity == 0 ? BigDecimal.ZERO : h.costBasis.subtract(released);
        }
        order.filled += quantity;
        order.filledNotional = order.filledNotional.add(price.multiply(BigDecimal.valueOf(quantity)));
        order.status = order.remaining() == 0 ? OrderStatus.FILLED : OrderStatus.PARTIALLY_FILLED;
        order.updatedAt = now;
        fills.add(new BrokerFill("sim-fill-" + (++sequence), order.id, key, order.side.name().toLowerCase(), quantity,
                price, order.filled, order.remaining(), order.remaining() > 0, now));
    }

    private BigDecimal equity(Instant now) {
        BigDecimal value = cash;
        for (Holding h : holdings.values()) {
            value = value.add(mark(h, now).multiply(BigDecimal.valueOf(h.quantity)).multiply(MULTIPLIER));
        }
        return value.setScale(2, RoundingMode.HALF_EVEN);
    }

    private BigDecimal mark(Holding h, Instant now) {
        if (h.quantity == 0) {
            return BigDecimal.ZERO;
        }
        return quotes.option(h.contract, now).map(PaperQuote::mid).orElseGet(
                () -> h.costBasis.divide(BigDecimal.valueOf(h.quantity).multiply(MULTIPLIER), 4, RoundingMode.HALF_EVEN));
    }

    private BigDecimal buyingPower() {
        BigDecimal reserved = BigDecimal.ZERO;
        for (SimOrder o : orders.values()) {
            if (o.open() && o.side == LegSide.BUY && o.limit != null) {
                reserved = reserved.add(cost(o.limit, o.remaining()));
            }
        }
        return cash.subtract(reserved).max(BigDecimal.ZERO);
    }

    private BigDecimal cost(BigDecimal price, int quantity) {
        return price.multiply(MULTIPLIER).add(fillModel.commissionPerContract()).multiply(BigDecimal.valueOf(quantity));
    }

    private void available() {
        if (outage) {
            throw new BrokerException.Unavailable("The simulated paper broker is unavailable", 503, null);
        }
    }

    private record RecordedEvent(OptionEvent event, Instant recordedAt) {
    }

    private static final class Holding {
        final OccSymbol contract;
        long quantity;
        BigDecimal costBasis;

        Holding(OccSymbol contract, long quantity, BigDecimal costBasis) {
            this.contract = contract;
            this.quantity = quantity;
            this.costBasis = costBasis;
        }
    }

    private static final class SimOrder {
        final String id;
        final String clientOrderId;
        final OccSymbol contract;
        final LegSide side;
        final OrderType type;
        final TimeInForce timeInForce;
        final BigDecimal limit;
        final int quantity;
        final Instant submittedAt;
        final LocalDate tradeDate;
        final String replaces;
        String replacedBy;
        int filled;
        BigDecimal filledNotional = BigDecimal.ZERO;
        OrderStatus status = OrderStatus.SUBMITTED;
        Instant updatedAt;

        SimOrder(String id, String clientOrderId, OccSymbol contract, LegSide side, OrderType type,
                TimeInForce timeInForce, BigDecimal limit, int quantity, Instant submittedAt, LocalDate tradeDate,
                String replaces) {
            this.id = id;
            this.clientOrderId = clientOrderId;
            this.contract = contract;
            this.side = side;
            this.type = type;
            this.timeInForce = timeInForce;
            this.limit = limit;
            this.quantity = quantity;
            this.submittedAt = submittedAt;
            this.tradeDate = tradeDate;
            this.replaces = replaces;
            this.updatedAt = submittedAt;
        }

        boolean open() {
            return status == OrderStatus.SUBMITTED || status == OrderStatus.PARTIALLY_FILLED;
        }

        int remaining() {
            return quantity - filled;
        }

        BrokerOrder snapshot() {
            BigDecimal avg = filled == 0 ? null
                    : filledNotional.divide(BigDecimal.valueOf(filled), 4, RoundingMode.HALF_EVEN);
            return new BrokerOrder(id, clientOrderId, contract.compact(), status.name().toLowerCase(), status, quantity,
                    filled, avg, limit, replaces, replacedBy, submittedAt, updatedAt, List.of());
        }
    }
}
