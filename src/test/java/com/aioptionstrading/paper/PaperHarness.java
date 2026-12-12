package com.aioptionstrading.paper;

import com.aioptionstrading.broker.OrderSubmission;
import com.aioptionstrading.common.MarketTime;
import com.aioptionstrading.market.OccSymbol;
import com.aioptionstrading.market.OptionRight;
import com.aioptionstrading.risk.CapitalGuardian;
import com.aioptionstrading.risk.KillSwitchState;
import com.aioptionstrading.risk.RiskPolicy;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicReference;

/** Builds a deterministic paper portfolio for scenario tests. Nothing here reaches a network. */
final class PaperHarness {

    static final LocalDate MONDAY = LocalDate.of(2026, 12, 14);
    static final LocalDate CHRISTMAS = LocalDate.of(2026, 12, 25);
    static final OccSymbol SPY_CALL = new OccSymbol("SPY", LocalDate.of(2027, 1, 15), OptionRight.CALL,
            new BigDecimal("600"));
    static final OccSymbol QQQ_CALL = new OccSymbol("QQQ", LocalDate.of(2027, 1, 15), OptionRight.CALL,
            new BigDecimal("520"));

    /** Wider per-position limits than the defaults so scenarios can trade several contracts. */
    static final RiskPolicy POLICY = new RiskPolicy("risk-test", new BigDecimal("0.10"), new BigDecimal("0.20"),
            new BigDecimal("0.30"), new BigDecimal("0.30"), new BigDecimal("500"), new BigDecimal("1000"),
            new BigDecimal("0.15"), new BigDecimal("0.03"), new BigDecimal("0.20"), new BigDecimal("0.30"), 10,
            Duration.ofMinutes(5), new BigDecimal("0.50"));

    final MutableClock clock = new MutableClock(at(MONDAY, 10, 0));
    final FixtureQuoteSource quotes = new FixtureQuoteSource();
    final PaperSessionCalendar calendar = new PaperSessionCalendar(Set.of(CHRISTMAS), Map.of());
    final AtomicReference<KillSwitchState> killSwitch = new AtomicReference<>(KillSwitchState.ACTIVE);
    final List<Candidate> ideas = new ArrayList<>();
    final List<Instant> research = new ArrayList<>();
    /** Every risk state the engine asked the gate about, newest last. */
    final List<com.aioptionstrading.risk.RiskState> riskStates = new ArrayList<>();
    final LedgerStore store;
    final PaperPortfolioConfig portfolio;
    final SimulatedPaperBroker broker;
    PaperTradingEngine engine;

    PaperHarness() {
        this(PaperPortfolioConfig.small().withRiskPerPosition(new BigDecimal("0.10")), FillModel.defaults());
    }

    PaperHarness(PaperPortfolioConfig portfolio, FillModel fills) {
        this(portfolio, fills, new InMemoryLedgerStore());
    }

    PaperHarness(PaperPortfolioConfig portfolio, FillModel fills, LedgerStore store) {
        this(portfolio, fills, store, false);
    }

    /** @param strictEvents whether the broker refuses a null cursor for option events, as Alpaca's does */
    PaperHarness(PaperPortfolioConfig portfolio, FillModel fills, LedgerStore store, boolean strictEvents) {
        this.portfolio = portfolio;
        this.store = store;
        this.broker = strictEvents
                ? new SimulatedPaperBroker("acct-" + portfolio.id(), portfolio.startingCash(), quotes, calendar,
                        fills, clock) {
                    @Override
                    public synchronized List<com.aioptionstrading.broker.OptionEvent> optionEvents(Instant after) {
                        java.util.Objects.requireNonNull(after, "after");
                        return super.optionEvents(after);
                    }
                }
                : new SimulatedPaperBroker("acct-" + portfolio.id(), portfolio.startingCash(), quotes, calendar,
                        fills, clock);
        this.engine = newEngine();
    }

    /** A fresh engine over the same broker and ledger store, as after a restart. */
    PaperTradingEngine newEngine() {
        CandidateSource source = new CandidateSource() {
            @Override
            public List<Candidate> candidates(PaperPortfolioConfig p, Instant now) {
                return List.copyOf(ideas);
            }

            @Override
            public void research(Instant now) {
                research.add(now);
            }
        };
        RiskGate guardian = new GuardianRiskGate(new CapitalGuardian(POLICY), killSwitch::get, clock);
        RiskGate recording = (proposal, state) -> {
            riskStates.add(state);
            return guardian.check(proposal, state);
        };
        return new PaperTradingEngine(portfolio, broker, quotes, source, RuleExitAdvisor.defaults(), recording,
                killSwitch::get,
                new OrderSubmission(broker, 2, Duration.ZERO, d -> { }, clock),
                new PerformanceLedger(portfolio.id(), portfolio.startingCash(), store),
                broker.fillModel().commissionPerContract(), clock);
    }

    /** Matches resting orders, then ticks, as the paper job does. */
    TickReport run() {
        broker.match();
        return engine.tick();
    }

    PaperHarness quote(OccSymbol contract, String bid, String ask) {
        quotes.set(contract, bid, ask, clock.instant());
        return this;
    }

    void moveTo(LocalDate date, int hour, int minute) {
        clock.set(at(date, hour, minute));
    }

    long held(OccSymbol contract) {
        return broker.positions().stream().filter(p -> p.symbol().equals(contract.compact()))
                .mapToLong(p -> p.quantity()).sum();
    }

    static Instant at(LocalDate date, int hour, int minute) {
        return LocalDateTime.of(date, java.time.LocalTime.of(hour, minute)).atZone(MarketTime.ZONE).toInstant();
    }

    static final class MutableClock extends Clock {
        private Instant now;

        MutableClock(Instant now) {
            this.now = now;
        }

        void set(Instant instant) {
            this.now = instant;
        }

        void advance(Duration d) {
            this.now = now.plus(d);
        }

        @Override
        public ZoneId getZone() {
            return MarketTime.ZONE;
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return now;
        }
    }
}
