package com.aioptionstrading.paper;

import com.aioptionstrading.broker.Broker;
import com.aioptionstrading.broker.BrokerAccount;
import com.aioptionstrading.broker.BrokerException;
import com.aioptionstrading.broker.BrokerFill;
import com.aioptionstrading.broker.BrokerOrder;
import com.aioptionstrading.broker.BrokerOrderRequest;
import com.aioptionstrading.broker.BrokerPosition;
import com.aioptionstrading.broker.MarketClock;
import com.aioptionstrading.broker.OptionEvent;
import com.aioptionstrading.broker.OrderEligibility;
import com.aioptionstrading.broker.OrderSubmission;
import com.aioptionstrading.common.MarketTime;
import com.aioptionstrading.decision.DecisionType;
import com.aioptionstrading.market.OccSymbol;
import com.aioptionstrading.order.OrderType;
import com.aioptionstrading.order.PositionEffect;
import com.aioptionstrading.order.TimeInForce;
import com.aioptionstrading.risk.Exposure;
import com.aioptionstrading.risk.KillSwitchState;
import com.aioptionstrading.risk.RiskState;
import com.aioptionstrading.risk.RiskVerdict;
import com.aioptionstrading.risk.TradeProposal;
import com.aioptionstrading.strategy.LegSide;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.function.Supplier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Runs one paper portfolio. Each {@link #tick()} is one pass of the lifecycle:
 *
 * <ol>
 *   <li>research, in and out of session;</li>
 *   <li>read the broker and collect new fills and settlements into the ledger;</li>
 *   <li>charge the day's operating cost and record equity;</li>
 *   <li>reconcile: positions must match the ledger and no order may have an unknown outcome;</li>
 *   <li>outside the session, stop here;</li>
 *   <li>exits, each through the risk gate;</li>
 *   <li>entries, unless halted or unreconciled: size, risk gate, eligibility, then the broker.</li>
 * </ol>
 *
 * <p>The engine is the only path from a candidate to an order, and every order passes the risk gate and
 * {@link OrderEligibility} first. Client order ids are derived from the portfolio, the candidate and the
 * stage, and sent through {@link OrderSubmission}, so running a tick twice, or after a restart, never
 * sends the same order twice. It places paper orders only: it is given a paper {@link Broker}, and
 * refuses one whose capabilities do not say paper.
 */
public class PaperTradingEngine {

    private static final Logger log = LoggerFactory.getLogger(PaperTradingEngine.class);
    private static final BigDecimal MULTIPLIER = BigDecimal.valueOf(100);
    private static final BigDecimal DAYS_PER_YEAR = BigDecimal.valueOf(365);
    private static final DateTimeFormatter DAY = DateTimeFormatter.BASIC_ISO_DATE;

    private final PaperPortfolioConfig portfolio;
    private final Broker broker;
    private final QuoteSource quotes;
    private final CandidateSource candidates;
    private final ExitAdvisor exits;
    private final RiskGate risk;
    private final Supplier<KillSwitchState> killSwitch;
    private final OrderSubmission submission;
    private final PerformanceLedger ledger;
    private final BigDecimal commissionPerContract;
    private final Clock clock;

    private final Set<String> unknownOrders = new LinkedHashSet<>();
    private final Set<String> settledOrders = new LinkedHashSet<>();
    private final Map<String, Candidate> metadata = new HashMap<>();
    private Instant lastEventCheck;
    private BigDecimal peakEquity;
    private LocalDate equityDay;
    private BigDecimal dayStartEquity;

    public PaperTradingEngine(PaperPortfolioConfig portfolio, Broker broker, QuoteSource quotes,
            CandidateSource candidates, ExitAdvisor exits, RiskGate risk, Supplier<KillSwitchState> killSwitch,
            OrderSubmission submission, PerformanceLedger ledger, BigDecimal commissionPerContract, Clock clock) {
        this.portfolio = Objects.requireNonNull(portfolio, "portfolio");
        this.broker = Objects.requireNonNull(broker, "broker");
        if (!broker.capabilities().paper()) {
            throw new IllegalArgumentException("Paper trading needs a paper broker; "
                    + broker.capabilities().broker() + " is not one");
        }
        this.quotes = Objects.requireNonNull(quotes, "quotes");
        this.candidates = Objects.requireNonNull(candidates, "candidates");
        this.exits = Objects.requireNonNull(exits, "exits");
        this.risk = Objects.requireNonNull(risk, "risk");
        this.killSwitch = Objects.requireNonNull(killSwitch, "killSwitch");
        this.submission = Objects.requireNonNull(submission, "submission");
        this.ledger = Objects.requireNonNull(ledger, "ledger");
        if (!ledger.portfolio().equals(portfolio.id())) {
            throw new IllegalArgumentException("The ledger belongs to " + ledger.portfolio());
        }
        this.commissionPerContract = Objects.requireNonNull(commissionPerContract, "commissionPerContract");
        this.clock = Objects.requireNonNull(clock, "clock");
        this.peakEquity = portfolio.startingCash();
    }

    public PaperPortfolioConfig portfolio() {
        return portfolio;
    }

    public PerformanceLedger ledger() {
        return ledger;
    }

    /**
     * Accepts a position the engine did not open, such as one left from before the ledger existed, so
     * that it stops blocking new entries. An operator decides this; the engine never adopts on its own.
     */
    public void adopt(String compactSymbol, String by) {
        BrokerPosition position = broker.positions().stream().filter(p -> p.symbol().equals(compactSymbol)).findFirst()
                .orElseThrow(() -> new IllegalArgumentException("The broker holds no " + compactSymbol));
        long recorded = ledger.openQuantities().getOrDefault(compactSymbol, 0L);
        long missing = position.quantity() - recorded;
        if (missing <= 0) {
            return;
        }
        BigDecimal cost = position.costBasis() == null ? BigDecimal.ZERO
                : position.costBasis().multiply(BigDecimal.valueOf(missing))
                        .divide(BigDecimal.valueOf(position.quantity()), 4, RoundingMode.HALF_EVEN);
        ledger.recordAdoption(compactSymbol, missing, cost, clock.instant(), by);
    }

    public TickReport tick() {
        Instant now = clock.instant();
        List<String> actions = new ArrayList<>();
        List<String> notes = new ArrayList<>();
        try {
            candidates.research(now);
        } catch (RuntimeException e) {
            notes.add("Research failed: " + e.getMessage());
        }

        BrokerAccount account;
        List<BrokerPosition> positions;
        MarketClock market;
        try {
            collect(now);
            account = broker.account();
            positions = broker.positions();
            market = broker.clock();
        } catch (BrokerException e) {
            log.warn("Paper broker unavailable for {}: {}", portfolio.id(), e.getMessage());
            notes.add("The broker could not be reached, so nothing was sent: " + e.getMessage());
            return new TickReport(portfolio.id(), now, TickReport.Status.OUTAGE, actions, notes, null);
        }

        accrueOperatingCosts(now);
        ledger.recordEquity(now, account.equity());
        trackEquity(now, account.equity());

        List<String> mismatches = reconcile(positions);
        notes.addAll(mismatches);
        unknownOrders.forEach(id -> notes.add("Order " + id + " has an unknown outcome; new entries wait until the"
                + " broker confirms it"));
        boolean reconciled = mismatches.isEmpty() && unknownOrders.isEmpty();

        if (!market.open()) {
            notes.add("The market is closed, so this tick only ran research");
            return new TickReport(portfolio.id(), now, TickReport.Status.RESEARCH_ONLY, actions, notes,
                    account.equity());
        }

        TickReport.Status status;
        try {
            RiskState state = riskState(account, positions, now, reconciled);
            exitPositions(positions, account, market, state, now, actions, notes);
            KillSwitchState ks = killSwitch.get();
            if (ks == KillSwitchState.HALTED) {
                notes.add("The kill switch is on, so only exits were considered");
                status = TickReport.Status.HALTED;
            } else if (!reconciled) {
                notes.add("Broker state does not match the ledger, so no new positions were opened");
                status = TickReport.Status.BLOCKED;
            } else {
                enterPositions(account, positions, market, state, now, actions, notes);
                status = actions.isEmpty() ? TickReport.Status.NO_TRADE : TickReport.Status.TRADED;
            }
        } catch (BrokerException e) {
            notes.add("The broker failed partway through the tick: " + e.getMessage());
            status = TickReport.Status.OUTAGE;
        }
        return new TickReport(portfolio.id(), now, status, actions, notes, account.equity());
    }

    /** Collects fills of every order the engine sent and settlements since the last look. */
    private void collect(Instant now) {
        for (String id : ledger.orderIds()) {
            if (settledOrders.contains(id)) {
                continue;
            }
            Optional<BrokerOrder> order = broker.orderByClientOrderId(id);
            if (order.isEmpty()) {
                continue;
            }
            unknownOrders.remove(id);
            for (BrokerFill fill : broker.fills(order.get())) {
                ledger.recordFill(fill, commissionPerContract);
            }
            if (order.get().status().isTerminal()) {
                settledOrders.add(id);
            }
        }
        for (OptionEvent event : broker.optionEvents(lastEventCheck)) {
            if (event.type() == OptionEvent.Type.EXPIRATION || event.type() == OptionEvent.Type.EXERCISE) {
                ledger.recordSettlement(event, now);
            }
        }
        lastEventCheck = now;
    }

    private List<String> reconcile(List<BrokerPosition> positions) {
        Map<String, Long> recorded = ledger.openQuantities();
        Map<String, Long> held = new HashMap<>();
        for (BrokerPosition p : positions) {
            if (p.isOption()) {
                held.merge(p.symbol(), p.quantity(), Long::sum);
            } else if (p.quantity() != 0) {
                held.merge(p.symbol(), p.quantity(), Long::sum);
            }
        }
        List<String> mismatches = new ArrayList<>();
        Set<String> symbols = new LinkedHashSet<>(held.keySet());
        symbols.addAll(recorded.keySet());
        for (String symbol : symbols) {
            long broker = held.getOrDefault(symbol, 0L);
            long ledgerQty = recorded.getOrDefault(symbol, 0L);
            if (broker != ledgerQty) {
                mismatches.add("The broker holds " + broker + " " + symbol + " but the ledger shows " + ledgerQty);
            }
        }
        return mismatches;
    }

    private void accrueOperatingCosts(Instant now) {
        if (portfolio.monthlyOperatingCost().signum() == 0) {
            return;
        }
        LocalDate today = now.atZone(MarketTime.ZONE).toLocalDate();
        LocalDate last = ledger.lastOperatingCostDay();
        LocalDate from = last == null ? today : last.plusDays(1);
        BigDecimal daily = portfolio.monthlyOperatingCost().multiply(BigDecimal.valueOf(12))
                .divide(DAYS_PER_YEAR, 4, RoundingMode.HALF_EVEN);
        for (LocalDate d = from; !d.isAfter(today); d = d.plusDays(1)) {
            ledger.recordOperatingCost(d, daily, now);
        }
    }

    private void trackEquity(Instant now, BigDecimal equity) {
        LocalDate today = now.atZone(MarketTime.ZONE).toLocalDate();
        if (!today.equals(equityDay)) {
            equityDay = today;
            dayStartEquity = equity;
        }
        peakEquity = peakEquity.max(equity);
    }

    private RiskState riskState(BrokerAccount account, List<BrokerPosition> positions, Instant now,
            boolean reconciled) {
        List<Exposure> exposures = new ArrayList<>();
        for (BrokerPosition p : positions) {
            if (!p.isOption() || p.quantity() <= 0) {
                continue;
            }
            Candidate c = metadata.get(p.symbol());
            BigDecimal maxLoss = p.costBasis() == null ? BigDecimal.ZERO : p.costBasis().abs();
            BigDecimal qty = BigDecimal.valueOf(p.quantity()).multiply(MULTIPLIER);
            exposures.add(new Exposure(c == null ? p.option().root() : c.underlying(), c == null ? null : c.sector(),
                    c == null ? null : c.correlationGroup(), maxLoss,
                    c == null ? BigDecimal.ZERO : c.deltaPerShare().multiply(qty),
                    c == null ? BigDecimal.ZERO : c.vegaPerShare().multiply(qty), maxLoss, p.symbol()));
        }
        BigDecimal cash = account.cash() == null ? BigDecimal.ZERO : account.cash();
        BigDecimal power = account.optionsBuyingPower() == null ? BigDecimal.ZERO : account.optionsBuyingPower();
        // The broker's buying power already holds back working orders, so none are counted twice here.
        return new RiskState(now, account.equity(), peakEquity, account.equity().subtract(dayStartEquity), cash,
                BigDecimal.ZERO, BigDecimal.ZERO, power, exposures, reconciled);
    }

    private void exitPositions(List<BrokerPosition> positions, BrokerAccount account, MarketClock market,
            RiskState state, Instant now, List<String> actions, List<String> notes) {
        LocalDate today = now.atZone(MarketTime.ZONE).toLocalDate();
        Set<String> sold = ledger.soldContracts();
        Map<String, BrokerPosition> bySymbol = new HashMap<>();
        List<PaperHolding> holdings = new ArrayList<>();
        for (BrokerPosition p : positions) {
            if (p.isOption() && p.quantity() > 0) {
                bySymbol.put(p.symbol(), p);
                holdings.add(new PaperHolding(p.option(), p.quantity(), p.avgEntryPrice(),
                        quotes.option(p.option(), now).orElse(null), sold.contains(p.symbol()), today));
            }
        }
        Map<String, Long> working = workingSells();
        for (ExitInstruction x : exits.exits(holdings, now)) {
            String symbol = x.contract().compact();
            BrokerPosition p = bySymbol.get(symbol);
            if (p == null) {
                continue;
            }
            long free = p.quantity() - working.getOrDefault(symbol, 0L);
            int quantity = (int) Math.min(x.quantity(), free);
            if (quantity <= 0) {
                continue;
            }
            Optional<PaperQuote> quote = quotes.option(x.contract(), now);
            if (quote.isEmpty() || quote.get().bid().signum() <= 0) {
                notes.add("Wanted to sell " + symbol + " (" + x.reason() + ") but there is no bid to sell at");
                continue;
            }
            TradeProposal proposal = new TradeProposal(quantity < p.quantity() ? DecisionType.REDUCE : DecisionType.EXIT,
                    underlyingOf(p), null, null, quantity, BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO,
                    BigDecimal.ZERO, BigDecimal.ZERO, true, true, symbol);
            RiskVerdict verdict = risk.check(proposal, state);
            if (verdict.status() == RiskVerdict.Status.REJECTED) {
                notes.add("Risk check rejected selling " + symbol + ": " + String.join("; ", verdict.reasons()));
                continue;
            }
            String id = clientId("x", today.format(DAY) + "-" + symbol + "-" + x.code() + quantity);
            BrokerOrderRequest request = new BrokerOrderRequest(id, OrderType.LIMIT, TimeInForce.DAY,
                    quote.get().bid(), verdict.approvedQuantity(),
                    List.of(new BrokerOrderRequest.Leg(x.contract(), LegSide.SELL, PositionEffect.CLOSE, 1)));
            if (send(request, account, positions, market, now, "Sell " + verdict.approvedQuantity() + " " + symbol
                    + " at " + quote.get().bid().toPlainString() + " (" + x.reason() + ")", actions, notes)) {
                working.merge(symbol, (long) verdict.approvedQuantity(), Long::sum);
            }
        }
    }

    private void enterPositions(BrokerAccount account, List<BrokerPosition> positions, MarketClock market,
            RiskState state, Instant now, List<String> actions, List<String> notes) {
        Set<String> sold = ledger.soldContracts();
        Map<String, Long> held = new HashMap<>();
        positions.forEach(p -> held.merge(p.symbol(), p.quantity(), Long::sum));
        List<Candidate> ideas;
        try {
            ideas = candidates.candidates(portfolio, now);
        } catch (RuntimeException e) {
            notes.add("No candidates this tick: " + e.getMessage());
            return;
        }
        if (ideas.isEmpty()) {
            notes.add("No candidates met the strategy's rules");
        }
        for (Candidate c : ideas) {
            String symbol = c.contract().compact();
            if (sold.contains(symbol)) {
                notes.add(c.id() + ": already exited " + symbol + "; not adding to it");
                continue;
            }
            int done = 0;
            boolean working = false;
            for (int stage = 1; stage <= c.stages(); stage++) {
                Optional<BrokerOrder> order = broker.orderByClientOrderId(entryId(c, stage));
                if (order.isEmpty()) {
                    break;
                }
                done = stage;
                if (!order.get().status().isTerminal()) {
                    working = true;
                    break;
                }
            }
            if (working) {
                notes.add(c.id() + ": stage " + done + " of " + c.stages() + " is still working");
                continue;
            }
            if (done >= c.stages()) {
                continue;
            }
            int stage = done + 1;
            Optional<PaperQuote> quote = quotes.option(c.contract(), now);
            if (quote.isEmpty()) {
                notes.add(c.id() + ": no quote for " + symbol);
                continue;
            }
            BigDecimal ask = quote.get().ask();
            BigDecimal unitCost = ask.multiply(MULTIPLIER).add(commissionPerContract);
            BigDecimal sizing = portfolio.reinvest() ? account.equity()
                    : account.equity().min(portfolio.startingCash());
            long target = sizing.multiply(portfolio.riskPerPosition()).divide(unitCost, 0, RoundingMode.FLOOR)
                    .longValue();
            long have = held.getOrDefault(symbol, 0L);
            long perStage = (target + c.stages() - 1) / c.stages();
            int quantity = (int) Math.min(perStage, target - have);
            if (quantity <= 0) {
                notes.add(c.id() + ": no trade, because one contract at " + unitCost.toPlainString()
                        + " is more than this portfolio puts into a position");
                continue;
            }
            boolean adding = have > 0;
            TradeProposal proposal = new TradeProposal(adding ? DecisionType.ADD : DecisionType.ENTER, c.underlying(),
                    c.sector(), c.correlationGroup(), quantity, unitCost, unitCost,
                    c.deltaPerShare().multiply(MULTIPLIER), c.vegaPerShare().multiply(MULTIPLIER), unitCost,
                    c.liquidityAcceptable(), true, adding ? symbol : null);
            RiskVerdict verdict = risk.check(proposal, state);
            if (verdict.status() == RiskVerdict.Status.REJECTED) {
                notes.add(c.id() + ": risk check rejected it: " + String.join("; ", verdict.reasons()));
                continue;
            }
            int approved = verdict.approvedQuantity();
            metadata.put(symbol, c);
            BrokerOrderRequest request = new BrokerOrderRequest(entryId(c, stage), OrderType.LIMIT, TimeInForce.DAY, ask,
                    approved, List.of(new BrokerOrderRequest.Leg(c.contract(), LegSide.BUY, PositionEffect.OPEN, 1)));
            String what = "Buy " + approved + " " + symbol + " at " + ask.toPlainString()
                    + (c.stages() > 1 ? " (stage " + stage + " of " + c.stages() + ")" : "")
                    + (verdict.status() == RiskVerdict.Status.RESIZED ? ", resized from " + quantity : "");
            if (send(request, account, positions, market, now, what, actions, notes)) {
                BigDecimal cost = unitCost.multiply(BigDecimal.valueOf(approved));
                state = state.withPending(new Exposure(c.underlying(), c.sector(), c.correlationGroup(), cost,
                        c.deltaPerShare().multiply(MULTIPLIER).multiply(BigDecimal.valueOf(approved)),
                        c.vegaPerShare().multiply(MULTIPLIER).multiply(BigDecimal.valueOf(approved)), cost, symbol),
                        cost);
            }
            if (!unknownOrders.isEmpty()) {
                notes.add("Stopped opening positions until the unknown order is confirmed");
                return;
            }
        }
    }

    /** Checks eligibility, records the order id, then submits. Returns whether the broker has the order. */
    private boolean send(BrokerOrderRequest request, BrokerAccount account, List<BrokerPosition> positions,
            MarketClock market, Instant now, String what, List<String> actions, List<String> notes) {
        OrderEligibility.Decision eligibility = OrderEligibility.check(request, account, positions,
                broker.capabilities(), market, now);
        if (!eligibility.eligible()) {
            notes.add(what + " is not eligible: " + String.join("; ", eligibility.reasons()));
            return false;
        }
        OccSymbol contract = request.legs().get(0).contract();
        ledger.recordOrder(request.clientOrderId(), contract.compact(), request.quantity(), now, what);
        try {
            OrderSubmission.Result result = submission.submit(request);
            if (result.how() == OrderSubmission.How.ALREADY_AT_BROKER) {
                notes.add(what + ": already at the broker from an earlier run, not sent again");
                return true;
            }
            actions.add(what);
            return true;
        } catch (BrokerException.OutcomeUnknown e) {
            unknownOrders.add(request.clientOrderId());
            notes.add(what + ": the broker's reply was lost and the order could not be found yet");
            return false;
        } catch (BrokerException.Rejected e) {
            settledOrders.add(request.clientOrderId());
            notes.add(what + ": the broker rejected it: " + e.getMessage());
            return false;
        }
    }

    private Map<String, Long> workingSells() {
        Map<String, Long> working = new HashMap<>();
        for (BrokerOrder o : broker.openOrders()) {
            if (o.clientOrderId().startsWith(prefix() + "x-")) {
                working.merge(o.symbol(), (long) (o.quantity() - o.filledQuantity()), Long::sum);
            }
        }
        return working;
    }

    private String entryId(Candidate c, int stage) {
        return clientId("e", c.id()) + "-" + stage;
    }

    private String clientId(String kind, String rest) {
        String safe = rest.replaceAll("[^A-Za-z0-9_\\-:.]", "_");
        String id = prefix() + kind + "-" + safe;
        return id.length() > 60 ? id.substring(0, 60) : id;
    }

    private String prefix() {
        return "pp-" + portfolio.id() + "-";
    }

    private String underlyingOf(BrokerPosition p) {
        Candidate c = metadata.get(p.symbol());
        return c != null ? c.underlying() : p.option().root();
    }

    /** Every order id this engine has recorded with an unknown outcome. */
    public Set<String> unknownOrders() {
        return Set.copyOf(unknownOrders);
    }
}
