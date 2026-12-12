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
import com.aioptionstrading.broker.OrderNotEligibleException;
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
 *
 * <p>What it must not forget across a restart comes from the ledger: an order recorded as sent that
 * the broker does not show stays unknown, and blocks entries, until the ledger says it was resolved;
 * the equity peak and the day's starting equity; the risk details of what it holds; and where to
 * read settlements from.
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
    private final Map<String, RiskInfo> metadata = new HashMap<>();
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
        if (position.isOption() && !ledger.riskInfo().containsKey(compactSymbol)) {
            // The operator accepts the position as it is; its greeks are not known.
            ledger.recordRiskInfo(compactSymbol, new RiskInfo(position.option().root(), null, null, null, null),
                    clock.instant());
        }
    }

    /**
     * Records an operator's decision that an order with an unknown outcome never reached the broker,
     * so it stops blocking new entries and may be sent again under the same id.
     */
    public void confirmAbsent(String clientOrderId, String by) {
        if (broker.orderByClientOrderId(clientOrderId).isPresent()) {
            throw new IllegalStateException("The broker has order " + clientOrderId + "; it is not absent");
        }
        ledger.recordOrderResolved(clientOrderId, clock.instant(), "Confirmed absent by " + by);
        submission.confirmAbsent(clientOrderId);
        unknownOrders.remove(clientOrderId);
    }

    /**
     * When the kill switch is on, cancels this portfolio's working entry orders, so a resting buy
     * cannot add exposure while trading is halted. The paper job calls it before matching; each tick
     * calls it too. Returns what happened, for the tick's notes.
     */
    public List<String> cancelEntriesIfHalted() {
        if (killSwitch.get() != KillSwitchState.HALTED) {
            return List.of();
        }
        List<String> notes = new ArrayList<>();
        cancelWorking(o -> isEntry(o) && isBuy(o), "the kill switch is on", notes);
        return notes;
    }

    /** Reasons the risk gate gave for rejecting orders in the current tick, each once. */
    private final List<String> riskRejections = new ArrayList<>();

    private void rejected(RiskVerdict verdict) {
        verdict.reasons().stream().filter(r -> !riskRejections.contains(r)).forEach(riskRejections::add);
    }

    public TickReport tick() {
        Instant now = clock.instant();
        riskRejections.clear();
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
            notes.addAll(cancelEntriesIfHalted());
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
        restoreRiskInfo();

        if (!market.open()) {
            notes.add("The market is closed, so this tick only ran research");
            return new TickReport(portfolio.id(), now, TickReport.Status.RESEARCH_ONLY, actions, notes,
                    account.equity());
        }

        TickReport.Status status;
        try {
            List<BrokerOrder> open = broker.openOrders();
            List<String> unknownRisk = new ArrayList<>();
            RiskState state = riskState(account, positions, open, now, reconciled, unknownRisk);
            Set<String> exited = exitPositions(positions, open, account, market, state, now, actions, notes);
            KillSwitchState ks = killSwitch.get();
            if (ks == KillSwitchState.HALTED) {
                notes.add("The kill switch is on, so only exits were considered");
                status = TickReport.Status.HALTED;
            } else if (!reconciled || !unknownOrders.isEmpty()) {
                // Checked again after exits: an exit whose outcome is unknown blocks entries too.
                notes.add("Broker state does not match the ledger, so no new positions were opened");
                status = TickReport.Status.BLOCKED;
            } else if (!unknownRisk.isEmpty()) {
                unknownRisk.forEach(symbol -> notes.add("The risk details of " + symbol + " are not known, so its"
                        + " exposure cannot be counted"));
                notes.add("No new positions were opened while an exposure is unknown");
                status = TickReport.Status.BLOCKED;
            } else {
                enterPositions(account, positions, exited, market, state, now, actions, notes);
                status = actions.isEmpty() ? TickReport.Status.NO_TRADE : TickReport.Status.TRADED;
            }
            // An order sent this tick may have filled already. Recording it now means a restart before
            // the next tick still finds the fill in the ledger.
            collect(now);
        } catch (BrokerException e) {
            notes.add("The broker failed partway through the tick: " + e.getMessage());
            status = TickReport.Status.OUTAGE;
        }
        return new TickReport(portfolio.id(), now, status, actions, notes, account.equity(),
                List.copyOf(riskRejections));
    }

    /**
     * Collects fills of every order the engine sent and settlements since the last look. A recorded
     * order the broker does not show has an unknown outcome until the ledger says it was resolved,
     * after a restart as much as before one.
     */
    private void collect(Instant now) {
        Set<String> resolved = ledger.resolvedOrderIds();
        for (String id : ledger.orderIds()) {
            if (settledOrders.contains(id) || resolved.contains(id)) {
                continue;
            }
            Optional<BrokerOrder> order = broker.orderByClientOrderId(id);
            if (order.isEmpty()) {
                unknownOrders.add(id);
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
        if (lastEventCheck == null) {
            // First look since start: read from the start of the record, so a settlement that came
            // while the process was down is not missed. Recording one twice changes nothing.
            lastEventCheck = ledger.firstEntryAt().orElse(now);
        }
        Map<String, Long> held = ledger.openQuantities();
        for (OptionEvent event : broker.optionEvents(lastEventCheck)) {
            if ((event.type() == OptionEvent.Type.EXPIRATION || event.type() == OptionEvent.Type.EXERCISE)
                    && held.containsKey(event.symbol())) {
                ledger.recordSettlement(event, now);
            }
        }
        lastEventCheck = now;
    }

    private void restoreRiskInfo() {
        ledger.riskInfo().forEach(metadata::putIfAbsent);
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
        if (equityDay == null) {
            // After a restart the peak and the day's start come from the record, not from now.
            peakEquity = peakEquity.max(ledger.peakEquity());
        }
        if (!today.equals(equityDay)) {
            equityDay = today;
            dayStartEquity = ledger.firstEquityOn(today).orElse(equity);
        }
        peakEquity = peakEquity.max(equity);
    }

    /**
     * The risk picture: every held contract, and the unfilled rest of every working entry, since it
     * can still fill. Symbols whose risk details are unknown are added to {@code unknownRisk}.
     */
    private RiskState riskState(BrokerAccount account, List<BrokerPosition> positions, List<BrokerOrder> open,
            Instant now, boolean reconciled, List<String> unknownRisk) {
        List<Exposure> exposures = new ArrayList<>();
        for (BrokerPosition p : positions) {
            if (!p.isOption() || p.quantity() <= 0) {
                continue;
            }
            BigDecimal maxLoss = p.costBasis() == null ? BigDecimal.ZERO : p.costBasis().abs();
            exposures.add(exposure(p.symbol(), p.option(), p.quantity(), maxLoss, unknownRisk));
        }
        for (BrokerOrder o : open) {
            int remaining = o.quantity() - o.filledQuantity();
            if (!isEntry(o) || !isBuy(o) || remaining <= 0) {
                continue;
            }
            OccSymbol contract = OccSymbol.parse(o.symbol());
            BigDecimal price = o.limitPrice() != null ? o.limitPrice()
                    : quotes.option(contract, now).map(PaperQuote::ask).orElse(BigDecimal.ZERO);
            BigDecimal maxLoss = price.multiply(MULTIPLIER).add(commissionPerContract)
                    .multiply(BigDecimal.valueOf(remaining));
            exposures.add(exposure(o.symbol(), contract, remaining, maxLoss, unknownRisk));
        }
        BigDecimal cash = account.cash() == null ? BigDecimal.ZERO : account.cash();
        BigDecimal power = account.optionsBuyingPower() == null ? BigDecimal.ZERO : account.optionsBuyingPower();
        // The broker's buying power already holds back working orders, so their cash is not counted
        // twice here; only their exposure is added above.
        return new RiskState(now, account.equity(), peakEquity, account.equity().subtract(dayStartEquity), cash,
                BigDecimal.ZERO, BigDecimal.ZERO, power, exposures, reconciled);
    }

    private Exposure exposure(String symbol, OccSymbol contract, long contracts, BigDecimal maxLoss,
            List<String> unknownRisk) {
        RiskInfo info = metadata.get(symbol);
        if (info == null) {
            unknownRisk.add(symbol);
            info = new RiskInfo(contract.root(), null, null, null, null);
        }
        BigDecimal qty = BigDecimal.valueOf(contracts).multiply(MULTIPLIER);
        return new Exposure(info.underlying(), info.sector(), info.correlationGroup(), maxLoss,
                info.deltaPerShare().multiply(qty), info.vegaPerShare().multiply(qty), maxLoss, symbol);
    }

    /**
     * Sells what the exit advisor says to sell. Before selling a contract, any working entry in it is
     * cancelled, so a resting buy cannot fill later and rebuild the position. Returns the contracts
     * exited this tick, which are not bought again in the same tick.
     */
    private Set<String> exitPositions(List<BrokerPosition> positions, List<BrokerOrder> open, BrokerAccount account,
            MarketClock market, RiskState state, Instant now, List<String> actions, List<String> notes) {
        Set<String> exited = new java.util.HashSet<>();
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
        Map<String, Long> working = workingSells(open);
        for (ExitInstruction x : exits.exits(holdings, now)) {
            String symbol = x.contract().compact();
            BrokerPosition p = bySymbol.get(symbol);
            if (p == null) {
                continue;
            }
            exited.add(symbol);
            if (!cancelWorking(o -> isEntry(o) && isBuy(o) && o.symbol().equals(symbol),
                    "it is being sold (" + x.reason() + ")", notes)) {
                notes.add("Did not sell " + symbol + " yet: a working buy in it could not be cancelled for"
                        + " certain; trying again next tick");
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
                rejected(verdict);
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
        return exited;
    }

    private void enterPositions(BrokerAccount account, List<BrokerPosition> positions, Set<String> exited,
            MarketClock market, RiskState state, Instant now, List<String> actions, List<String> notes) {
        Set<String> sold = new java.util.HashSet<>(ledger.soldContracts());
        sold.addAll(exited);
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
                rejected(verdict);
                continue;
            }
            int approved = verdict.approvedQuantity();
            RiskInfo info = RiskInfo.of(c);
            metadata.put(symbol, info);
            ledger.recordRiskInfo(symbol, info, now);
            BrokerOrderRequest request = new BrokerOrderRequest(entryId(c, stage), OrderType.LIMIT, TimeInForce.DAY, ask,
                    approved, List.of(new BrokerOrderRequest.Leg(c.contract(), LegSide.BUY, PositionEffect.OPEN, 1)));
            String what = "Buy " + approved + " " + symbol + " at " + ask.toPlainString()
                    + (c.stages() > 1 ? " (stage " + stage + " of " + c.stages() + ")" : "")
                    + (verdict.status() == RiskVerdict.Status.RESIZED ? ", resized from " + quantity : "");
            if (send(request, account, positions, market, now, what, actions, notes)) {
                // Held from here on for the next candidate in the same contract, so two ideas in one
                // tick cannot each size a full position.
                held.merge(symbol, (long) approved, Long::sum);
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
            ledger.recordOrderResolved(request.clientOrderId(), now, "Rejected by the broker: " + e.getMessage());
            notes.add(what + ": the broker rejected it: " + e.getMessage());
            return false;
        } catch (OrderNotEligibleException e) {
            settledOrders.add(request.clientOrderId());
            ledger.recordOrderResolved(request.clientOrderId(), now, "Not sent: " + e.getMessage());
            notes.add(what + " is not eligible: " + e.getMessage());
            return false;
        } catch (BrokerException.Unavailable e) {
            // Unavailable means nothing reached the broker (a lost reply is OutcomeUnknown instead).
            settledOrders.add(request.clientOrderId());
            ledger.recordOrderResolved(request.clientOrderId(), now, "Not sent: " + e.getMessage());
            throw e;
        }
    }

    /**
     * Cancels this portfolio's working orders that match. Returns false when a cancel's outcome is
     * uncertain because the broker could not be reached; an order the broker says can no longer be
     * cancelled has already finished, and counts as done.
     */
    private boolean cancelWorking(java.util.function.Predicate<BrokerOrder> which, String why, List<String> notes) {
        boolean certain = true;
        for (BrokerOrder o : broker.openOrders()) {
            if (!o.clientOrderId().startsWith(prefix()) || !which.test(o)) {
                continue;
            }
            try {
                if (broker.cancel(o.brokerOrderId())) {
                    notes.add("Cancelled the rest of " + o.clientOrderId() + " because " + why);
                }
            } catch (BrokerException.NotFound e) {
                // Already gone.
            } catch (BrokerException e) {
                certain = false;
                notes.add("Could not cancel " + o.clientOrderId() + ": " + e.getMessage());
            }
        }
        return certain;
    }

    private boolean isEntry(BrokerOrder o) {
        return o.clientOrderId().startsWith(prefix() + "e-");
    }

    private static boolean isBuy(BrokerOrder o) {
        return o.side() == null || "buy".equalsIgnoreCase(o.side());
    }

    private Map<String, Long> workingSells(List<BrokerOrder> open) {
        Map<String, Long> working = new HashMap<>();
        for (BrokerOrder o : open) {
            if (o.clientOrderId().startsWith(prefix() + "x-")) {
                working.merge(o.symbol(), (long) (o.quantity() - o.filledQuantity()), Long::sum);
            }
        }
        return working;
    }

    private String entryId(Candidate c, int stage) {
        return entryOrderId(c.id(), stage);
    }

    /** The client order id of stage {@code stage} of the candidate with id {@code candidateId}. */
    public String entryOrderId(String candidateId, int stage) {
        return clientId("e", candidateId) + "-" + stage;
    }

    /**
     * A client order id that is the same on every run for the same order and different for different
     * ones: a short readable part for people, then a hash of the whole original, so two ids that share
     * a beginning or differ only in characters a client id cannot hold still differ.
     */
    private String clientId(String kind, String rest) {
        String readable = rest.replaceAll("[^A-Za-z0-9]", "");
        if (readable.length() > 20) {
            readable = readable.substring(0, 20);
        }
        return prefix() + kind + "-" + readable + "-" + hash(rest);
    }

    private static String hash(String value) {
        try {
            byte[] digest = java.security.MessageDigest.getInstance("SHA-256")
                    .digest(value.getBytes(java.nio.charset.StandardCharsets.UTF_8));
            return java.util.HexFormat.of().formatHex(digest, 0, 8);
        } catch (java.security.NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    private String prefix() {
        return "pp-" + portfolio.id() + "-";
    }

    private String underlyingOf(BrokerPosition p) {
        RiskInfo info = metadata.get(p.symbol());
        return info != null ? info.underlying() : p.option().root();
    }

    /** Every order id this engine has recorded with an unknown outcome. */
    public Set<String> unknownOrders() {
        return Set.copyOf(unknownOrders);
    }
}
