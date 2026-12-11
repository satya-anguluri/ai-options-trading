package com.aioptionstrading.common;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.math.BigDecimal;
import java.util.Currency;
import org.junit.jupiter.api.Test;

class MoneyTest {

    @Test
    void keepsExactDecimalArithmetic() {
        Money total = Money.usd("0.10").plus(Money.usd("0.20"));
        assertThat(total).isEqualTo(Money.usd("0.30"));
        assertThat(total.amount()).isEqualByComparingTo("0.3");
    }

    @Test
    void normalisesScaleSoEqualAmountsAreEqual() {
        assertThat(Money.usd("5")).isEqualTo(Money.usd("5.0000"));
        assertThat(Money.usd("5").amount().scale()).isEqualTo(Money.SCALE);
    }

    @Test
    void roundsHalfEvenAtFourDecimals() {
        assertThat(Money.usd("1.00005").amount()).isEqualByComparingTo("1.0000");
        assertThat(Money.usd("1.00015").amount()).isEqualByComparingTo("1.0002");
    }

    @Test
    void multipliesByContractMultiplier() {
        assertThat(Money.usd("2.35").times(100)).isEqualTo(Money.usd("235"));
        assertThat(Money.usd("2.35").times(new BigDecimal("0.5"))).isEqualTo(Money.usd("1.175"));
    }

    @Test
    void refusesToMixCurrencies() {
        Money eur = Money.of("1", Currency.getInstance("EUR"));
        assertThatThrownBy(() -> Money.usd("1").plus(eur)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> Money.usd("1").compareTo(eur)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void reportsSign() {
        assertThat(Money.usd("-1").isNegative()).isTrue();
        assertThat(Money.zero(Money.USD).isZero()).isTrue();
        assertThat(Money.usd("3").negate()).isEqualTo(Money.usd("-3"));
    }
}
