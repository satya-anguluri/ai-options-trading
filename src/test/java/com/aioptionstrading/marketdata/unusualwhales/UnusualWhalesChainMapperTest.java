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
                        contract("AAPL240216P00140000", "0", "0.05"),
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
        // Crossed, missing bid, and a zero bid with no buyer.
        assertThat(mapped.withoutQuote()).isEqualTo(3);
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
    void indexRootsWithDifferentSettlementAreNeverMixed() {
        UnderlyingQuote spx = new UnderlyingQuote("SPX", new BigDecimal("5000"), null, null, null, null, null,
                "regular", source(RECEIVED));
        UnusualWhalesMarketData.OptionChain both = new UnusualWhalesMarketData.OptionChain("SPX", List.of(
                spxContract("SPX240315C05000000"), spxContract("SPX240315P05000000"),
                spxContract("SPXW240315C05000000"), spxContract("SPXW240315C05010000"),
                spxContract("SPXW240315P05000000")), true, 0);

        UnusualWhalesChainMapper.Mapped monthly = UnusualWhalesChainMapper.toChainSnapshot(spx, both);
        assertThat(monthly.chain().options()).extracting(q -> q.symbol().root()).containsOnly("SPX").hasSize(2);
        assertThat(monthly.otherRoot()).isEqualTo(3);

        UnusualWhalesChainMapper.Mapped weekly = UnusualWhalesChainMapper.toChainSnapshot(spx, both, "SPXW");
        assertThat(weekly.chain().options()).extracting(q -> q.symbol().root()).containsOnly("SPXW").hasSize(3);
        assertThat(weekly.otherRoot()).isEqualTo(2);

        assertThatThrownBy(() -> UnusualWhalesChainMapper.toChainSnapshot(spx, both, "SPX1"))
                .isInstanceOf(IllegalArgumentException.class);
    }

    private static OptionContractSnapshot spxContract(String symbol) {
        return new OptionContractSnapshot(OccSymbol.parse(symbol), new BigDecimal("40"), new BigDecimal("41"), null,
                new BigDecimal("0.15"), null, null, null, null, null, null, null, 10L, 100L, null, null,
                source(RECEIVED), null);
    }

    @Test
    void weeklyIndexRootsCountAsStandard() {
        assertThat(UnusualWhalesChainMapper.standardRoot("SPX", "SPXW")).isTrue();
        assertThat(UnusualWhalesChainMapper.standardRoot("SPX", "SPX")).isTrue();
        assertThat(UnusualWhalesChainMapper.standardRoot("AAPL", "AAPL1")).isFalse();
    }
}
