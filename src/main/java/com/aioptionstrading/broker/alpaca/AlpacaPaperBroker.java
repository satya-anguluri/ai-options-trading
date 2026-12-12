package com.aioptionstrading.broker.alpaca;

import com.aioptionstrading.account.TradingMode;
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
import com.aioptionstrading.broker.Sleeper;
import com.aioptionstrading.broker.TradingDay;
import com.aioptionstrading.common.MarketTime;
import com.aioptionstrading.config.TradingProperties;
import com.aioptionstrading.market.ExerciseStyle;
import com.aioptionstrading.market.OccSymbol;
import com.aioptionstrading.order.OrderStatus;
import com.aioptionstrading.order.OrderType;
import com.aioptionstrading.order.PositionEffect;
import com.aioptionstrading.order.TimeInForce;
import com.aioptionstrading.strategy.LegSide;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.math.BigDecimal;
import java.net.URI;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.OffsetDateTime;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Alpaca's paper trading environment as a {@link Broker}.
 *
 * <p>This class only ever talks to {@value #PAPER_HOST}. It refuses to start in a live runtime,
 * when live trading is switched on, or when its address points anywhere else, so it cannot place a
 * real order whatever its settings say. Keys come from {@code trading.paper.credentials}.
 *
 * <p>Field names and paths follow Alpaca's trading API reference: {@code /v2/account},
 * {@code /v2/positions}, {@code /v2/orders} (with {@code order_class=mleg} for several legs),
 * {@code /v2/orders:by_client_order_id}, {@code /v2/account/activities}, {@code /v2/clock},
 * {@code /v2/calendar} and {@code /v2/options/contracts}.
 */
public class AlpacaPaperBroker implements Broker {

    public static final String PAPER_HOST = "paper-api.alpaca.markets";
    public static final URI PAPER_URL = URI.create("https://" + PAPER_HOST);

    private static final Pattern ORDER_ID = Pattern.compile("^[A-Za-z0-9\\-]{1,64}$");
    private static final Pattern SYMBOL = Pattern.compile("^[A-Z0-9.]{1,21}$");
    private static final int PAGE_SIZE = 100;
    private static final int MAX_PAGES = 50;

    /** Non-trade activity types for option events. Alpaca's docs name exercise both OPEXC and OPXRC. */
    private static final Map<String, OptionEvent.Type> EVENT_TYPES = Map.of(
            "OPEXC", OptionEvent.Type.EXERCISE,
            "OPXRC", OptionEvent.Type.EXERCISE,
            "OPASN", OptionEvent.Type.ASSIGNMENT,
            "OPEXP", OptionEvent.Type.EXPIRATION,
            "OPTRD", OptionEvent.Type.UNDERLYING_TRADE);

    private static final BrokerCapabilities CAPABILITIES = new BrokerCapabilities("alpaca", true, 4, false, false, 200,
            List.of(
                    "Live trading: this integration only talks to the paper environment",
                    "Settled cash: Alpaca's account endpoint does not report it",
                    "Replacing a multi-leg order: cancel it and send a new one",
                    "Stop, stop-limit and trailing-stop option orders",
                    "Time in force other than day or good-till-cancelled for options",
                    "Extended-hours options trading",
                    "Exercise and do-not-exercise instructions",
                    "Share legs inside a multi-leg order",
                    "Option quotes from Alpaca market data: quotes come from Unusual Whales",
                    "Streaming order updates: order state is polled and reconciled"));

    private final AlpacaClient client;
    private final Clock clock;

    AlpacaPaperBroker(AlpacaClient client, Clock clock) {
        this.client = client;
        this.clock = clock;
    }

    /**
     * Builds the paper broker, refusing anything that could reach a live account.
     *
     * @throws IllegalStateException if the runtime is not paper, live trading is enabled, the
     *                               address is not Alpaca's paper host over https, or the paper
     *                               keys are missing
     */
    public static AlpacaPaperBroker create(TradingProperties trading, AlpacaProperties properties, AlpacaHttp http,
            Clock clock, Sleeper sleeper, ObjectMapper json) {
        if (trading.mode() != TradingMode.PAPER) {
            throw new IllegalStateException("The Alpaca paper broker only runs with trading.mode=PAPER");
        }
        if (trading.live().enabled()) {
            throw new IllegalStateException("The Alpaca paper broker refuses to start while trading.live.enabled=true");
        }
        URI url = paperUrl(trading.paper().brokerBaseUrl());
        TradingProperties.BrokerCredentials keys = trading.paper().credentials();
        AlpacaClient client = new AlpacaClient(url, keys.keyId(), keys.secret(), properties, http, clock, sleeper, json);
        return new AlpacaPaperBroker(client, clock);
    }

    /** Alpaca's paper address, or the configured one if it is exactly that host over https. */
    static URI paperUrl(String configured) {
        if (configured == null || configured.isBlank()) {
            return PAPER_URL;
        }
        URI uri;
        try {
            uri = URI.create(configured.trim());
        } catch (IllegalArgumentException e) {
            throw new IllegalStateException("trading.paper.broker-base-url is not a valid address");
        }
        boolean paper = "https".equalsIgnoreCase(uri.getScheme())
                && PAPER_HOST.equalsIgnoreCase(uri.getHost())
                && uri.getPort() == -1
                && uri.getUserInfo() == null
                && (uri.getPath() == null || uri.getPath().isEmpty() || uri.getPath().equals("/"))
                && uri.getQuery() == null;
        if (!paper) {
            throw new IllegalStateException(
                    "trading.paper.broker-base-url must be https://" + PAPER_HOST + " for the Alpaca paper broker");
        }
        return PAPER_URL;
    }

    @Override
    public BrokerCapabilities capabilities() {
        return CAPABILITIES;
    }

    @Override
    public BrokerAccount account() {
        JsonNode a = client.get("/v2/account", Map.of());
        String status = text(a, "status");
        boolean canTrade = "ACTIVE".equals(status)
                && !a.path("trading_blocked").asBoolean(false)
                && !a.path("account_blocked").asBoolean(false)
                && !a.path("trade_suspended_by_user").asBoolean(false);
        return new BrokerAccount(
                required(a, "id"),
                text(a, "account_number"),
                text(a, "currency"),
                status,
                decimal(a, "equity"),
                decimal(a, "cash"),
                null,
                decimal(a, "buying_power"),
                decimal(a, "options_buying_power"),
                OptionsLevel.fromLevel(a.path("options_trading_level").asInt(0)),
                OptionsLevel.fromLevel(a.path("options_approved_level").asInt(0)),
                canTrade,
                clock.instant());
    }

    @Override
    public List<BrokerPosition> positions() {
        JsonNode rows = client.get("/v2/positions", Map.of());
        List<BrokerPosition> positions = new ArrayList<>();
        Map<String, Integer> multipliers = new HashMap<>();
        for (JsonNode p : rows) {
            String symbol = required(p, "symbol");
            boolean option = "us_option".equals(text(p, "asset_class"));
            OccSymbol occ = option ? OccSymbol.parse(symbol) : null;
            int multiplier = option ? multipliers.computeIfAbsent(symbol, this::contractMultiplier) : 1;
            BigDecimal reported = new BigDecimal(required(p, "qty")).abs();
            // Options come in whole contracts; fractional shares round down, since a fraction of a
            // share can't cover a contract.
            long qty = option ? reported.longValueExact() : reported.setScale(0, java.math.RoundingMode.DOWN).longValue();
            // qty_available leaves out what working orders already reserve; when it is missing,
            // the whole position is taken as free, as before.
            BigDecimal reportedFree = Optional.ofNullable(decimal(p, "qty_available")).map(BigDecimal::abs)
                    .orElse(reported).min(reported);
            long free = reportedFree.setScale(0, java.math.RoundingMode.DOWN).longValue();
            if ("short".equals(text(p, "side"))) {
                qty = -qty;
                free = -free;
            }
            positions.add(new BrokerPosition(symbol, occ, qty, multiplier, decimal(p, "avg_entry_price"),
                    decimal(p, "market_value"), decimal(p, "cost_basis"), free));
        }
        return positions;
    }

    /** Alpaca's positions carry no multiplier, so it is read from the contract itself. */
    private int contractMultiplier(String symbol) {
        JsonNode contract = client.get("/v2/options/contracts/" + symbol(symbol), Map.of());
        BigDecimal multiplier = decimal(contract, "multiplier");
        if (multiplier == null) {
            throw new BrokerException.Unavailable("Alpaca sent no multiplier for " + symbol, 200, null);
        }
        return multiplier.intValueExact();
    }

    @Override
    public List<BrokerOrder> openOrders() {
        // Options only: the account may also hold share or crypto orders with fractional
        // quantities, which this options platform neither reads nor places.
        JsonNode rows = client.get("/v2/orders", query("status", "open", "nested", "true", "limit", 500,
                "direction", "desc", "asset_class", "us_option"));
        List<BrokerOrder> orders = new ArrayList<>();
        for (JsonNode o : rows) {
            String assetClass = text(o, "asset_class");
            if (assetClass == null || "us_option".equals(assetClass)) {
                orders.add(order(o));
            }
        }
        return orders;
    }

    @Override
    public Optional<BrokerOrder> order(String brokerOrderId) {
        JsonNode o = client.getOrNull("/v2/orders/" + orderId(brokerOrderId), Map.of("nested", "true"));
        return Optional.ofNullable(o).map(AlpacaPaperBroker::order);
    }

    @Override
    public Optional<BrokerOrder> orderByClientOrderId(String clientOrderId) {
        JsonNode o = client.getOrNull("/v2/orders:by_client_order_id", Map.of("client_order_id", clientOrderId));
        if (o == null) {
            return Optional.empty();
        }
        if ("mleg".equals(text(o, "order_class")) && !o.path("legs").isArray()) {
            return order(required(o, "id")); // fetch again with the legs rolled up
        }
        return Optional.of(order(o));
    }

    @Override
    public BrokerOrder submit(BrokerOrderRequest request) {
        return acknowledged("POST /v2/orders", client.post("/v2/orders", body(request)));
    }

    /**
     * Reads the order a write returned. The broker has accepted the write by now, so a reply that
     * can't be read leaves the outcome unknown rather than failed, and the order must be looked up.
     */
    private static BrokerOrder acknowledged(String what, JsonNode reply) {
        try {
            return order(reply);
        } catch (BrokerException.Unavailable e) {
            throw new BrokerException.OutcomeUnknown("Unreadable reply to " + what, 200, e);
        }
    }

    static Map<String, Object> body(BrokerOrderRequest request) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("client_order_id", request.clientOrderId());
        body.put("type", request.type() == OrderType.LIMIT ? "limit" : "market");
        body.put("time_in_force", timeInForce(request.timeInForce()));
        body.put("qty", Integer.toString(request.quantity()));
        if (request.limitPrice() != null) {
            body.put("limit_price", request.limitPrice().toPlainString());
        }
        if (request.isMultiLeg()) {
            body.put("order_class", "mleg");
            List<Map<String, Object>> legs = new ArrayList<>();
            for (BrokerOrderRequest.Leg leg : request.legs()) {
                Map<String, Object> l = new LinkedHashMap<>();
                l.put("symbol", leg.contract().compact());
                l.put("ratio_qty", Integer.toString(leg.ratio()));
                l.put("side", side(leg.side()));
                l.put("position_intent", intent(leg));
                legs.add(l);
            }
            body.put("legs", legs);
        } else {
            BrokerOrderRequest.Leg leg = request.legs().get(0);
            body.put("symbol", leg.contract().compact());
            body.put("side", side(leg.side()));
            body.put("position_intent", intent(leg));
        }
        return body;
    }

    @Override
    public BrokerOrder replace(String brokerOrderId, Replacement replacement) {
        BrokerOrder current = order(brokerOrderId)
                .orElseThrow(() -> new BrokerException.NotFound("No order " + brokerOrderId + " to replace"));
        if (!current.legs().isEmpty()) {
            throw new UnsupportedOperationException(
                    "Alpaca does not document replacing a multi-leg order; cancel it and send a new one");
        }
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("client_order_id", replacement.newClientOrderId());
        if (replacement.quantity() != null) {
            body.put("qty", Integer.toString(replacement.quantity()));
        }
        BigDecimal limit = replacement.limitPrice() != null ? replacement.limitPrice() : current.limitPrice();
        if (limit != null) {
            body.put("limit_price", limit.toPlainString()); // required again for limit orders
        }
        if (replacement.timeInForce() != null) {
            body.put("time_in_force", timeInForce(replacement.timeInForce()));
        }
        String path = "/v2/orders/" + orderId(brokerOrderId);
        return acknowledged("PATCH " + path, client.patch(path, body));
    }

    @Override
    public boolean cancel(String brokerOrderId) {
        int status = client.delete("/v2/orders/" + orderId(brokerOrderId));
        return status != 422;
    }

    @Override
    public List<BrokerFill> fills(BrokerOrder order) {
        Map<String, BrokerFill> fills = new LinkedHashMap<>();
        for (String id : order.executionOrderIds()) {
            for (JsonNode f : pages("/v2/account/activities/FILL", query("order_id", orderId(id), "direction", "asc"))) {
                int cumulative = intOf(f, "cum_qty");
                fills.putIfAbsent(required(f, "id"), new BrokerFill(
                        required(f, "id"),
                        required(f, "order_id"),
                        text(f, "symbol"),
                        text(f, "side"),
                        intOf(f, "qty"),
                        decimal(f, "price"),
                        cumulative,
                        intOf(f, "leaves_qty"),
                        "partial_fill".equals(text(f, "type")),
                        instant(required(f, "transaction_time"))));
            }
        }
        return List.copyOf(fills.values());
    }

    @Override
    public List<OptionEvent> optionEvents(Instant after) {
        // Ask for every non-trade activity and keep the option ones, so an activity type the
        // documentation spells two ways can't make Alpaca reject the request.
        List<OptionEvent> events = new ArrayList<>();
        for (JsonNode a : pages("/v2/account/activities",
                query("category", "non_trade_activity", "after", after.toString(), "direction", "asc"))) {
            OptionEvent.Type type = EVENT_TYPES.get(text(a, "activity_type"));
            if (type == null) {
                continue;
            }
            events.add(new OptionEvent(
                    required(a, "id"),
                    type,
                    LocalDate.parse(required(a, "date").substring(0, 10)),
                    text(a, "symbol"),
                    decimal(a, "qty"),
                    decimal(a, "net_amount"),
                    decimal(a, "price"),
                    text(a, "description")));
        }
        return events;
    }

    @Override
    public MarketClock clock() {
        JsonNode c = client.get("/v2/clock", Map.of());
        return new MarketClock(instant(required(c, "timestamp")), c.path("is_open").asBoolean(false),
                optionalInstant(text(c, "next_open")), optionalInstant(text(c, "next_close")));
    }

    @Override
    public List<TradingDay> calendar(LocalDate from, LocalDate to) {
        JsonNode rows = client.get("/v2/calendar", query("start", from.toString(), "end", to.toString()));
        List<TradingDay> days = new ArrayList<>();
        for (JsonNode d : rows) {
            LocalDate date = LocalDate.parse(required(d, "date"));
            String settlement = text(d, "settlement_date");
            days.add(new TradingDay(date,
                    date.atTime(LocalTime.parse(required(d, "open"))).atZone(MarketTime.ZONE),
                    date.atTime(LocalTime.parse(required(d, "close"))).atZone(MarketTime.ZONE),
                    settlement == null ? null : LocalDate.parse(settlement)));
        }
        return days;
    }

    @Override
    public List<BrokerOptionContract> optionContracts(String underlying, LocalDate from, LocalDate to) {
        List<BrokerOptionContract> contracts = new ArrayList<>();
        String token = null;
        for (int page = 0; page < MAX_PAGES; page++) {
            JsonNode body = client.get("/v2/options/contracts", query("underlying_symbols", symbol(underlying),
                    "expiration_date_gte", from.toString(), "expiration_date_lte", to.toString(), "status", "active",
                    "limit", 1000, "page_token", token));
            for (JsonNode c : body.path("option_contracts")) {
                contracts.add(new BrokerOptionContract(
                        required(c, "id"),
                        OccSymbol.parse(required(c, "symbol")),
                        text(c, "underlying_symbol"),
                        "european".equals(text(c, "style")) ? ExerciseStyle.EUROPEAN : ExerciseStyle.AMERICAN,
                        decimal(c, "multiplier"),
                        c.path("tradable").asBoolean(false),
                        decimal(c, "close_price"),
                        Optional.ofNullable(decimal(c, "open_interest")).map(BigDecimal::longValue).orElse(null)));
            }
            token = text(body, "next_page_token");
            if (token == null) {
                return contracts;
            }
        }
        throw new BrokerException.Unavailable("More than " + MAX_PAGES + " pages of contracts for " + underlying, 200, null);
    }

    /** Reads an activities endpoint page by page; each page token is the last activity's id. */
    private List<JsonNode> pages(String path, Map<String, Object> query) {
        List<JsonNode> rows = new ArrayList<>();
        String token = null;
        for (int page = 0; page < MAX_PAGES; page++) {
            Map<String, Object> q = new LinkedHashMap<>(query);
            q.put("page_size", PAGE_SIZE);
            q.put("page_token", token);
            JsonNode body = client.get(path, q);
            body.forEach(rows::add);
            if (body.size() < PAGE_SIZE) {
                return rows;
            }
            token = required(body.get(body.size() - 1), "id");
        }
        throw new BrokerException.Unavailable("More than " + MAX_PAGES + " pages from " + path, 200, null);
    }

    static BrokerOrder order(JsonNode o) {
        List<BrokerOrder.LegOrder> legs = new ArrayList<>();
        for (JsonNode l : o.path("legs")) {
            legs.add(new BrokerOrder.LegOrder(required(l, "id"), text(l, "symbol"), text(l, "side"),
                    text(l, "position_intent"), Optional.ofNullable(decimal(l, "ratio_qty"))
                            .map(BigDecimal::intValue).orElse(1),
                    intOf(l, "filled_qty"), decimal(l, "filled_avg_price")));
        }
        String brokerStatus = text(o, "status");
        int filled = intOf(o, "filled_qty");
        return new BrokerOrder(
                required(o, "id"),
                required(o, "client_order_id"),
                text(o, "symbol"),
                brokerStatus,
                status(brokerStatus, filled),
                intOf(o, "qty"),
                filled,
                decimal(o, "filled_avg_price"),
                decimal(o, "limit_price"),
                text(o, "replaces"),
                text(o, "replaced_by"),
                optionalInstant(text(o, "submitted_at")),
                optionalInstant(text(o, "updated_at")),
                legs,
                legs.isEmpty() ? text(o, "side") : null,
                legs.isEmpty() ? text(o, "position_intent") : null);
    }

    private static final Set<String> WORKING = Set.of("new", "accepted", "pending_new", "accepted_for_bidding",
            "pending_review", "held", "calculated", "stopped", "done_for_day", "pending_replace", "suspended");

    /**
     * Maps Alpaca's status to the platform's. {@code replaced} ends the order, so it maps to
     * cancelled; the replacement is a separate order with its own client order id. A status this
     * code doesn't know maps to unknown, which the order lifecycle then reconciles.
     */
    static OrderStatus status(String alpaca, int filled) {
        if (alpaca == null) {
            return OrderStatus.UNKNOWN;
        }
        String s = alpaca.toLowerCase(Locale.ROOT);
        if (WORKING.contains(s)) {
            return filled > 0 ? OrderStatus.PARTIALLY_FILLED : OrderStatus.SUBMITTED;
        }
        return switch (s) {
            case "partially_filled" -> OrderStatus.PARTIALLY_FILLED;
            case "filled" -> OrderStatus.FILLED;
            case "pending_cancel" -> OrderStatus.PENDING_CANCEL;
            case "canceled", "replaced" -> OrderStatus.CANCELED;
            case "expired" -> OrderStatus.EXPIRED;
            case "rejected" -> OrderStatus.REJECTED;
            default -> OrderStatus.UNKNOWN;
        };
    }

    private static String timeInForce(TimeInForce tif) {
        return switch (tif) {
            case DAY -> "day";
            case GTC -> "gtc";
        };
    }

    private static String side(LegSide side) {
        return side == LegSide.BUY ? "buy" : "sell";
    }

    private static String intent(BrokerOrderRequest.Leg leg) {
        return side(leg.side()) + "_to_" + (leg.effect() == PositionEffect.OPEN ? "open" : "close");
    }

    private static String orderId(String id) {
        if (id == null || !ORDER_ID.matcher(id).matches()) {
            throw new IllegalArgumentException("Not an Alpaca order id: " + id);
        }
        return id;
    }

    private static String symbol(String symbol) {
        String upper = symbol == null ? "" : symbol.trim().toUpperCase(Locale.ROOT);
        if (!SYMBOL.matcher(upper).matches()) {
            throw new IllegalArgumentException("Not a symbol: " + symbol);
        }
        return upper;
    }

    private static Map<String, Object> query(Object... pairs) {
        Map<String, Object> q = new LinkedHashMap<>();
        for (int i = 0; i < pairs.length; i += 2) {
            q.put((String) pairs[i], pairs[i + 1]);
        }
        return q;
    }

    private static String text(JsonNode row, String field) {
        JsonNode value = row.get(field);
        if (value == null || value.isNull()) {
            return null;
        }
        String text = value.asText();
        return text.isBlank() ? null : text;
    }

    private static String required(JsonNode row, String field) {
        String value = text(row, field);
        if (value == null) {
            throw new BrokerException.Unavailable("Alpaca sent no " + field, 200, null);
        }
        return value;
    }

    private static BigDecimal decimal(JsonNode row, String field) {
        String value = text(row, field);
        if (value == null) {
            return null;
        }
        try {
            return new BigDecimal(value);
        } catch (NumberFormatException e) {
            throw new BrokerException.Unavailable("Alpaca sent an unreadable " + field, 200, e);
        }
    }

    private static int intOf(JsonNode row, String field) {
        BigDecimal value = decimal(row, field);
        if (value == null) {
            return 0;
        }
        try {
            return value.intValueExact();
        } catch (ArithmeticException e) {
            throw new BrokerException.Unavailable("Alpaca sent a fractional " + field + " for an option", 200, e);
        }
    }

    private static Instant instant(String value) {
        try {
            return OffsetDateTime.parse(value).toInstant();
        } catch (DateTimeParseException e) {
            throw new BrokerException.Unavailable("Alpaca sent an unreadable time", 200, e);
        }
    }

    private static Instant optionalInstant(String value) {
        return value == null ? null : instant(value);
    }
}
