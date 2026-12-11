package com.aioptionstrading.marketdata.unusualwhales;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.aioptionstrading.market.OccSymbol;
import com.aioptionstrading.marketdata.DataProvenance;
import com.aioptionstrading.marketdata.OptionContractSnapshot;
import com.aioptionstrading.marketdata.UnderlyingQuote;
import com.aioptionstrading.strategy.evaluation.OptionQuote;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.Test;

class UnusualWhalesChainMapperTest {

    private static final Instant RECEIVED = Instant.parse("2024-02-02T02:00:30Z");

    private static DataProvenance source(Instant asOf) {
        return new DataProvenance("unusual_whales", "/test", asOf, RECEIVED);
    }

    private static UnderlyingQuote quote(String last, Instant asOf) {
        return new UnderlyingQuote("AAPL", last == null ? null : new BigDecimal(last), null, null, null, null, null,
                "postmarket", source(asOf));
    }

    private static OptionContractSnapshot contract(String symbol, String bid, String ask) {
        return new OptionContractSnapshot(OccSymbol.parse(symbol), bid == null ? null : new BigDecimal(bid),
                ask == null ? null : new BigDecimal(ask), null, new BigDecimal("0.30"), new BigDecimal("0.5"),
                new BigDecimal("0.03"), new BigDecimal("-0.05"), new BigDecimal("0.1"), null, null, null, 120L, null,
                null, null, source(RECEIVED), null);
    }

    private static UnusualWhalesMarketData.OptionChain chain(boolean complete, OptionContractSnapshot... contracts) {
        return new UnusualWhalesMarketData.OptionChain("AAPL", List.of(contracts), complete, 2);
    }

    @Test
    void keepsTwoSidedStandardContractsAndCountsTheRest() {
        UnusualWhalesChainMapper.Mapped mapped = UnusualWhalesChainMapper.toChainSnapshot(
                quote("185.40", Instant.parse("2024-02-01T20:59:00Z")),
                chain(true,
                        contract("AAPL240216C00185000", "3.10", "3.20"),
                        contract("AAPL240216P00185000", "2.90", "2.80"),
                        contract("AAPL240216P00150000", null, "0.05"),
                        contract("AAPL1240216C00185000", "3.00", "3.30")));

        assertThat(mapped.chain().underlying()).isEqualTo("AAPL");
        assertThat(mapped.chain().underlyingPrice()).isEqualByComparingTo("185.40");
        assertThat(mapped.chain().tradeDate()).isEqualTo(LocalDate.of(2024, 2, 1));
        assertThat(mapped.chain().options()).hasSize(1);
        OptionQuote kept = mapped.chain().options().get(0);
        assertThat(kept.mid()).isEqualByComparingTo("3.15");
        assertThat(kept.multiplier()).isEqualTo(100);
        assertThat(kept.volume()).isEqualTo(120);
        assertThat(kept.openInterest()).isZero();
        assertThat(kept.impliedVolatility()).isEqualByComparingTo("0.30");
        assertThat(mapped.withoutQuote()).isEqualTo(2);
        assertThat(mapped.otherRoot()).isEqualTo(1);
        assertThat(mapped.unreadable()).isEqualTo(2);
        assertThat(mapped.chainComplete()).isTrue();
        assertThat(mapped.priceTimeKnown()).isTrue();
    }

    @Test
    void anUndatedPriceIsDatedByWhenItArrivedAndSaysSo() {
        UnusualWhalesChainMapper.Mapped mapped =
                UnusualWhalesChainMapper.toChainSnapshot(quote("185.40", null), chain(false));

        assertThat(mapped.priceTimeKnown()).isFalse();
        assertThat(mapped.chain().asOf()).isEqualTo(RECEIVED);
        // 02:00 UTC is still the previous evening in New York.
        assertThat(mapped.chain().tradeDate()).isEqualTo(LocalDate.of(2024, 2, 1));
        assertThat(mapped.chainComplete()).isFalse();
    }

    @Test
    void noPriceMeansNothingCanBeModeled() {
        assertThatThrownBy(() -> UnusualWhalesChainMapper.toChainSnapshot(quote(null, RECEIVED), chain(true)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("AAPL");
    }

    @Test
    void weeklyIndexRootsCountAsStandard() {
        assertThat(UnusualWhalesChainMapper.standardRoot("SPX", "SPXW")).isTrue();
        assertThat(UnusualWhalesChainMapper.standardRoot("SPX", "SPX")).isTrue();
        assertThat(UnusualWhalesChainMapper.standardRoot("AAPL", "AAPL1")).isFalse();
    }
}
