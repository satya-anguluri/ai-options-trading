package com.aioptionstrading.strategy.evaluation;

import static com.aioptionstrading.strategy.evaluation.TestChains.at;
import static com.aioptionstrading.strategy.evaluation.TestChains.get;
import static org.assertj.core.api.Assertions.assertThat;

import com.aioptionstrading.market.OptionRight;
import com.aioptionstrading.strategy.LegSide;
import java.math.BigDecimal;
import java.util.List;
import org.junit.jupiter.api.Test;

class PayoffCalculatorTest {

    private final ChainSnapshot chain = TestChains.standard();
    private final PayoffCalculator calculator = new PayoffCalculator(TestChains.PRICING);

    @Test
    void longCallHasCappedLossAndUnlimitedProfit() {
        List<Leg> legs = List.of(at(get(chain, 45, OptionRight.CALL, 100), LegSide.BUY, 1, "3.50"));
        PayoffProfile p = calculator.analyze(legs);
        assertThat(p.modeled()).isFalse();
        assertThat(p.netDebit()).isEqualByComparingTo("350");
        assertThat(p.maxLoss()).isEqualByComparingTo("350");
        assertThat(p.unboundedProfit()).isTrue();
        assertThat(p.breakEvens()).usingElementComparator(BigDecimal::compareTo).containsExactly(new BigDecimal("103.5"));
        assertThat(calculator.pnlAt(legs, new BigDecimal("110"))).isEqualByComparingTo("650");
    }

    @Test
    void bullCallSpreadIsBoundedBothWays() {
        List<Leg> legs = List.of(
                at(get(chain, 45, OptionRight.CALL, 95), LegSide.BUY, 1, "7.00"),
                at(get(chain, 45, OptionRight.CALL, 105), LegSide.SELL, 1, "2.00"));
        PayoffProfile p = calculator.analyze(legs);
        assertThat(p.maxLoss()).isEqualByComparingTo("500");
        assertThat(p.maxProfit()).isEqualByComparingTo("500");
        assertThat(p.breakEvens()).usingElementComparator(BigDecimal::compareTo).containsExactly(new BigDecimal("100"));
    }

    @Test
    void ironCondorHasTwoBreakEvens() {
        List<Leg> legs = List.of(
                at(get(chain, 45, OptionRight.PUT, 85), LegSide.BUY, 1, "0.50"),
                at(get(chain, 45, OptionRight.PUT, 90), LegSide.SELL, 1, "1.20"),
                at(get(chain, 45, OptionRight.CALL, 110), LegSide.SELL, 1, "1.10"),
                at(get(chain, 45, OptionRight.CALL, 115), LegSide.BUY, 1, "0.40"));
        PayoffProfile p = calculator.analyze(legs);
        assertThat(p.netDebit()).isEqualByComparingTo("-140");
        assertThat(p.maxProfit()).isEqualByComparingTo("140");
        assertThat(p.maxLoss()).isEqualByComparingTo("360");
        assertThat(p.breakEvens()).usingElementComparator(BigDecimal::compareTo)
                .containsExactly(new BigDecimal("88.6"), new BigDecimal("111.4"));
    }

    @Test
    void coveredCallCapsUpside() {
        List<Leg> legs = List.of(
                Leg.stock(LegSide.BUY, 100, new BigDecimal("100")),
                at(get(chain, 45, OptionRight.CALL, 110), LegSide.SELL, 1, "1.50"));
        PayoffProfile p = calculator.analyze(legs);
        assertThat(p.maxProfit()).isEqualByComparingTo("1150");
        assertThat(p.maxLoss()).isEqualByComparingTo("9850");
        assertThat(p.unboundedLoss()).isFalse();
    }

    @Test
    void shortStraddleHasUnboundedLoss() {
        List<Leg> legs = List.of(
                at(get(chain, 45, OptionRight.CALL, 100), LegSide.SELL, 1, "3.50"),
                at(get(chain, 45, OptionRight.PUT, 100), LegSide.SELL, 1, "3.00"));
        PayoffProfile p = calculator.analyze(legs);
        assertThat(p.unboundedLoss()).isTrue();
        assertThat(p.maxProfit()).isEqualByComparingTo("650");
        assertThat(p.breakEvens()).usingElementComparator(BigDecimal::compareTo)
                .containsExactly(new BigDecimal("93.5"), new BigDecimal("106.5"));
    }

    @Test
    void calendarIsModeledWithBoundedLoss() {
        OptionQuote near = get(chain, 45, OptionRight.CALL, 100);
        OptionQuote far = get(chain, 120, OptionRight.CALL, 100);
        List<Leg> legs = List.of(Leg.option(near, LegSide.SELL, 1), Leg.option(far, LegSide.BUY, 1));
        PayoffProfile p = calculator.analyze(legs);
        assertThat(p.modeled()).isTrue();
        assertThat(p.evaluationDate()).isEqualTo(near.expiration());
        assertThat(p.unboundedLoss()).isFalse();
        assertThat(p.maxLoss()).isPositive().isLessThanOrEqualTo(p.netDebit().add(BigDecimal.ONE));
        assertThat(p.maxProfit()).isPositive();
        assertThat(p.breakEvens()).hasSize(2);
    }

    @Test
    void calendarLossIsUnboundedWhenTheUnderlyingPaysDividends() {
        PayoffCalculator withDividends = new PayoffCalculator(
                new PricingAssumptions(TestChains.TRADE_DATE, 0.04, 0.02, 0.30));
        List<Leg> legs = List.of(Leg.option(get(chain, 45, OptionRight.CALL, 100), LegSide.SELL, 1),
                Leg.option(get(chain, 400, OptionRight.CALL, 100), LegSide.BUY, 1));
        assertThat(withDividends.analyze(legs).unboundedLoss()).isTrue();
        assertThat(calculator.analyze(legs).unboundedLoss()).isFalse();
    }
}
