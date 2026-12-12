package com.aioptionstrading.recovery;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.math.BigDecimal;
import org.junit.jupiter.api.Test;

class UnitLedgerTest {

    static BigDecimal d(String v) {
        return new BigDecimal(v);
    }

    @Test
    void laterCapitalBuysAtTheCurrentUnitValue() {
        UnitLedger first = UnitLedger.empty().contribute(d("10000"));
        assertThat(first.units()).isEqualByComparingTo("1000");

        UnitLedger grown = first.revalue(d("12000"));
        assertThat(grown.unitValue()).isEqualByComparingTo("12");

        BigDecimal secondUnits = grown.unitsFor(d("6000"));
        UnitLedger both = grown.contribute(d("6000"));
        assertThat(secondUnits).isEqualByComparingTo("500");
        assertThat(both.units()).isEqualByComparingTo("1500");
        assertThat(both.unitValue()).isEqualByComparingTo("12");

        UnitLedger later = both.revalue(d("19500"));
        assertThat(later.valueOf(d("1000"))).isEqualByComparingTo("13000");
        assertThat(later.valueOf(secondUnits)).isEqualByComparingTo("6500");
    }

    @Test
    void redeemingAtUnitValueLeavesOthersUntouched() {
        UnitLedger l = UnitLedger.empty().contribute(d("10000")).revalue(d("12000")).contribute(d("6000"));
        UnitLedger after = l.redeem(d("500"));
        assertThat(after.units()).isEqualByComparingTo("1000");
        assertThat(after.equity()).isEqualByComparingTo("12000");
        assertThat(after.unitValue()).isEqualByComparingTo("12");
        assertThat(l.redeem(d("1500")).equity()).isZero();
    }

    @Test
    void rejectsBadMoves() {
        assertThatThrownBy(() -> UnitLedger.empty().contribute(d("0"))).hasMessageContaining("positive");
        assertThatThrownBy(() -> UnitLedger.empty().contribute(d("100")).redeem(d("11")))
                .hasMessageContaining("redeem");
        assertThatThrownBy(() -> UnitLedger.empty().revalue(d("5"))).isInstanceOf(IllegalStateException.class);
    }

    @Test
    void redeemingEverythingPaysEveryCentAndDustIsRefused() {
        UnitLedger l = new UnitLedger(new BigDecimal("3"), new BigDecimal("10"));
        assertThat(l.valueOf(new BigDecimal("3"))).isEqualByComparingTo("10.00");
        assertThatThrownBy(() -> new UnitLedger(new BigDecimal("1"), new BigDecimal("20000"))
                .contribute(new BigDecimal("0.01"))).hasMessageContaining("too small");
    }
}
