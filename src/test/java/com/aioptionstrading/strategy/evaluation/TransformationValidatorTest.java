package com.aioptionstrading.strategy.evaluation;

import static org.assertj.core.api.Assertions.assertThat;

import com.aioptionstrading.market.OccSymbol;
import com.aioptionstrading.market.OptionRight;
import com.aioptionstrading.strategy.LegSide;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.Test;

class TransformationValidatorTest {

    private static final LocalDate MAR = LocalDate.of(2027, 3, 19);
    private static final LocalDate JUN = LocalDate.of(2027, 6, 18);
    private final TransformationValidator validator = new TransformationValidator();

    private static OccSymbol call(LocalDate exp, int strike) {
        return new OccSymbol("XYZ", exp, OptionRight.CALL, BigDecimal.valueOf(strike));
    }

    private static OccSymbol put(LocalDate exp, int strike) {
        return new OccSymbol("XYZ", exp, OptionRight.PUT, BigDecimal.valueOf(strike));
    }

    @Test
    void longCallToBullCallSpreadIsSafe() {
        TransformationValidator.Plan plan = validator.plan(
                List.of(Holding.contracts(call(MAR, 100), 1)),
                List.of(Holding.contracts(call(MAR, 100), 1), Holding.contracts(call(MAR, 110), -1)),
                BigDecimal.ZERO);
        assertThat(plan.safe()).isTrue();
        assertThat(plan.steps()).singleElement().satisfies(s -> {
            assertThat(s.side()).isEqualTo(LegSide.SELL);
            assertThat(s.purpose()).isEqualTo("Sell to open");
        });
    }

    @Test
    void sharesToCoveredCallIsSafe() {
        TransformationValidator.Plan plan = validator.plan(List.of(Holding.shares(200)),
                List.of(Holding.shares(200), Holding.contracts(call(MAR, 110), -2)), BigDecimal.ZERO);
        assertThat(plan.safe()).isTrue();
    }

    @Test
    void sellingTooManyCallsAgainstSharesIsRejected() {
        TransformationValidator.Plan plan = validator.plan(List.of(Holding.shares(100)),
                List.of(Holding.shares(100), Holding.contracts(call(MAR, 110), -2)), BigDecimal.ZERO);
        assertThat(plan.safe()).isFalse();
        assertThat(plan.problems()).anyMatch(p -> p.contains("uncovered"));
    }

    @Test
    void rollingProtectionBuysBeforeSelling() {
        // Short March 110 call covered by a long March 100 call; roll the long out to June.
        TransformationValidator.Plan plan = validator.plan(
                List.of(Holding.contracts(call(MAR, 100), 1), Holding.contracts(call(MAR, 110), -1)),
                List.of(Holding.contracts(call(JUN, 100), 1), Holding.contracts(call(MAR, 110), -1)),
                BigDecimal.ZERO);
        assertThat(plan.safe()).isTrue();
        assertThat(plan.steps()).extracting(TransformationValidator.Step::purpose)
                .containsExactly("Buy to open", "Sell to close");
    }

    @Test
    void closingTheProtectiveLegFirstWouldBeUnsafe() {
        TransformationValidator.Plan plan = validator.plan(
                List.of(Holding.contracts(call(MAR, 100), 1), Holding.contracts(call(MAR, 110), -1)),
                List.of(Holding.contracts(call(MAR, 110), -1)),
                BigDecimal.ZERO);
        assertThat(plan.safe()).isFalse();
    }

    @Test
    void longCallDoesNotCoverShortCallExpiringLater() {
        TransformationValidator.Plan plan = validator.plan(List.of(Holding.contracts(call(MAR, 100), 1)),
                List.of(Holding.contracts(call(MAR, 100), 1), Holding.contracts(call(JUN, 110), -1)), BigDecimal.ZERO);
        assertThat(plan.safe()).isFalse();
    }

    @Test
    void shortPutsNeedCashOrLongPuts() {
        List<Holding> target = List.of(Holding.contracts(put(MAR, 90), -1));
        assertThat(validator.plan(List.of(), target, new BigDecimal("9000")).safe()).isTrue();
        assertThat(validator.plan(List.of(), target, new BigDecimal("8999")).safe()).isFalse();
        List<Holding> spread = List.of(Holding.contracts(put(MAR, 90), -1), Holding.contracts(put(MAR, 95), 1));
        assertThat(validator.plan(List.of(), spread, BigDecimal.ZERO).safe()).isTrue();
    }

    @Test
    void shortStockIsNeverSafe() {
        assertThat(validator.plan(List.of(), List.of(Holding.shares(-100)), new BigDecimal("1000000")).safe())
                .isFalse();
    }
}
