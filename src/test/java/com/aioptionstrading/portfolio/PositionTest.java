package com.aioptionstrading.portfolio;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.math.BigDecimal;
import java.time.Instant;
import org.junit.jupiter.api.Test;

class PositionTest {

    private static final Instant T0 = Instant.parse("2026-12-01T15:00:00Z");
    private static final int OPTION = 100;

    private Position newPosition() {
        return new Position(1L, 10L, 20L, T0);
    }

    private static BigDecimal d(String v) {
        return new BigDecimal(v);
    }

    @Test
    void averagesEntriesByQuantity() {
        Position p = newPosition();
        p.applyFill(2, d("3.00"), d("1.30"), OPTION, T0);
        p.applyFill(1, d("4.50"), d("0.65"), OPTION, T0);

        assertThat(p.getQuantity()).isEqualTo(3);
        assertThat(p.getAveragePrice()).isEqualByComparingTo("3.5");
        // Opening fills realize nothing except their fees.
        assertThat(p.getRealizedPnl()).isEqualByComparingTo("-1.95");
    }

    @Test
    void realizesProfitOnPartialExitWithMultiplier() {
        Position p = newPosition();
        p.applyFill(4, d("2.00"), BigDecimal.ZERO, OPTION, T0);

        BigDecimal realized = p.applyFill(-1, d("3.25"), d("0.65"), OPTION, T0);

        assertThat(realized).isEqualByComparingTo("124.35"); // (3.25 - 2.00) * 1 * 100 - 0.65
        assertThat(p.getQuantity()).isEqualTo(3);
        assertThat(p.getAveragePrice()).isEqualByComparingTo("2.00"); // unchanged by a reduction
    }

    @Test
    void realizesLossAndGoesFlat() {
        Position p = newPosition();
        p.applyFill(2, d("5.00"), BigDecimal.ZERO, OPTION, T0);

        BigDecimal realized = p.applyFill(-2, d("1.40"), BigDecimal.ZERO, OPTION, T0);

        assertThat(realized).isEqualByComparingTo("-720"); // (1.40 - 5.00) * 2 * 100
        assertThat(p.isFlat()).isTrue();
        assertThat(p.getAveragePrice()).isEqualByComparingTo("0");
    }

    @Test
    void handlesShortPositions() {
        Position p = newPosition();
        p.applyFill(-3, d("1.20"), BigDecimal.ZERO, OPTION, T0);
        assertThat(p.getQuantity()).isEqualTo(-3);

        BigDecimal realized = p.applyFill(3, d("0.20"), BigDecimal.ZERO, OPTION, T0);

        assertThat(realized).isEqualByComparingTo("300"); // short sold 1.20, bought back 0.20
        assertThat(p.isFlat()).isTrue();
    }

    @Test
    void flipsThroughZeroAndOpensRemainderAtFillPrice() {
        Position p = new Position(1L, 10L, null, T0); // shares
        p.applyFill(10, d("100"), BigDecimal.ZERO, 1, T0);

        BigDecimal realized = p.applyFill(-15, d("110"), BigDecimal.ZERO, 1, T0);

        assertThat(realized).isEqualByComparingTo("100"); // only the 10 held shares are closed
        assertThat(p.getQuantity()).isEqualTo(-5);
        assertThat(p.getAveragePrice()).isEqualByComparingTo("110");
    }

    @Test
    void keepsRepeatingAveragesPreciseToSixDecimals() {
        Position p = newPosition();
        p.applyFill(1, d("1.00"), BigDecimal.ZERO, OPTION, T0);
        p.applyFill(2, d("2.00"), BigDecimal.ZERO, OPTION, T0);
        assertThat(p.getAveragePrice()).isEqualByComparingTo("1.666667");
    }

    @Test
    void computesUnrealizedPnl() {
        Position p = newPosition();
        p.applyFill(2, d("3.10"), BigDecimal.ZERO, OPTION, T0);
        assertThat(p.unrealizedPnl(d("3.60"), OPTION)).isEqualByComparingTo("100");
    }

    @Test
    void rejectsInvalidFills() {
        Position p = newPosition();
        assertThatThrownBy(() -> p.applyFill(0, d("1"), BigDecimal.ZERO, OPTION, T0))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> p.applyFill(1, d("-1"), BigDecimal.ZERO, OPTION, T0))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> p.applyFill(1, d("1"), d("-0.01"), OPTION, T0))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> p.applyFill(1, d("1"), BigDecimal.ZERO, 0, T0))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
