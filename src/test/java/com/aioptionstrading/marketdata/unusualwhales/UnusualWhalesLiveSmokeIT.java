package com.aioptionstrading.marketdata.unusualwhales;

import static org.assertj.core.api.Assertions.assertThat;

import com.aioptionstrading.marketdata.ProviderHealth;
import com.aioptionstrading.marketdata.UnderlyingQuote;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.net.URI;
import java.time.Clock;
import java.time.Duration;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

/**
 * Optional check against the real Unusual Whales API. Skipped unless you run it yourself with
 * {@code UW_LIVE_SMOKE_TEST=true} and your own {@code UW_API_TOKEN}; it never runs in CI. It only
 * reads data, uses about a dozen requests, and prints which endpoints your plan includes without
 * printing the token.
 *
 * <pre>
 * UW_LIVE_SMOKE_TEST=true UW_API_TOKEN=... mvn -B verify -Dit.test=UnusualWhalesLiveSmokeIT
 * </pre>
 */
@EnabledIfEnvironmentVariable(named = "UW_LIVE_SMOKE_TEST", matches = "true")
class UnusualWhalesLiveSmokeIT {

    @Test
    void readsLiveDataAndReportsPlanCoverage() {
        UnusualWhalesProperties properties = new UnusualWhalesProperties(true,
                URI.create("https://api.unusualwhales.com"), URI.create("wss://api.unusualwhales.com/socket"),
                System.getenv("UW_API_TOKEN"), "100001", "ai-options-trading/smoke-test", 50, 1, 2,
                Duration.ofSeconds(1), Duration.ofSeconds(10), Duration.ofSeconds(20), null);
        Clock clock = Clock.systemUTC();
        UnusualWhalesClient client = new UnusualWhalesClient(properties, UwHttpTransport.jdk(Duration.ofSeconds(10)),
                new RequestBudget(properties.monthlyRequestBudget(), clock),
                new ProviderHealth(UnusualWhalesClient.PROVIDER, true, clock), UnusualWhalesClient.Sleeper.REAL,
                new ObjectMapper());

        UnderlyingQuote quote = new UnusualWhalesMarketData(client, clock).quote("SPY");
        assertThat(quote.last()).isPositive();

        List<EntitlementProbe.Result> coverage = new EntitlementProbe(client).probe("SPY");
        System.out.println("Unusual Whales plan coverage:");
        coverage.forEach(r -> System.out.printf("  %-45s %s%n", r.endpoint(), r.coverage()));
        assertThat(coverage).anyMatch(r -> r.coverage() == EntitlementProbe.Coverage.AVAILABLE);
    }
}
