package com.aioptionstrading.strategy.evaluation;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.math.BigDecimal;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;

class CandidateGeneratorTest {

    private final CandidateGenerator generator = new CandidateGenerator(GenerationPolicy.defaults(), TestChains.PRICING);

    private Set<StrategyType> types(List<Candidate> candidates) {
        return candidates.stream().map(Candidate::type).collect(Collectors.toSet());
    }

    @Test
    void cashOnlyAccountGetsAllNonCoveredTemplates() {
        List<Candidate> candidates = generator.generate(TestChains.standard(), Holdings.cashOnly(new BigDecimal("50000")));
        assertThat(types(candidates)).contains(StrategyType.LONG_CALL, StrategyType.LONG_PUT,
                StrategyType.BULL_CALL_SPREAD, StrategyType.BEAR_PUT_SPREAD, StrategyType.BULL_PUT_SPREAD,
                StrategyType.BEAR_CALL_SPREAD, StrategyType.IRON_CONDOR, StrategyType.LONG_CALL_BUTTERFLY,
                StrategyType.LONG_STRADDLE, StrategyType.LONG_STRANGLE, StrategyType.CALL_CALENDAR,
                StrategyType.CALL_DIAGONAL, StrategyType.LEAPS_CALL, StrategyType.POOR_MANS_COVERED_CALL,
                StrategyType.CASH_SECURED_PUT, StrategyType.SHORT_STRADDLE, StrategyType.SHORT_STRANGLE,
                StrategyType.NAKED_CALL, StrategyType.CALL_RATIO_SPREAD);
        assertThat(types(candidates)).doesNotContain(StrategyType.COVERED_CALL, StrategyType.PROTECTIVE_PUT,
                StrategyType.COLLAR);
    }

    @Test
    void sharesUnlockCoveredStrategies() {
        List<Candidate> candidates = generator.generate(TestChains.standard(), new Holdings(200, BigDecimal.ZERO));
        assertThat(types(candidates)).contains(StrategyType.COVERED_CALL, StrategyType.PROTECTIVE_PUT,
                StrategyType.COLLAR);
        assertThat(types(candidates)).doesNotContain(StrategyType.CASH_SECURED_PUT);
        assertThat(candidates.stream().filter(c -> c.type() == StrategyType.COVERED_CALL).findFirst().orElseThrow()
                .usesHeldShares()).isTrue();
    }

    @Test
    void primaryExpiryIsClosestToPreferredInsideWindow() {
        ChainSnapshot chain = TestChains.standard();
        assertThat(generator.primaryExpiry(chain)).contains(TestChains.TRADE_DATE.plusDays(75));
        ChainSnapshot shortOnly = TestChains.chain(100, 0.25, 7, 14);
        assertThat(generator.primaryExpiry(shortOnly)).isEmpty();
        assertThat(generator.generate(shortOnly, Holdings.cashOnly(BigDecimal.TEN))).isEmpty();
    }

    @Test
    void creditSpreadSellsTheStrikeNearerTheMoney() {
        Candidate spread = generator.generate(TestChains.standard(), Holdings.cashOnly(BigDecimal.ZERO)).stream()
                .filter(c -> c.type() == StrategyType.BULL_PUT_SPREAD).findFirst().orElseThrow();
        Leg sold = spread.legs().stream().filter(l -> l.side().sign() < 0).findFirst().orElseThrow();
        Leg bought = spread.legs().stream().filter(l -> l.side().sign() > 0).findFirst().orElseThrow();
        assertThat(sold.option().strike()).isGreaterThan(bought.option().strike());
    }

    @Test
    void sharesAlreadyCoveringCallsCannotCoverAnother() {
        List<Candidate> candidates = generator.generate(TestChains.standard(),
                new Holdings(100, BigDecimal.ZERO, 100));
        assertThat(types(candidates)).contains(StrategyType.PROTECTIVE_PUT)
                .doesNotContain(StrategyType.COVERED_CALL, StrategyType.COLLAR);
    }

    @Test
    void poorMansCoveredCallLongOutlivesItsShort() {
        Candidate pmcc = generator.generate(TestChains.standard(), Holdings.cashOnly(BigDecimal.ZERO)).stream()
                .filter(c -> c.type() == StrategyType.POOR_MANS_COVERED_CALL).findFirst().orElseThrow();
        Leg longLeg = pmcc.legs().stream().filter(l -> l.side().sign() > 0).findFirst().orElseThrow();
        Leg shortLeg = pmcc.legs().stream().filter(l -> l.side().sign() < 0).findFirst().orElseThrow();
        assertThat(longLeg.option().expiration()).isAfter(shortLeg.option().expiration());
        // With no expiry after the primary one there is nothing to build a LEAPS on.
        assertThat(types(generator.generate(TestChains.chain(100, 0.25, 75), Holdings.cashOnly(BigDecimal.ZERO))))
                .doesNotContain(StrategyType.POOR_MANS_COVERED_CALL, StrategyType.LEAPS_CALL);
        assertThatThrownBy(() -> new GenerationPolicy(30, 120, 75, 21, 30))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void coveredStructuresHoldTheSharesTheirContractDelivers() {
        ChainSnapshot standard = TestChains.standard();
        ChainSnapshot adjusted = new ChainSnapshot(standard.underlying(), standard.underlyingPrice(), standard.asOf(),
                standard.tradeDate(), standard.options().stream().map(o -> new OptionQuote(o.symbol(), o.bid(),
                        o.ask(), o.impliedVolatility(), o.delta(), o.gamma(), o.theta(), o.vega(), o.volume(),
                        o.openInterest(), 150)).toList());
        Candidate covered = generator.generate(adjusted, new Holdings(150, BigDecimal.ZERO)).stream()
                .filter(c -> c.type() == StrategyType.COVERED_CALL).findFirst().orElseThrow();
        assertThat(covered.legs().stream().filter(Leg::isStock).mapToLong(Leg::signedUnits).sum()).isEqualTo(150);
        assertThat(types(generator.generate(adjusted, new Holdings(100, BigDecimal.ZERO))))
                .doesNotContain(StrategyType.COVERED_CALL, StrategyType.COLLAR, StrategyType.PROTECTIVE_PUT);
    }
}
