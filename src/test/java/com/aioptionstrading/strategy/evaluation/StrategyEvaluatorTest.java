package com.aioptionstrading.strategy.evaluation;

import static com.aioptionstrading.strategy.evaluation.TestChains.get;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

import com.aioptionstrading.market.OccSymbol;
import com.aioptionstrading.market.OptionRight;
import com.aioptionstrading.strategy.LegSide;
import java.math.BigDecimal;
import java.util.List;
import org.junit.jupiter.api.Test;

class StrategyEvaluatorTest {

    private final ChainSnapshot chain = TestChains.standard();
    private final StrategyEvaluator evaluator = new StrategyEvaluator(StrategyRegistry.defaults(),
            TestChains.PRICING, LiquidityPolicy.defaults(), CostModel.defaults());
    private final Outlook neutral = new Outlook(0.04, 0.25, "risk-neutral test outlook");

    private StrategyEvaluation evaluate(StrategyType type, Leg... legs) {
        return evaluator.evaluate(new Candidate(type, "XYZ", List.of(legs), type.name()), chain.underlyingPrice(),
                neutral);
    }

    @Test
    void creditSpreadCapitalIsWidthLessCreditPlusEntryCost() {
        StrategyEvaluation e = evaluate(StrategyType.BULL_PUT_SPREAD,
                TestChains.sell(get(chain, 45, OptionRight.PUT, 95)),
                TestChains.buy(get(chain, 45, OptionRight.PUT, 90)));
        assertThat(e.payoff().netDebit()).isNegative();
        assertThat(e.capitalRequired()).isEqualByComparingTo(
                new BigDecimal("500").add(e.payoff().netDebit())
                        .add(e.modeledValue().roundTripCost().divide(BigDecimal.valueOf(2))));
    }

    @Test
    void unboundedLossNeedsUnknownCapital() {
        StrategyEvaluation e = evaluate(StrategyType.NAKED_CALL, TestChains.sell(get(chain, 45, OptionRight.CALL, 110)));
        assertThat(e.capitalRequired()).isNull();
        assertThat(e.definition().executionEligible()).isFalse();
    }

    @Test
    void positionGreeksScaleByMultiplierAndSide() {
        OptionQuote call = get(chain, 45, OptionRight.CALL, 100);
        StrategyEvaluation e = evaluate(StrategyType.LONG_CALL, TestChains.buy(call));
        assertThat(e.greeks().delta()).isEqualByComparingTo(call.delta().multiply(BigDecimal.valueOf(100)).setScale(4));
        assertThat(e.greeks().theta()).isNegative();
        assertThat(e.greeks().modeled()).isFalse();
    }

    @Test
    void missingGreeksAreModeledAndFlagged() {
        OptionQuote withGreeks = get(chain, 45, OptionRight.CALL, 100);
        OptionQuote bare = new OptionQuote(withGreeks.symbol(), withGreeks.bid(), withGreeks.ask(),
                withGreeks.impliedVolatility(), null, null, null, null, 800, 2_000, 100);
        StrategyEvaluation modeled = evaluate(StrategyType.LONG_CALL, TestChains.buy(bare));
        StrategyEvaluation quoted = evaluate(StrategyType.LONG_CALL, TestChains.buy(withGreeks));
        assertThat(modeled.greeks().modeled()).isTrue();
        assertThat(modeled.greeks().delta().doubleValue()).isCloseTo(quoted.greeks().delta().doubleValue(), within(0.01));
        assertThat(modeled.assumptions()).anyMatch(a -> a.contains("Black-Scholes"));
    }

    @Test
    void wideSpreadsAndThinInterestFailLiquidity() {
        OptionQuote good = get(chain, 45, OptionRight.CALL, 100);
        OptionQuote wide = new OptionQuote(good.symbol(), new BigDecimal("2.00"), new BigDecimal("4.00"),
                good.impliedVolatility(), good.delta(), good.gamma(), good.theta(), good.vega(), 800, 2_000, 100);
        OptionQuote thin = new OptionQuote(good.symbol(), good.bid(), good.ask(), good.impliedVolatility(),
                good.delta(), good.gamma(), good.theta(), good.vega(), 10, 300, 100);
        assertThat(evaluate(StrategyType.LONG_CALL, TestChains.buy(good)).liquidity().status())
                .isEqualTo(LiquidityAssessment.Status.PASS);
        assertThat(evaluate(StrategyType.LONG_CALL, TestChains.buy(wide)).liquidity().status())
                .isEqualTo(LiquidityAssessment.Status.FAIL);
        LiquidityAssessment thinResult = evaluate(StrategyType.LONG_CALL, TestChains.buy(thin)).liquidity();
        assertThat(thinResult.status()).isEqualTo(LiquidityAssessment.Status.WARN);
        assertThat(thinResult.score()).isLessThan(1.0);
        assertThat(thinResult.issues()).hasSize(2);
    }

    @Test
    void fairlyPricedOptionHasNearZeroValueBeforeCostsUnderRiskNeutralOutlook() {
        OptionQuote call = get(chain, 45, OptionRight.CALL, 100);
        ModeledValue v = evaluate(StrategyType.LONG_CALL, TestChains.buy(call)).modeledValue();
        // Under a risk-neutral outlook the expected payoff equals the forward value of the premium.
        double premium = call.mid().doubleValue() * 100;
        double carry = premium * (Math.exp(0.04 * 45 / 365.0) - 1);
        assertThat(v.expectedPnl().doubleValue()).isCloseTo(carry, within(3.0));
        assertThat(v.financingCost().doubleValue()).isCloseTo(carry, within(0.5));
        assertThat(v.expectedPnlAfterCosts()).isNegative();
        assertThat(v.probabilityOfProfit()).isBetween(0.2, 0.5);
    }

    @Test
    void bullishOutlookRaisesValueOfLongCall() {
        OptionQuote call = get(chain, 45, OptionRight.CALL, 100);
        Candidate c = new Candidate(StrategyType.LONG_CALL, "XYZ", List.of(TestChains.buy(call)), "long call");
        ModeledValue bullish = evaluator.evaluate(c, chain.underlyingPrice(), new Outlook(0.40, 0.25, "test")).modeledValue();
        ModeledValue bearish = evaluator.evaluate(c, chain.underlyingPrice(), new Outlook(-0.40, 0.25, "test")).modeledValue();
        assertThat(bullish.expectedPnlAfterCosts()).isPositive();
        assertThat(bearish.expectedPnlAfterCosts()).isNegative();
    }

    @Test
    void recordsRegistryVersion() {
        StrategyEvaluation e = evaluate(StrategyType.LONG_PUT, TestChains.buy(get(chain, 45, OptionRight.PUT, 100)));
        assertThat(e.assumptions()).contains("Registry version " + StrategyRegistry.CURRENT_VERSION);
        assertThat(e.definition().registryVersion()).isEqualTo(StrategyRegistry.CURRENT_VERSION);
    }

    @Test
    void registryKeepsUnsafeStrategiesAnalysisOnly() {
        StrategyRegistry registry = StrategyRegistry.defaults();
        assertThat(registry.definitions()).allMatch(StrategyDefinition::analysisSupported);
        assertThat(registry.definition(StrategyType.SHORT_STRANGLE).executionEligible()).isFalse();
        assertThat(registry.definition(StrategyType.IRON_CONDOR).executionEligible()).isTrue();
        StrategyRegistry disabled = StrategyRegistry.withExecutionDisabled("2026.12.1",
                java.util.Set.of(StrategyType.IRON_CONDOR));
        assertThat(disabled.definition(StrategyType.IRON_CONDOR).executionEligible()).isFalse();
        assertThat(disabled.version()).isEqualTo("2026.12.1");
    }

    @Test
    void occSymbolsInLiquidityIssuesAreReadable() {
        OccSymbol symbol = get(chain, 45, OptionRight.CALL, 100).symbol();
        assertThat(symbol.canonical()).startsWith("XYZ");
        assertThat(LegSide.SELL.sign()).isEqualTo(-1);
    }
}
