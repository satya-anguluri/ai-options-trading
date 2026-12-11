package com.aioptionstrading.marketdata;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import org.junit.jupiter.api.Test;

class GreekExposureTest {

    private static BigDecimal d(String value) {
        return new BigDecimal(value);
    }

    @Test
    void sumsEachWayOfEstimating() {
        GreekExposure exposure = new GreekExposure(d("10"), d("-4"), d("3"), d("-1"), d("-2"), d("5"), d("1"),
                d("-0.5"));

        assertThat(exposure.byOpenInterest()).isEqualByComparingTo("6");
        assertThat(exposure.byVolume()).isEqualByComparingTo("2");
        assertThat(exposure.directional()).isEqualByComparingTo("3.5");
    }

    @Test
    void aMissingPartLeavesTheTotalUnknownRatherThanZero() {
        GreekExposure exposure = new GreekExposure(d("10"), null, null, null, d("1"), d("1"), d("1"), null);

        assertThat(exposure.byOpenInterest()).isNull();
        assertThat(exposure.byVolume()).isNull();
        assertThat(exposure.directional()).isNull();
    }
}
