package com.aioptionstrading.exit;

import static com.aioptionstrading.exit.ExitFixtures.ENGINE;
import static com.aioptionstrading.exit.ExitFixtures.NOW;
import static com.aioptionstrading.exit.ExitFixtures.spread;
import static org.assertj.core.api.Assertions.assertThat;

import com.aioptionstrading.exit.ExitContext.Thesis;
import com.aioptionstrading.exit.ExitContext.Trend;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

/** Replays the same paths through the adaptive engine and a fixed $50 target with a $100 stop. */
class ExitReplayTest {

    private final ExitReplay replay = new ExitReplay(ENGINE);
    private final FixedTargetExit fixed50 = new FixedTargetExit(new BigDecimal("50"), new BigDecimal("100"));

    private static List<ExitReplay.Step> path(Trend trend, int... closeValues) {
        List<ExitReplay.Step> steps = new ArrayList<>();
        for (int i = 0; i < closeValues.length; i++) {
            steps.add(new ExitReplay.Step(NOW.plusSeconds(60L * i), BigDecimal.valueOf(closeValues[i]), Thesis.VALID,
                    trend, false));
        }
        return steps;
    }

    @Test
    void aTrendingWinnerEarnsMoreThanTheFixedTarget() {
        List<ExitReplay.Step> steps = path(Trend.WITH, 210, 240, 260, 300, 330, 360, 400, 440);

        ExitReplay.Outcome adaptive = replay.adaptive(spread(4, "0"), steps);
        ExitReplay.Outcome simple = replay.fixed(spread(4, "0"), steps, fixed50);

        // Half sold at +$100, the rest kept until 80% of the $300 maximum: 2 x 100 + 2 x 240.
        assertThat(adaptive.realizedGain()).isEqualByComparingTo("680");
        assertThat(adaptive.sales()).extracting(ExitReplay.Sale::action)
                .containsExactly(ExitAction.PARTIAL_SALE, ExitAction.PROFIT_EXIT);
        // The fixed rule sells all four at +$60.
        assertThat(simple.realizedGain()).isEqualByComparingTo("240");
    }

    @Test
    void trailingProtectionKeepsMostOfAGainThatReverses() {
        List<ExitReplay.Step> steps = path(Trend.WITH, 220, 260, 290, 250, 150, 100);

        ExitReplay.Outcome adaptive = replay.adaptive(spread(1, "0"), steps);

        // Best gain $90, trailing stop $58.50: it closes at +$50 instead of riding down to -$100.
        assertThat(adaptive.realizedGain()).isEqualByComparingTo("50");
        assertThat(adaptive.sales()).extracting(ExitReplay.Sale::action).containsExactly(ExitAction.TRAILING_EXIT);
    }

    @Test
    void bothCutALoserAtTheirStop() {
        List<ExitReplay.Step> steps = path(Trend.AGAINST, 180, 150, 100, 60);

        assertThat(replay.adaptive(spread(2, "0"), steps).realizedGain()).isEqualByComparingTo("-200");
        assertThat(replay.fixed(spread(2, "0"), steps, fixed50).realizedGain()).isEqualByComparingTo("-200");
    }

    @Test
    void whateverIsStillOpenAtTheEndIsClosedAtTheLastValue() {
        List<ExitReplay.Step> steps = path(Trend.WITH, 210, 220);

        ExitReplay.Outcome adaptive = replay.adaptive(spread(3, "0"), steps);

        assertThat(adaptive.realizedGain()).isEqualByComparingTo("60");
        assertThat(adaptive.sales()).singleElement().extracting(ExitReplay.Sale::units).isEqualTo(3);
    }

    @Test
    void aShortLegThatBecomesLikelyToBeAssignedClosesThePosition() {
        List<ManagedPosition.ShortLeg> atRisk = List.of(new ManagedPosition.ShortLeg(ExitFixtures.SHORT_FEB,
                new BigDecimal("3.00"), new BigDecimal("0.05"), null));
        List<ExitReplay.Step> steps = List.of(
                new ExitReplay.Step(NOW, new BigDecimal("210"), Thesis.VALID, Trend.WITH, false),
                new ExitReplay.Step(NOW.plusSeconds(60), new BigDecimal("220"), Thesis.VALID, Trend.WITH, false, atRisk),
                new ExitReplay.Step(NOW.plusSeconds(120), new BigDecimal("230"), Thesis.VALID, Trend.WITH, false));

        ExitReplay.Outcome adaptive = replay.adaptive(spread(4, "0"), steps);

        assertThat(adaptive.sales()).extracting(ExitReplay.Sale::action).containsExactly(ExitAction.ASSIGNMENT_EXIT);
        assertThat(adaptive.realizedGain()).isEqualByComparingTo("80");
    }
}
