package com.aioptionstrading.strategy.trial;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.aioptionstrading.strategy.evaluation.CandidateGenerator;
import com.aioptionstrading.strategy.evaluation.ChainSnapshot;
import com.aioptionstrading.strategy.evaluation.CostModel;
import com.aioptionstrading.strategy.evaluation.GenerationPolicy;
import com.aioptionstrading.strategy.evaluation.Holdings;
import com.aioptionstrading.strategy.evaluation.LiquidityPolicy;
import com.aioptionstrading.strategy.evaluation.MarketBias;
import com.aioptionstrading.strategy.evaluation.MarketRegime;
import com.aioptionstrading.strategy.evaluation.MarketRegime.Direction;
import com.aioptionstrading.strategy.evaluation.MarketRegime.Volatility;
import com.aioptionstrading.strategy.evaluation.OptionQuote;
import com.aioptionstrading.strategy.evaluation.Outlook;
import com.aioptionstrading.strategy.evaluation.PortfolioContext;
import com.aioptionstrading.strategy.evaluation.StrategyEvaluator;
import com.aioptionstrading.strategy.evaluation.StrategyRanker;
import com.aioptionstrading.strategy.evaluation.StrategyRegistry;
import com.aioptionstrading.strategy.evaluation.TestChains;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class SignalTrialTest {

    private final SignalTrial trial = new SignalTrial(
            new CandidateGenerator(GenerationPolicy.defaults(), TestChains.PRICING),
            new StrategyEvaluator(StrategyRegistry.defaults(), TestChains.PRICING, LiquidityPolicy.defaults(),
                    CostModel.defaults()),
            new StrategyRanker(StrategyRegistry.defaults()), 30);

    private final ChainSnapshot chain = TestChains.standard();
    private final Holdings holdings = Holdings.cashOnly(new BigDecimal("100000"));
    private final PortfolioContext portfolio =
            new PortfolioContext(new BigDecimal("100000"), BigDecimal.ZERO, null, Map.of());

    @Test
    void theBaselineKnowsNoDirectionAndModelsWithTheChainsOwnIv() {
        SignalTrial.Comparison comparison = trial.run(chain, holdings, portfolio,
                new MarketRegime(Direction.BEARISH, Volatility.HIGH), new Outlook(0, 0.40, "provider"), "unusual_whales",
                List.of("Flow 20% bullish"));

        assertThat(comparison.underlying()).isEqualTo("XYZ");
        assertThat(comparison.signalSource()).isEqualTo("unusual_whales");
        assertThat(comparison.candidates()).isPositive();
        assertThat(comparison.baseline().regime())
                .isEqualTo(new MarketRegime(Direction.UNCLEAR, Volatility.NORMAL));
        assertThat(comparison.baseline().outlook().annualVolatility()).isEqualTo(0.25, org.assertj.core.data.Offset.offset(1e-9));
        assertThat(comparison.baseline().outlook().source()).contains("45 days");
        assertThat(comparison.withSignals().outlook().annualVolatility()).isEqualTo(0.40);
        assertThat(comparison.evidence()).containsExactly("Flow 20% bullish");
        assertThat(comparison.notes()).isEmpty();
    }

    @Test
    void aBullishReadKeepsOutTheBearishStrategiesTheBaselineAllows() {
        SignalTrial.Comparison comparison = trial.run(chain, holdings, portfolio,
                new MarketRegime(Direction.BULLISH, Volatility.NORMAL), null, "unusual_whales", List.of());

        // With zero drift the test chain's bearish trades have a small positive edge, so the
        // baseline ranks them; a bullish read conflicts with them and rejects them.
        assertThat(comparison.baseline().ranking().ranked())
                .anyMatch(r -> r.evaluation().type().bias() == MarketBias.BEARISH);
        assertThat(comparison.withSignals().ranking().ranked())
                .noneMatch(r -> r.evaluation().type().bias() == MarketBias.BEARISH);
        assertThat(comparison.typesRankedOnlyInBaseline())
                .isNotEmpty()
                .allMatch(t -> t.bias() == MarketBias.BEARISH);
        assertThat(comparison.choiceChanged()).isTrue();
        assertThat(comparison.notes()).anyMatch(n -> n.contains("no outlook"));
    }

    @Test
    void theSameReadAsTheBaselineChangesNothing() {
        SignalTrial.Comparison comparison = trial.run(chain, holdings, portfolio,
                new MarketRegime(Direction.UNCLEAR, Volatility.NORMAL), null, "unusual_whales", List.of());

        assertThat(comparison.choiceChanged()).isFalse();
        assertThat(comparison.typesRankedOnlyWithSignals()).isEmpty();
        assertThat(comparison.typesRankedOnlyInBaseline()).isEmpty();
        if (comparison.baseline().ranking().best().isPresent()) {
            assertThat(comparison.bestScoreDifference()).isEqualByComparingTo("0");
        }
    }

    @Test
    void aChainWithoutIvFallsBackToTheProvidersOutlookOrStops() {
        List<OptionQuote> noIv = chain.options().stream()
                .map(q -> new OptionQuote(q.symbol(), q.bid(), q.ask(), null, q.delta(), q.gamma(), q.theta(),
                        q.vega(), q.volume(), q.openInterest(), q.multiplier()))
                .toList();
        ChainSnapshot bare = new ChainSnapshot(chain.underlying(), chain.underlyingPrice(), chain.asOf(),
                chain.tradeDate(), noIv);
        MarketRegime regime = new MarketRegime(Direction.BULLISH, Volatility.NORMAL);

        SignalTrial.Comparison comparison =
                trial.run(bare, holdings, portfolio, regime, new Outlook(0, 0.3, "provider"), "unusual_whales", List.of());
        assertThat(comparison.baseline().outlook().source()).isEqualTo("provider");
        assertThat(comparison.notes()).anyMatch(n -> n.contains("no at-the-money IV"));

        assertThatThrownBy(() -> trial.run(bare, holdings, portfolio, regime, null, "unusual_whales", List.of()))
                .isInstanceOf(IllegalStateException.class);
    }

    @Test
    void anExpiryWithoutIvIsSkippedForTheNextOneThatHasIt() {
        LocalDate nearest = chain.expirations().stream()
                .min(java.util.Comparator.comparingLong(e -> Math.abs(chain.daysToExpiry(e) - 30)))
                .orElseThrow();
        List<OptionQuote> partial = chain.options().stream()
                .map(q -> !q.expiration().equals(nearest) ? q
                        : new OptionQuote(q.symbol(), q.bid(), q.ask(), null, q.delta(), q.gamma(), q.theta(),
                                q.vega(), q.volume(), q.openInterest(), q.multiplier()))
                .toList();
        ChainSnapshot gappy = new ChainSnapshot(chain.underlying(), chain.underlyingPrice(), chain.asOf(),
                chain.tradeDate(), partial);

        Outlook outlook = trial.atTheMoneyOutlook(gappy).orElseThrow();

        assertThat(outlook.source()).doesNotContain(chain.daysToExpiry(nearest) + " days");
        assertThat(outlook.annualVolatility()).isPositive();
        SignalTrial.Comparison comparison = trial.run(gappy, holdings, portfolio,
                new MarketRegime(Direction.BULLISH, Volatility.NORMAL), null, "unusual_whales", List.of());
        assertThat(comparison.baseline().outlook().source()).startsWith("chain at-the-money IV");
        assertThat(comparison.notes()).noneMatch(n -> n.contains("no at-the-money IV"));
    }
}
