package com.aioptionstrading.api;

import com.aioptionstrading.TestAuth;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasSize;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.aioptionstrading.account.Account;
import com.aioptionstrading.account.AccountOwnerType;
import com.aioptionstrading.account.AccountService;
import com.aioptionstrading.account.TradingMode;
import com.aioptionstrading.common.MarketTime;
import com.aioptionstrading.common.Money;
import com.aioptionstrading.decision.Decision;
import com.aioptionstrading.decision.DecisionRepository;
import com.aioptionstrading.decision.DecisionType;
import com.aioptionstrading.decision.EvidenceType;
import com.aioptionstrading.market.ExerciseStyle;
import com.aioptionstrading.market.Instrument;
import com.aioptionstrading.market.InstrumentRepository;
import com.aioptionstrading.market.InstrumentType;
import com.aioptionstrading.market.MarketSnapshot;
import com.aioptionstrading.market.MarketSnapshotRepository;
import com.aioptionstrading.market.OccSymbol;
import com.aioptionstrading.market.OptionContract;
import com.aioptionstrading.market.OptionContractRepository;
import com.aioptionstrading.market.OptionRight;
import com.aioptionstrading.order.Fill;
import com.aioptionstrading.order.FillRepository;
import com.aioptionstrading.order.OrderLeg;
import com.aioptionstrading.order.OrderStatus;
import com.aioptionstrading.order.OrderType;
import com.aioptionstrading.order.PositionEffect;
import com.aioptionstrading.order.TimeInForce;
import com.aioptionstrading.order.TradeOrder;
import com.aioptionstrading.order.TradeOrderRepository;
import com.aioptionstrading.performance.PerformanceSnapshot;
import com.aioptionstrading.performance.PerformanceSnapshotRepository;
import com.aioptionstrading.performance.PeriodType;
import com.aioptionstrading.portfolio.CashEntryType;
import com.aioptionstrading.portfolio.CashLedgerEntry;
import com.aioptionstrading.portfolio.CashLedgerRepository;
import com.aioptionstrading.portfolio.Position;
import com.aioptionstrading.portfolio.PositionRepository;
import com.aioptionstrading.strategy.LegSide;
import com.aioptionstrading.strategy.Strategy;
import com.aioptionstrading.strategy.StrategyRepository;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Currency;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

/**
 * Boots the whole application on H2 with the real Flyway migrations and Hibernate schema
 * validation, then exercises the v1 API and the persistence model end to end.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class ApplicationIntegrationTest {

    @Autowired MockMvc mvc;
    @Autowired Clock clock;
    @Autowired AccountService accountService;
    @Autowired InstrumentRepository instruments;
    @Autowired OptionContractRepository contracts;
    @Autowired MarketSnapshotRepository snapshots;
    @Autowired StrategyRepository strategies;
    @Autowired DecisionRepository decisions;
    @Autowired TradeOrderRepository orders;
    @Autowired FillRepository fills;
    @Autowired PositionRepository positions;
    @Autowired CashLedgerRepository cash;
    @Autowired PerformanceSnapshotRepository performance;

    @Test
    void healthReportsUpWithPaperModeAndProbes() throws Exception {
        mvc.perform(get("/actuator/health").with(TestAuth.admin()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("UP"))
                .andExpect(jsonPath("$.components.tradingMode.status").value("UP"));
        mvc.perform(get("/actuator/health/liveness").with(TestAuth.admin())).andExpect(status().isOk());
        mvc.perform(get("/actuator/health/readiness").with(TestAuth.admin())).andExpect(status().isOk());
    }

    @Test
    void systemInfoShowsPaperModeAndLiveOff() throws Exception {
        mvc.perform(get("/api/v1/system").with(TestAuth.admin()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.tradingMode").value("PAPER"))
                .andExpect(jsonPath("$.liveTradingEnabled").value(false));
    }

    @Test
    void tagsResponsesWithRequestId() throws Exception {
        mvc.perform(get("/api/v1/system").header("X-Request-Id", "abc-123").with(TestAuth.admin()))
                .andExpect(header().string("X-Request-Id", "abc-123"));
        mvc.perform(get("/api/v1/system").header("X-Request-Id", "bad id\nwith newline").with(TestAuth.admin()))
                .andExpect(header().string("X-Request-Id", org.hamcrest.Matchers.not("bad id\nwith newline")));
    }

    @Test
    void opensAndReadsAnAccount() throws Exception {
        String location = mvc.perform(post("/api/v1/accounts")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"Paper 5k\"}").with(TestAuth.admin()))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.tradingMode").value("PAPER"))
                .andExpect(jsonPath("$.ownerType").value("INDIVIDUAL"))
                .andExpect(jsonPath("$.baseCurrency").value("USD"))
                .andReturn().getResponse().getHeader("Location");

        mvc.perform(get(location).with(TestAuth.admin())).andExpect(status().isOk()).andExpect(jsonPath("$.name").value("Paper 5k"));
    }

    @Test
    void paperRuntimeRefusesToOpenLiveAccount() throws Exception {
        mvc.perform(post("/api/v1/accounts")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"Real money\",\"tradingMode\":\"LIVE\"}").with(TestAuth.admin()))
                .andExpect(status().isConflict());
    }

    @Test
    void validatesRequests() throws Exception {
        mvc.perform(post("/api/v1/accounts").contentType(MediaType.APPLICATION_JSON).content("{\"name\":\"\"}").with(TestAuth.admin()))
                .andExpect(status().isBadRequest());
        mvc.perform(get("/api/v1/accounts/999999").with(TestAuth.admin())).andExpect(status().isNotFound());
    }

    @Test
    void rejectsAnUnknownCurrencyAsABadRequest() throws Exception {
        mvc.perform(post("/api/v1/accounts")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"Odd money\",\"baseCurrency\":\"ZZZ\"}").with(TestAuth.admin()))
                .andExpect(status().isBadRequest());
    }

    @Test
    void readinessIncludesTheDatabase() throws Exception {
        mvc.perform(get("/actuator/health/readiness").with(TestAuth.admin()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.components.db.status").value("UP"));
    }

    @Test
    void persistsTheFullModelAndKeepsAccountsIsolated() throws Exception {
        Instant now = clock.instant();
        Account mine = accountService.open("Mine", AccountOwnerType.INDIVIDUAL, TradingMode.PAPER, Money.USD);
        Account other = accountService.open("Other", AccountOwnerType.INDIVIDUAL, TradingMode.PAPER, Money.USD);

        Instrument spy = instruments.save(new Instrument("SPY-" + now.toEpochMilli() % 100000, InstrumentType.ETF,
                Money.USD, now));
        OccSymbol occ = new OccSymbol("SPY", LocalDate.of(2027, 3, 19), OptionRight.CALL,
                new BigDecimal(500 + now.toEpochMilli() % 1000));
        OptionContract call = contracts.save(new OptionContract(spy, occ, ExerciseStyle.AMERICAN, 100, now));
        MarketSnapshot quote = snapshots.save(new MarketSnapshot(spy.getId(), call.getId(), "fixture", now, now)
                .withQuote(new BigDecimal("2.40"), new BigDecimal("2.50"), new BigDecimal("2.45"))
                .withGreeks(new BigDecimal("0.21"), new BigDecimal("0.45"), new BigDecimal("0.02"),
                        new BigDecimal("-0.03"), new BigDecimal("0.15")));

        Strategy longCall = new Strategy(mine.getId(), "Long call", "LONG_CALL", "1.0.0", "{}", now);
        longCall.addLeg(spy.getId(), call.getId(), LegSide.BUY, 1);
        longCall = strategies.save(longCall);

        Decision decision = decisions.save(new Decision(mine.getId(), DecisionType.ENTER, "Fixture rationale",
                "policy-1", EvidenceType.PAPER, now, now).withContext(longCall.getId(), quote.getId(), "none"));

        TradeOrder order = new TradeOrder(mine.getId(), TradingMode.PAPER, "it-" + now.toEpochMilli(),
                OrderType.LIMIT, TimeInForce.DAY, new BigDecimal("2.50"), 2, now);
        order.addLeg(spy.getId(), call.getId(), LegSide.BUY, PositionEffect.OPEN, 1);
        order.linkDecision(decision.getId());
        order.transitionTo(OrderStatus.SUBMITTED, now);
        order.transitionTo(OrderStatus.FILLED, now);
        order = orders.save(order);
        OrderLeg leg = order.getLegs().get(0);
        fills.save(new Fill(mine.getId(), order.getId(), leg.getId(), "bf-" + now.toEpochMilli(), 2,
                new BigDecimal("2.48"), new BigDecimal("1.30"), now, now));

        Position position = new Position(mine.getId(), spy.getId(), call.getId(), now);
        position.applyFill(2, new BigDecimal("2.48"), new BigDecimal("1.30"), call.getMultiplier(), now);
        positions.save(position);

        LocalDate today = MarketTime.today(clock);
        cash.save(new CashLedgerEntry(mine.getId(), CashEntryType.DEPOSIT, Money.usd("5000"), today, now, now));
        cash.save(new CashLedgerEntry(mine.getId(), CashEntryType.TRADE, Money.usd("-496"), today.plusDays(1), now,
                now).withReference("ORDER", order.getId(), "Buy 2 calls"));
        cash.save(new CashLedgerEntry(mine.getId(), CashEntryType.FEE, Money.usd("-1.30"), today, now, now));
        cash.save(new CashLedgerEntry(other.getId(), CashEntryType.DEPOSIT, Money.usd("15000"), today, now, now));

        performance.save(new PerformanceSnapshot(mine.getId(), PeriodType.DAILY, today, today, EvidenceType.PAPER,
                new BigDecimal("4998.70"), new BigDecimal("4502.70"), new BigDecimal("-1.30"), BigDecimal.ZERO,
                new BigDecimal("1.30"), new BigDecimal("5000"), now));

        mvc.perform(get("/api/v1/accounts/{id}/positions", mine.getId()).with(TestAuth.admin()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(1)))
                .andExpect(jsonPath("$[0].quantity").value(2))
                .andExpect(jsonPath("$[0].averagePrice").value("2.480000"))
                .andExpect(jsonPath("$[0].realizedPnl").value("-1.3000"));
        mvc.perform(get("/api/v1/accounts/{id}/orders", mine.getId()).with(TestAuth.admin()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(1)))
                .andExpect(jsonPath("$[0].status").value("FILLED"))
                .andExpect(jsonPath("$[0].legCount").value(1));
        mvc.perform(get("/api/v1/accounts/{id}/cash", mine.getId()).with(TestAuth.admin()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.total").value("4502.7000"))
                .andExpect(jsonPath("$.settled").value("4998.7000"))
                .andExpect(jsonPath("$.unsettled").value("-496.0000"));

        // The other account sees none of it.
        mvc.perform(get("/api/v1/accounts/{id}/positions", other.getId()).with(TestAuth.admin())).andExpect(jsonPath("$", hasSize(0)));
        mvc.perform(get("/api/v1/accounts/{id}/orders", other.getId()).with(TestAuth.admin())).andExpect(jsonPath("$", hasSize(0)));
        mvc.perform(get("/api/v1/accounts/{id}/cash", other.getId()).with(TestAuth.admin()))
                .andExpect(jsonPath("$.total").value("15000.0000"));

        assertThat(strategies.findByAccountIdOrderByIdAsc(other.getId())).isEmpty();
        assertThat(decisions.findByAccountIdOrderByDecidedAtDesc(mine.getId())).hasSize(1);
        assertThat(contracts.findById(call.getId()).orElseThrow().getOccSymbol()).isEqualTo(occ);
    }
}
