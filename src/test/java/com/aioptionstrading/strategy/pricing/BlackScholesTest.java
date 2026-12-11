package com.aioptionstrading.strategy.pricing;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

import com.aioptionstrading.market.OptionRight;
import org.junit.jupiter.api.Test;

class BlackScholesTest {

    @Test
    void matchesTextbookValue() {
        // Hull: S=42, K=40, r=10%, sigma=20%, T=0.5 -> call 4.76, put 0.81
        assertThat(BlackScholes.price(OptionRight.CALL, 42, 40, 0.5, 0.10, 0, 0.20)).isCloseTo(4.76, within(0.01));
        assertThat(BlackScholes.price(OptionRight.PUT, 42, 40, 0.5, 0.10, 0, 0.20)).isCloseTo(0.81, within(0.01));
    }

    @Test
    void satisfiesPutCallParity() {
        double s = 100, k = 105, t = 0.75, r = 0.04, q = 0.01, v = 0.3;
        double call = BlackScholes.price(OptionRight.CALL, s, k, t, r, q, v);
        double put = BlackScholes.price(OptionRight.PUT, s, k, t, r, q, v);
        assertThat(call - put).isCloseTo(s * Math.exp(-q * t) - k * Math.exp(-r * t), within(1e-9));
    }

    @Test
    void greeksHaveExpectedSignsAndRanges() {
        BlackScholes.Greeks call = BlackScholes.greeks(OptionRight.CALL, 100, 100, 0.25, 0.04, 0, 0.25);
        BlackScholes.Greeks put = BlackScholes.greeks(OptionRight.PUT, 100, 100, 0.25, 0.04, 0, 0.25);
        assertThat(call.delta()).isBetween(0.5, 0.6);
        assertThat(put.delta()).isCloseTo(call.delta() - 1, within(1e-12));
        assertThat(call.gamma()).isPositive().isCloseTo(put.gamma(), within(1e-12));
        assertThat(call.thetaPerDay()).isNegative();
        assertThat(call.vegaPerPoint()).isPositive();
    }

    @Test
    void expiredOptionIsWorthIntrinsic() {
        assertThat(BlackScholes.price(OptionRight.CALL, 110, 100, 0, 0.04, 0, 0.3)).isCloseTo(10, within(1e-12));
        assertThat(BlackScholes.price(OptionRight.PUT, 110, 100, 0, 0.04, 0, 0.3)).isCloseTo(0, within(1e-12));
    }

    @Test
    void normalCdfIsAccurate() {
        assertThat(BlackScholes.normalCdf(0)).isCloseTo(0.5, within(1e-7));
        assertThat(BlackScholes.normalCdf(1.96)).isCloseTo(0.9750021, within(1e-6));
        assertThat(BlackScholes.normalCdf(-3)).isCloseTo(0.0013499, within(1e-6));
    }
}
