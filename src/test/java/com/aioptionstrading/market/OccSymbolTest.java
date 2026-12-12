package com.aioptionstrading.market;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.math.BigDecimal;
import java.time.LocalDate;
import org.junit.jupiter.api.Test;

class OccSymbolTest {

    @Test
    void formatsCanonicalAndCompactForms() {
        OccSymbol s = new OccSymbol("SPY", LocalDate.of(2026, 1, 16), OptionRight.CALL, new BigDecimal("500"));
        assertThat(s.canonical()).isEqualTo("SPY   260116C00500000").hasSize(21);
        assertThat(s.compact()).isEqualTo("SPY260116C00500000");
    }

    @Test
    void parsesPaddedAndUnpaddedSymbols() {
        OccSymbol padded = OccSymbol.parse("AAPL  270115P00187500");
        OccSymbol compact = OccSymbol.parse("AAPL270115P00187500");
        assertThat(padded).isEqualTo(compact);
        assertThat(padded.root()).isEqualTo("AAPL");
        assertThat(padded.expiration()).isEqualTo(LocalDate.of(2027, 1, 15));
        assertThat(padded.right()).isEqualTo(OptionRight.PUT);
        assertThat(padded.strike()).isEqualByComparingTo("187.5");
    }

    @Test
    void roundTrips() {
        String symbol = "BRKB  261218C00512125";
        assertThat(OccSymbol.parse(symbol).canonical()).isEqualTo(symbol);
    }

    @Test
    void equalStrikesCompareEqualRegardlessOfScale() {
        LocalDate d = LocalDate.of(2026, 6, 19);
        assertThat(new OccSymbol("QQQ", d, OptionRight.CALL, new BigDecimal("400.00")))
                .isEqualTo(new OccSymbol("QQQ", d, OptionRight.CALL, new BigDecimal("400")));
    }

    @Test
    void rejectsInvalidInput() {
        LocalDate d = LocalDate.of(2026, 6, 19);
        assertThatThrownBy(() -> OccSymbol.parse("not a symbol")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> OccSymbol.parse("TSLA251316C00355000")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> OccSymbol.parse("TSLA250231C00355000")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new OccSymbol("TOOLONGX", d, OptionRight.CALL, BigDecimal.TEN))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new OccSymbol("SPY", d, OptionRight.CALL, new BigDecimal("1.0005")))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new OccSymbol("SPY", d, OptionRight.CALL, BigDecimal.ZERO))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
