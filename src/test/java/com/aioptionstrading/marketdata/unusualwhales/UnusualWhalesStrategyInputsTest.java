package com.aioptionstrading.marketdata.unusualwhales;

import static com.aioptionstrading.marketdata.unusualwhales.UwTestSupport.clock;
import static com.aioptionstrading.marketdata.unusualwhales.UwTestSupport.fixture;
import static com.aioptionstrading.marketdata.unusualwhales.UwTestSupport.ok;
import static com.aioptionstrading.marketdata.unusualwhales.UwTestSupport.properties;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.aioptionstrading.marketdata.ProviderHealth;
import com.aioptionstrading.marketdata.unusualwhales.UwTestSupport.FakeTransport;
import com.aioptionstrading.marketdata.unusualwhales.UwTestSupport.RecordingSleeper;
import com.aioptionstrading.strategy.evaluation.MarketRegime;
import java.net.URI;
import java.time.Duration;
import java.time.Instant;
import org.junit.jupiter.api.Test;

class UnusualWhalesStrategyInputsTest {

    private final FakeTransport transport = new FakeTransport();

    private UnusualWhalesStrategyInputs inputs() {
        UnusualWhalesClient client = new UnusualWhalesClient(properties(null), transport,
                new RequestBudget(null, clock()), new ProviderHealth(UnusualWhalesClient.PROVIDER, true, clock()),
                new RecordingSleeper(), UwTestSupport.JSON);
        return new UnusualWhalesStrategyInputs(new UnusualWhalesMarketData(client, clock()),
                WhalesSignalPolicy.defaults(), InputFreshness.defaults(), clock());
    }

    @Test
    void readsPriceChainIvAndFlowIntoEvaluatorInputs() {
        transport.then(ok(fixture("stock-state.json")))
                .then(ok(fixture("option-contracts-page0.json")))
                .then(ok(fixture("interpolated-iv.json")))
                .then(ok(fixture("flow-alerts.json")));

        UnusualWhalesStrategyInputs.Inputs loaded = inputs().load("aapl", 2, Duration.ofHours(24));

        assertThat(transport.uris).extracting(URI::getPath).containsExactly("/api/stock/AAPL/stock-state",
                "/api/stock/AAPL/option-contracts", "/api/stock/AAPL/interpolated-iv",
                "/api/option-trades/flow-alerts");
        assertThat(transport.uris.get(3).getQuery()).contains("ticker_symbol=AAPL")
                .contains("newer_than=2024-01-31T21:00:00Z");

        assertThat(loaded.chain().chain().underlying()).isEqualTo("AAPL");
        assertThat(loaded.chain().chain().underlyingPrice()).isEqualByComparingTo("56.79");
        assertThat(loaded.chain().chain().options()).hasSize(2);
        assertThat(loaded.chain().unreadable()).isEqualTo(1);

        // The IV fixture's 30-day percentile is 77; the flow fixture has no AAPL alerts.
        assertThat(loaded.signals().regime()).isEqualTo(
                new MarketRegime(MarketRegime.Direction.UNCLEAR, MarketRegime.Volatility.HIGH));
        assertThat(loaded.signals().outlook().annualVolatility()).isEqualTo(0.299);

        // The fixture's price is from September 2023, months before the test clock.
        assertThat(loaded.fresh()).isFalse();
        assertThat(loaded.price().asOf()).isEqualTo(Instant.parse("2023-09-07T20:11:00Z"));
        assertThat(loaded.stale()).anyMatch(s -> s.startsWith("The price for AAPL is"));
        assertThat(loaded.iv()).isNotNull();
        assertThat(loaded.checkedAt()).isEqualTo(UwTestSupport.NOW);
    }

    @Test
    void staleIvAndOldFlowAreLeftOutAndAFreshPriceIsUsable() {
        transport.then(ok(fixture("stock-state.json").replace("2023-09-07T20:11:00.000Z", "2024-02-01T20:55:00.000Z")))
                .then(ok(fixture("option-contracts-page0.json")))
                .then(ok(fixture("interpolated-iv.json").replace("2025-05-30", "2024-01-20")))
                .then(ok(fixture("flow-alerts.json")));

        UnusualWhalesStrategyInputs.Inputs loaded = inputs().load("AAPL", 2, Duration.ofHours(24));

        assertThat(loaded.fresh()).isTrue();
        assertThat(loaded.iv()).isNull();
        assertThat(loaded.flowAlerts()).isZero();
        assertThat(loaded.stale()).anyMatch(s -> s.startsWith("3 IV points"))
                .anyMatch(s -> s.contains("flow alerts were undated or before the lookback"));
        // With the IV left out, the signals neither call volatility high nor offer an outlook.
        assertThat(loaded.signals().regime().volatility()).isEqualTo(MarketRegime.Volatility.NORMAL);
        assertThat(loaded.signals().outlook()).isNull();
    }

    @Test
    void aWeeklyRootCanBeAskedForAndAnUnknownOneIsRefused() {
        transport.then(ok(fixture("stock-state.json")))
                .then(ok(fixture("option-contracts-page0.json")))
                .then(ok(fixture("interpolated-iv.json")))
                .then(ok(fixture("flow-alerts.json")));

        assertThatThrownBy(() -> inputs().load("AAPL", "AAPL1", 2, Duration.ofHours(24)))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
