package com.aioptionstrading.paper.app;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.aioptionstrading.market.OptionRight;
import com.aioptionstrading.marketdata.DataProvenance;
import com.aioptionstrading.marketdata.unusualwhales.UnusualWhalesChainMapper;
import com.aioptionstrading.marketdata.unusualwhales.UnusualWhalesStrategyInputs;
import com.aioptionstrading.marketdata.unusualwhales.WhalesSignals;
import com.aioptionstrading.paper.Candidate;
import com.aioptionstrading.paper.PaperPortfolioConfig;
import com.aioptionstrading.strategy.evaluation.MarketRegime;
import com.aioptionstrading.strategy.evaluation.Outlook;
import com.aioptionstrading.strategy.evaluation.StrategyRegistry;
import com.aioptionstrading.strategy.evaluation.TestChains;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import com.aioptionstrading.strategy.evaluation.ChainSnapshot;
import com.aioptionstrading.strategy.evaluation.OptionQuote;
import java.util.Optional;
import org.junit.jupiter.api.Test;

class StrategyCandidateSourceTest {

    private static final Instant NOW = Instant.parse("2027-01-04T15:00:00Z");

    private final UnusualWhalesStrategyInputs inputs = mock(UnusualWhalesStrategyInputs.class);
    private final Clock clock = Clock.fixed(NOW, ZoneOffset.UTC);

    private StrategyCandidateSource source(List<String> tickers) {
        return new StrategyCandidateSource(() -> tickers, inputs, StrategyRegistry.defaults(),
                new StrategyCandidateSource.Settings(5, Duration.ofMinutes(30), 2, Duration.ofHours(24),
                        new BigDecimal("0.20"), new BigDecimal("0.65")),
                clock);
    }

    private void read(MarketRegime.Direction direction, boolean fresh) {
        read(direction, fresh, TestChains.standard());
    }

    private void read(MarketRegime.Direction direction, boolean fresh, ChainSnapshot chain) {
        DataProvenance price = new DataProvenance("unusual-whales", "test", NOW, NOW);
        UnusualWhalesStrategyInputs.Inputs in = new UnusualWhalesStrategyInputs.Inputs(
                new UnusualWhalesChainMapper.Mapped(chain, true, 0, 0, 0, true),
                new WhalesSignals(new MarketRegime(direction, MarketRegime.Volatility.NORMAL),
                        new Outlook(0.0, 0.25, "test"), List.of("test")),
                price, fresh, price, 3, NOW, fresh ? List.of() : List.of("The price is 40 minutes old"));
        when(inputs.load(eq("XYZ"), anyInt(), any())).thenReturn(in);
    }

    private static PaperPortfolioConfig portfolio(String risk) {
        return PaperPortfolioConfig.small().withRiskPerPosition(new BigDecimal(risk));
    }

    @Test
    void aBullishReadGivesALongCallWithinTheBudget() {
        read(MarketRegime.Direction.BULLISH, true);
        List<Candidate> ideas = source(List.of("XYZ")).candidates(portfolio("0.20"), NOW);

        assertThat(ideas).singleElement().satisfies(c -> {
            assertThat(c.contract().right()).isEqualTo(OptionRight.CALL);
            assertThat(c.underlying()).isEqualTo("XYZ");
            assertThat(c.id()).isEqualTo(c.contract().compact());
            assertThat(c.deltaPerShare()).isPositive();
            assertThat(c.rationale()).contains("long call", "bullish");
        });
    }

    @Test
    void aBearishReadGivesALongPut() {
        read(MarketRegime.Direction.BEARISH, true);
        assertThat(source(List.of("XYZ")).candidates(portfolio("0.20"), NOW)).singleElement()
                .satisfies(c -> assertThat(c.contract().right()).isEqualTo(OptionRight.PUT));
    }

    @Test
    void anUnclearReadOrAStalePriceIsNoIdea() {
        read(MarketRegime.Direction.UNCLEAR, true);
        StrategyCandidateSource unclear = source(List.of("XYZ"));
        assertThat(unclear.candidates(portfolio("0.20"), NOW)).isEmpty();
        assertThat(unclear.looks()).singleElement().satisfies(l -> assertThat(l.outcome()).contains("unclear"));

        read(MarketRegime.Direction.BULLISH, false);
        StrategyCandidateSource stale = source(List.of("XYZ"));
        assertThat(stale.candidates(portfolio("0.20"), NOW)).isEmpty();
        assertThat(stale.looks()).singleElement().satisfies(l -> assertThat(l.outcome()).contains("stale"));
    }

    @Test
    void aSmallBudgetStepsToACheaperStrikeWithEnoughDeltaOrNoIdea() {
        read(MarketRegime.Direction.BULLISH, true);
        Candidate cheap = source(List.of("XYZ")).candidates(portfolio("0.04"), NOW).get(0);
        BigDecimal cost = TestChains.standard().find(cheap.contract().expiration(), OptionRight.CALL,
                cheap.contract().strike()).orElseThrow().ask().multiply(BigDecimal.valueOf(100)).add(new BigDecimal("0.65"));
        assertThat(cost).isLessThanOrEqualTo(new BigDecimal("200"));
        assertThat(cheap.deltaPerShare()).isGreaterThanOrEqualTo(new BigDecimal("0.20"));
        assertThat(cheap.rationale()).contains("cheaper strike");

        StrategyCandidateSource tiny = source(List.of("XYZ"));
        assertThat(tiny.candidates(portfolio("0.001"), NOW)).isEmpty();
        assertThat(tiny.looks()).singleElement().satisfies(l -> assertThat(l.outcome()).contains("costs 5"));
    }

    @Test
    void inputsAreReadOncePerRefreshAndTickersAreCapped() {
        read(MarketRegime.Direction.BULLISH, true);
        StrategyCandidateSource s = source(List.of("XYZ"));
        s.candidates(portfolio("0.20"), NOW);
        s.candidates(PaperPortfolioConfig.large(), NOW.plusSeconds(600));
        verify(inputs, times(1)).load(eq("XYZ"), anyInt(), any());
        s.candidates(portfolio("0.20"), NOW.plus(Duration.ofMinutes(31)));
        verify(inputs, times(2)).load(eq("XYZ"), anyInt(), any());
    }

    @Test
    void aCachedReadWhosePriceHasAgedPastFifteenMinutesIsReadAgain() {
        read(MarketRegime.Direction.BULLISH, true);
        StrategyCandidateSource s = source(List.of("XYZ"));
        s.candidates(portfolio("0.20"), NOW);
        s.candidates(portfolio("0.20"), NOW.plus(Duration.ofMinutes(16)));
        verify(inputs, times(2)).load(eq("XYZ"), anyInt(), any());
    }

    @Test
    void theBudgetFollowsCurrentEquityTheWayTheEngineSizesOrders() {
        read(MarketRegime.Direction.BULLISH, true);
        PaperPortfolioConfig reinvesting = portfolio("0.001").withReinvest(true);
        StrategyCandidateSource grown = new StrategyCandidateSource(() -> List.of("XYZ"), inputs,
                StrategyRegistry.defaults(), new StrategyCandidateSource.Settings(5, Duration.ofMinutes(30), 2,
                        Duration.ofHours(24), new BigDecimal("0.20"), new BigDecimal("0.65")),
                id -> Optional.of(new BigDecimal("1000000")), clock);

        assertThat(source(List.of("XYZ")).candidates(reinvesting, NOW)).isEmpty();
        assertThat(grown.candidates(reinvesting, NOW)).hasSize(1);
        assertThat(grown.sizingCapital(reinvesting.withReinvest(false))).isEqualByComparingTo("5000");
    }

    @Test
    void aGreekTheProviderLeftOutComesFromTheModelNotZero() {
        ChainSnapshot standard = TestChains.standard();
        ChainSnapshot noVega = new ChainSnapshot(standard.underlying(), standard.underlyingPrice(), standard.asOf(),
                standard.tradeDate(), standard.options().stream().map(q -> new OptionQuote(q.symbol(), q.bid(), q.ask(),
                        q.impliedVolatility(), q.delta(), q.gamma(), q.theta(), null, q.volume(), q.openInterest(),
                        q.multiplier())).toList());
        read(MarketRegime.Direction.BULLISH, true, noVega);

        assertThat(source(List.of("XYZ")).candidates(portfolio("0.20"), NOW)).singleElement()
                .satisfies(c -> assertThat(c.vegaPerShare()).isPositive());
    }
}
