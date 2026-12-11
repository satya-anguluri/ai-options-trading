package com.aioptionstrading.marketdata.unusualwhales;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.aioptionstrading.market.OccSymbol;
import com.aioptionstrading.marketdata.DataProvenance;
import com.aioptionstrading.marketdata.FlowAlert;
import com.aioptionstrading.marketdata.ImpliedVolatilityPoint;
import com.aioptionstrading.strategy.evaluation.MarketRegime.Direction;
import com.aioptionstrading.strategy.evaluation.MarketRegime.Volatility;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.Test;

class WhalesSignalsTest {

    private static final DataProvenance SOURCE =
            new DataProvenance("unusual_whales", "/test", Instant.parse("2024-02-01T20:00:00Z"),
                    Instant.parse("2024-02-01T20:00:01Z"));
    private static final WhalesSignalPolicy POLICY = WhalesSignalPolicy.defaults();

    private static ImpliedVolatilityPoint iv(int days, String vol, String percentile) {
        return new ImpliedVolatilityPoint("AAPL", LocalDate.of(2024, 2, 1), days,
                vol == null ? null : new BigDecimal(vol), null, percentile == null ? null : new BigDecimal(percentile),
                SOURCE);
    }

    private static FlowAlert alert(String ticker, String contract, String askPremium, String bidPremium) {
        return new FlowAlert(contract + askPremium, ticker, OccSymbol.parse(contract), "RepeatedHits", null,
                new BigDecimal(askPremium), new BigDecimal(bidPremium), null, null, null, null, false, SOURCE);
    }

    private static List<FlowAlert> calls(String askEach, String bidEach) {
        return List.of(alert("AAPL", "AAPL240216C00190000", askEach, bidEach),
                alert("AAPL", "AAPL240216C00195000", askEach, bidEach),
                alert("AAPL", "AAPL240223C00190000", askEach, bidEach));
    }

    @Test
    void highIvPercentileAtTheTargetHorizonReadsAsHighVolatility() {
        WhalesSignals signals = WhalesSignals.read("AAPL",
                List.of(iv(5, "0.70", "10"), iv(30, "0.299", "77.193"), iv(60, "0.28", "50")), List.of(), POLICY);

        assertThat(signals.regime().volatility()).isEqualTo(Volatility.HIGH);
        assertThat(signals.outlook().annualVolatility()).isEqualTo(0.299);
        assertThat(signals.outlook().annualDrift()).isZero();
        assertThat(signals.outlook().source()).contains("30 days");
        assertThat(signals.evidence()).anyMatch(e -> e.contains("IV percentile 77.193 at 30 days"));
    }

    @Test
    void lowAndMiddlePercentilesReadAsLowAndNormal() {
        assertThat(WhalesSignals.read("AAPL", List.of(iv(30, "0.2", "30")), List.of(), POLICY).regime().volatility())
                .isEqualTo(Volatility.LOW);
        assertThat(WhalesSignals.read("AAPL", List.of(iv(30, "0.2", "50")), List.of(), POLICY).regime().volatility())
                .isEqualTo(Volatility.NORMAL);
    }

    @Test
    void theNearestHorizonIsUsedWhenTheTargetIsMissing() {
        WhalesSignals signals = WhalesSignals.read("AAPL", List.of(iv(7, "0.5", "90"), iv(45, "0.3", "20")),
                List.of(), POLICY);

        assertThat(signals.regime().volatility()).isEqualTo(Volatility.LOW);
        assertThat(signals.outlook().annualVolatility()).isEqualTo(0.3);
    }

    @Test
    void withoutIvVolatilityIsNormalAndThereIsNoOutlook() {
        WhalesSignals signals = WhalesSignals.read("AAPL", List.of(), List.of(), POLICY);

        assertThat(signals.regime().volatility()).isEqualTo(Volatility.NORMAL);
        assertThat(signals.outlook()).isNull();
        assertThat(signals.evidence()).anyMatch(e -> e.startsWith("No IV term structure"));

        WhalesSignals noPercentile = WhalesSignals.read("AAPL", List.of(iv(30, "0.25", null)), List.of(), POLICY);
        assertThat(noPercentile.regime().volatility()).isEqualTo(Volatility.NORMAL);
        assertThat(noPercentile.outlook().annualVolatility()).isEqualTo(0.25);
    }

    @Test
    void callsBoughtAtTheAskReadBullish() {
        WhalesSignals signals = WhalesSignals.read("AAPL", List.of(), calls("100000", "10000"), POLICY);

        assertThat(signals.regime().direction()).isEqualTo(Direction.BULLISH);
        assertThat(signals.evidence()).anyMatch(e -> e.startsWith("Flow 91% bullish across 3 alerts"));
    }

    @Test
    void putsBoughtAtTheAskReadBearish() {
        List<FlowAlert> puts = List.of(alert("AAPL", "AAPL240216P00180000", "200000", "0"),
                alert("AAPL", "AAPL240216P00175000", "150000", "0"),
                alert("AAPL", "AAPL240216C00190000", "20000", "0"));

        assertThat(WhalesSignals.read("AAPL", List.of(), puts, POLICY).regime().direction())
                .isEqualTo(Direction.BEARISH);
    }

    @Test
    void callsSoldAtTheBidCountAgainstBullishFlow() {
        assertThat(WhalesSignals.read("AAPL", List.of(), calls("100000", "100000"), POLICY).regime().direction())
                .isEqualTo(Direction.NEUTRAL);
    }

    @Test
    void thinFlowOrOtherTickersLeaveDirectionUnclear() {
        WhalesSignals tooFew = WhalesSignals.read("AAPL", List.of(), calls("100000", "0").subList(0, 2), POLICY);
        assertThat(tooFew.regime().direction()).isEqualTo(Direction.UNCLEAR);

        WhalesSignals tooSmall = WhalesSignals.read("AAPL", List.of(), calls("50000", "0"), POLICY);
        assertThat(tooSmall.regime().direction()).isEqualTo(Direction.UNCLEAR);
        assertThat(tooSmall.evidence()).anyMatch(e -> e.contains("3 alerts, $150000"));

        List<FlowAlert> otherTicker = List.of(alert("MSFT", "MSFT240216C00400000", "900000", "0"),
                alert("MSFT", "MSFT240216C00405000", "900000", "0"),
                alert("MSFT", "MSFT240216C00410000", "900000", "0"));
        assertThat(WhalesSignals.read("AAPL", List.of(), otherTicker, POLICY).regime().direction())
                .isEqualTo(Direction.UNCLEAR);
    }

    @Test
    void policyBandsMustMakeSense() {
        assertThatThrownBy(() -> new WhalesSignalPolicy(30, 30, 70, 3, BigDecimal.ONE, 0.65, 0.35))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new WhalesSignalPolicy(30, 70, 30, 3, BigDecimal.ONE, 0.35, 0.65))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
