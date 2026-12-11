package com.aioptionstrading.strategy.evaluation;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class StrategyRankerTest {

    private final ChainSnapshot chain = TestChains.standard();
    private final StrategyRegistry registry = StrategyRegistry.defaults();
    private final StrategyEvaluator evaluator = new StrategyEvaluator(registry, TestChains.PRICING,
            LiquidityPolicy.defaults(), CostModel.defaults());
    private final StrategyRanker ranker = new StrategyRanker(registry);

    private List<StrategyEvaluation> evaluateAll(Holdings holdings, Outlook outlook) {
        return new CandidateGenerator(GenerationPolicy.defaults(), TestChains.PRICING).generate(chain, holdings)
                .stream().map(c -> evaluator.evaluate(c, chain.underlyingPrice(), outlook)).toList();
    }

    private static PortfolioContext cash(String amount) {
        return new PortfolioContext(new BigDecimal(amount), BigDecimal.ZERO, null, Map.of());
    }

    @Test
    void bullishViewRanksBullishDefinedRiskStrategies() {
        RankingResult result = ranker.rank(evaluateAll(Holdings.cashOnly(new BigDecimal("20000")),
                new Outlook(0.35, 0.25, "test bullish view")),
                new MarketRegime(MarketRegime.Direction.BULLISH, MarketRegime.Volatility.NORMAL), cash("20000"));
        assertThat(result.noTrade()).isFalse();
        assertThat(result.ranked()).allMatch(r -> r.evaluation().definition().executionEligible());
        assertThat(result.ranked()).allMatch(r -> r.evaluation().type().bias() != MarketBias.BEARISH);
        assertThat(result.ranked()).isSortedAccordingTo(
                (a, b) -> Double.compare(b.score(), a.score()));
        assertThat(result.rejected()).anySatisfy(r -> {
            assertThat(r.evaluation().type()).isEqualTo(StrategyType.SHORT_STRANGLE);
            assertThat(r.reasons()).anyMatch(s -> s.contains("Not eligible for execution"));
            assertThat(r.reasons()).anyMatch(s -> s.contains("unbounded"));
        });
        assertThat(result.rejected()).anySatisfy(r -> {
            assertThat(r.evaluation().type()).isEqualTo(StrategyType.LONG_PUT);
            assertThat(r.reasons()).anyMatch(s -> s.contains("Conflicts with the bullish"));
        });
        assertThat(result.registryVersion()).isEqualTo(StrategyRegistry.CURRENT_VERSION);
    }

    @Test
    void noEdgeMeansNoTrade() {
        RankingResult result = ranker.rank(evaluateAll(Holdings.cashOnly(new BigDecimal("20000")),
                new Outlook(0.04, 0.25, "risk-neutral")),
                new MarketRegime(MarketRegime.Direction.UNCLEAR, MarketRegime.Volatility.NORMAL), cash("20000"));
        assertThat(result.noTrade()).isTrue();
        assertThat(result.best()).isEmpty();
        assertThat(result.rejected()).isNotEmpty().allMatch(r -> !r.reasons().isEmpty());
    }

    @Test
    void capitalAndDeltaLimitsReject() {
        Outlook bullish = new Outlook(0.35, 0.25, "test");
        MarketRegime regime = new MarketRegime(MarketRegime.Direction.BULLISH, MarketRegime.Volatility.NORMAL);
        RankingResult poor = ranker.rank(evaluateAll(Holdings.cashOnly(new BigDecimal("50")), bullish), regime,
                cash("50"));
        assertThat(poor.noTrade()).isTrue();
        assertThat(poor.rejected()).anyMatch(r -> r.reasons().stream().anyMatch(s -> s.startsWith("Needs ")));

        PortfolioContext crowded = new PortfolioContext(new BigDecimal("20000"), new BigDecimal("480"),
                new BigDecimal("500"), Map.of());
        RankingResult limited = ranker.rank(evaluateAll(Holdings.cashOnly(new BigDecimal("20000")), bullish), regime,
                crowded);
        assertThat(limited.rejected()).anyMatch(r -> r.evaluation().type() == StrategyType.LONG_CALL
                && r.reasons().stream().anyMatch(s -> s.startsWith("Net delta would be")));
    }

    @Test
    void coveredCallNeedsNoNewCashForHeldShares() {
        StrategyEvaluation coveredCall = evaluateAll(new Holdings(100, BigDecimal.ZERO), new Outlook(0.2, 0.25, "t"))
                .stream().filter(e -> e.type() == StrategyType.COVERED_CALL).findFirst().orElseThrow();
        assertThat(StrategyRanker.cashRequired(coveredCall)).isEqualByComparingTo(
                coveredCall.modeledValue().roundTripCost().divide(BigDecimal.valueOf(2)));
        assertThat(coveredCall.capitalRequired()).isGreaterThan(new BigDecimal("9000"));
    }

    @Test
    void historicalEvidenceRaisesScore() {
        Outlook bullish = new Outlook(0.35, 0.25, "test");
        MarketRegime regime = new MarketRegime(MarketRegime.Direction.BULLISH, MarketRegime.Volatility.NORMAL);
        List<StrategyEvaluation> evaluations = evaluateAll(Holdings.cashOnly(new BigDecimal("20000")), bullish);
        RankingResult without = ranker.rank(evaluations, regime, cash("20000"));
        RankingResult with = ranker.rank(evaluations, regime, new PortfolioContext(new BigDecimal("20000"),
                BigDecimal.ZERO, null, Map.of(StrategyType.BULL_CALL_SPREAD, 1.0)));
        double before = without.ranked().stream().filter(r -> r.evaluation().type() == StrategyType.BULL_CALL_SPREAD)
                .findFirst().orElseThrow().score();
        double after = with.ranked().stream().filter(r -> r.evaluation().type() == StrategyType.BULL_CALL_SPREAD)
                .findFirst().orElseThrow().score();
        assertThat(after).isEqualTo(before * 2, org.assertj.core.api.Assertions.within(1e-9));
    }

    @Test
    void capitalIncludesEntryCosts() {
        StrategyEvaluation longCall = evaluateAll(Holdings.cashOnly(new BigDecimal("20000")), new Outlook(0.35, 0.25, "t"))
                .stream().filter(e -> e.type() == StrategyType.LONG_CALL).findFirst().orElseThrow();
        BigDecimal entry = longCall.modeledValue().roundTripCost().divide(BigDecimal.valueOf(2));
        assertThat(longCall.capitalRequired()).isEqualByComparingTo(longCall.payoff().netDebit().add(entry));
        assertThat(StrategyRanker.cashRequired(longCall)).isGreaterThan(longCall.payoff().netDebit());
    }

    @Test
    void heldSharesAreNotCountedTwiceForDelta() {
        StrategyEvaluation coveredCall = evaluateAll(new Holdings(100, BigDecimal.ZERO), new Outlook(0.2, 0.25, "t"))
                .stream().filter(e -> e.type() == StrategyType.COVERED_CALL).findFirst().orElseThrow();
        // The strategy's own delta includes the 100 shares; the trade itself only sells a call.
        assertThat(coveredCall.greeks().delta()).isGreaterThan(new BigDecimal("50"));
        assertThat(StrategyRanker.incrementalDelta(coveredCall)).isNegative();
    }
}
