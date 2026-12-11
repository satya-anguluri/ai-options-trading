package com.aioptionstrading.marketdata.unusualwhales;

import static com.aioptionstrading.marketdata.unusualwhales.UwTestSupport.clock;
import static com.aioptionstrading.marketdata.unusualwhales.UwTestSupport.fixture;
import static com.aioptionstrading.marketdata.unusualwhales.UwTestSupport.ok;
import static com.aioptionstrading.marketdata.unusualwhales.UwTestSupport.properties;
import static org.assertj.core.api.Assertions.assertThat;

import com.aioptionstrading.marketdata.ProviderHealth;
import com.aioptionstrading.marketdata.unusualwhales.UwTestSupport.FakeTransport;
import com.aioptionstrading.marketdata.unusualwhales.UwTestSupport.RecordingSleeper;
import com.aioptionstrading.strategy.evaluation.MarketRegime;
import java.net.URI;
import java.time.Duration;
import org.junit.jupiter.api.Test;

class UnusualWhalesStrategyInputsTest {

    private final FakeTransport transport = new FakeTransport();

    @Test
    void readsPriceChainIvAndFlowIntoEvaluatorInputs() {
        transport.then(ok(fixture("stock-state.json")))
                .then(ok(fixture("option-contracts-page0.json")))
                .then(ok(fixture("interpolated-iv.json")))
                .then(ok(fixture("flow-alerts.json")));
        UnusualWhalesClient client = new UnusualWhalesClient(properties(null), transport,
                new RequestBudget(null, clock()), new ProviderHealth(UnusualWhalesClient.PROVIDER, true, clock()),
                new RecordingSleeper(), UwTestSupport.JSON);
        UnusualWhalesStrategyInputs inputs = new UnusualWhalesStrategyInputs(
                new UnusualWhalesMarketData(client, clock()), WhalesSignalPolicy.defaults(), clock());

        UnusualWhalesStrategyInputs.Inputs loaded = inputs.load("aapl", 2, Duration.ofHours(24));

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
    }
}
