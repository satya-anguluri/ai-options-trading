package com.aioptionstrading.paper.app;

import com.aioptionstrading.account.AccountOwnerType;
import com.aioptionstrading.account.AccountService;
import com.aioptionstrading.account.TradingMode;
import com.aioptionstrading.broker.OrderSubmission;
import com.aioptionstrading.common.MarketTime;
import com.aioptionstrading.config.TradingEnvironmentGuard;
import com.aioptionstrading.intelligence.IntelligencePhase;
import com.aioptionstrading.intelligence.IntelligenceReport;
import com.aioptionstrading.intelligence.IntelligenceService;
import com.aioptionstrading.intelligence.TickerBrief;
import com.aioptionstrading.marketdata.unusualwhales.UnusualWhalesMarketData;
import com.aioptionstrading.marketdata.unusualwhales.UnusualWhalesStrategyInputs;
import com.aioptionstrading.paper.FillModel;
import com.aioptionstrading.paper.JpaLedgerStore;
import com.aioptionstrading.paper.PaperPortfolioConfig;
import com.aioptionstrading.paper.PaperSessionCalendar;
import com.aioptionstrading.paper.PaperTradingEngine;
import com.aioptionstrading.paper.PaperTradingJob;
import com.aioptionstrading.paper.PerformanceLedger;
import com.aioptionstrading.paper.RecordedRiskGate;
import com.aioptionstrading.paper.RuleExitAdvisor;
import com.aioptionstrading.paper.SimulatedPaperBroker;
import com.aioptionstrading.risk.KillSwitchService;
import com.aioptionstrading.risk.RiskCheckService;
import com.aioptionstrading.strategy.evaluation.StrategyRegistry;
import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Duration;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Currency;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Supplier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;

/**
 * Runs the $5,000 and $15,000 paper portfolios inside the application, on a simulated paper broker
 * that needs no brokerage account or credentials. Prices and ideas come from Unusual Whales, every
 * order passes the Capital Guardian through each portfolio's own paper account (so its kill switch
 * and recorded risk checks apply), and the ledger in the database lets a restart carry on.
 *
 * <p>Nothing here can reach a live broker: the engine refuses any broker that is not a paper broker,
 * and this configuration refuses to start unless the application's trading mode is PAPER.
 */
@Configuration(proxyBeanMethods = false)
@ConditionalOnProperty(prefix = "paper-trading", name = "enabled", havingValue = "true")
public class PaperTradingConfiguration {

    private static final Logger log = LoggerFactory.getLogger(PaperTradingConfiguration.class);
    static final String ACCOUNT_PREFIX = "paper-";

    @Bean
    PaperTradingService paperTradingService(PaperTradingProperties properties, TradingEnvironmentGuard guard,
            ObjectProvider<UnusualWhalesMarketData> marketData, ObjectProvider<UnusualWhalesStrategyInputs> inputs,
            ObjectProvider<IntelligenceService> intelligence, JdbcTemplate jdbc, AccountService accountService,
            RiskCheckService riskChecks, KillSwitchService killSwitch, JpaLedgerStore store, Clock clock) {
        if (guard.runtimeMode() != TradingMode.PAPER) {
            throw new IllegalStateException("Paper trading runs only when TRADING_MODE is PAPER");
        }
        UnusualWhalesMarketData data = marketData.getIfAvailable();
        UnusualWhalesStrategyInputs strategyInputs = inputs.getIfAvailable();
        IntelligenceService reports = intelligence.getIfAvailable();
        if (data == null || strategyInputs == null || reports == null) {
            throw new IllegalStateException("Paper trading needs Unusual Whales: set UW_ENABLED=true and UW_API_TOKEN, "
                    + "or turn paper trading off with PAPER_TRADING_ENABLED=false");
        }
        int year = MarketTime.today(clock).getYear();
        PaperSessionCalendar calendar = NyseHolidays.calendar(year - 1, year + 2,
                new HashSet<>(properties.extraHolidays()));
        FillModel fills = FillModel.defaults();
        UnusualWhalesQuoteSource quotes = new UnusualWhalesQuoteSource(data, properties.chainTtl(),
                Duration.ofMinutes(15), calendar, clock);
        Map<String, SimulatedPaperBroker> brokers = new ConcurrentHashMap<>();
        StrategyCandidateSource ideas = new StrategyCandidateSource(executableTickers(reports, clock), strategyInputs,
                StrategyRegistry.defaults(), new StrategyCandidateSource.Settings(properties.maxTickers(),
                        properties.ideaRefresh(), 2, Duration.ofHours(24), properties.minAbsDelta(),
                        fills.commissionPerContract()),
                id -> equityOf(brokers.get(id)), clock);

        List<PaperTradingJob.Runner> runners = new ArrayList<>();
        List<PaperTradingService.Portfolio> portfolios = new ArrayList<>();
        for (PaperPortfolioConfig base : List.of(PaperPortfolioConfig.small(), PaperPortfolioConfig.large())) {
            PaperPortfolioConfig portfolio = base.withRiskPerPosition(properties.riskPerPosition())
                    .withReinvest(properties.reinvest()).withVariant("whales-ranked-long-options");
            portfolio = new PaperPortfolioConfig(portfolio.id(), portfolio.startingCash(), portfolio.reinvest(),
                    portfolio.riskPerPosition(), properties.monthlyOperatingCost(), portfolio.strategyVariant());
            long accountId = account(jdbc, accountService, clock, portfolio.id());
            PerformanceLedger ledger = new PerformanceLedger(portfolio.id(), portfolio.startingCash(), store);
            SimulatedPaperBroker broker = new SimulatedPaperBroker("paper-sim-" + portfolio.id(),
                    portfolio.startingCash(), quotes, calendar, fills, clock);
            broker.restore(ledger);
            brokers.put(portfolio.id(), broker);
            PaperTradingEngine engine = new PaperTradingEngine(portfolio, broker, quotes, ideas,
                    RuleExitAdvisor.defaults(), new RecordedRiskGate(riskChecks, accountId),
                    () -> killSwitch.current(accountId),
                    new OrderSubmission(broker, 2, Duration.ZERO, d -> { }, clock), ledger,
                    fills.commissionPerContract(), clock);
            runners.add(new PaperTradingJob.Runner(engine, broker));
            portfolios.add(new PaperTradingService.Portfolio(engine, accountId));
            log.info("Paper portfolio {} runs on paper account {} with {} starting cash", portfolio.id(), accountId,
                    portfolio.startingCash().toPlainString());
        }
        return new PaperTradingService(new PaperTradingJob(runners), portfolios, ideas, killSwitch,
                day -> calendar.tradingDay(day).isPresent());
    }

    private static Optional<BigDecimal> equityOf(SimulatedPaperBroker broker) {
        try {
            return broker == null ? Optional.empty() : Optional.of(broker.account().equity());
        } catch (RuntimeException e) {
            return Optional.empty();
        }
    }

    /** Today's executable tickers: the latest intraday report, else the pre-market plan; none without either. */
    static Supplier<List<String>> executableTickers(IntelligenceService reports, Clock clock) {
        return () -> {
            LocalDate today = MarketTime.today(clock);
            return reports.latest(today, IntelligencePhase.INTRADAY)
                    .or(() -> reports.latest(today, IntelligencePhase.PRE_MARKET))
                    .map(IntelligenceReport::executable).orElse(List.of()).stream()
                    .sorted(java.util.Comparator.comparingInt(TickerBrief::rank))
                    .map(TickerBrief::ticker).toList();
        };
    }

    /**
     * The portfolio's own paper account. The first start opens a new one and records the link; later
     * starts use only that recorded account, never another account that happens to share its name, so
     * nobody who operates some other account gets control of this portfolio's kill switch.
     */
    static long account(JdbcTemplate jdbc, AccountService accountService, Clock clock, String portfolio) {
        List<Long> linked = jdbc.queryForList(
                "SELECT account_id FROM paper_portfolio_accounts WHERE portfolio_id = ?", Long.class, portfolio);
        if (!linked.isEmpty()) {
            return linked.get(0);
        }
        long id = accountService.open(ACCOUNT_PREFIX + portfolio, AccountOwnerType.INDIVIDUAL, TradingMode.PAPER,
                Currency.getInstance("USD")).getId();
        jdbc.update("INSERT INTO paper_portfolio_accounts (portfolio_id, account_id, created_at) VALUES (?, ?, ?)",
                portfolio, id, Timestamp.from(clock.instant()));
        return id;
    }

    /** Runs the paper job on the configured schedule, New York time. */
    @Configuration(proxyBeanMethods = false)
    @EnableScheduling
    @ConditionalOnProperty(prefix = "paper-trading", name = "enabled", havingValue = "true")
    static class Schedule {

        private final PaperTradingService service;

        Schedule(PaperTradingService service) {
            this.service = service;
        }

        @Scheduled(cron = "${paper-trading.cron:0 */5 9-16 * * MON-FRI}", zone = "America/New_York")
        void run() {
            try {
                service.runOnce();
            } catch (RuntimeException e) {
                log.error("The paper trading run failed", e);
            }
        }
    }
}
