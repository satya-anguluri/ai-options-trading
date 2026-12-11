package com.aioptionstrading.marketdata.unusualwhales;

import static com.aioptionstrading.marketdata.unusualwhales.UwTestSupport.TOKEN;
import static com.aioptionstrading.marketdata.unusualwhales.UwTestSupport.clock;
import static com.aioptionstrading.marketdata.unusualwhales.UwTestSupport.ok;
import static com.aioptionstrading.marketdata.unusualwhales.UwTestSupport.properties;
import static com.aioptionstrading.marketdata.unusualwhales.UwTestSupport.status;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.aioptionstrading.marketdata.ProviderHealth;
import com.aioptionstrading.marketdata.ProviderStatus;
import com.aioptionstrading.marketdata.unusualwhales.UwTestSupport.FakeTransport;
import com.aioptionstrading.marketdata.unusualwhales.UwTestSupport.RecordingSleeper;
import java.io.IOException;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class UnusualWhalesClientTest {

    private final FakeTransport transport = new FakeTransport();
    private final RecordingSleeper sleeper = new RecordingSleeper();
    private final ProviderHealth health = new ProviderHealth(UnusualWhalesClient.PROVIDER, true, clock());

    private UnusualWhalesClient client(Integer budget) {
        return new UnusualWhalesClient(properties(budget), transport, new RequestBudget(budget, clock()), health,
                sleeper, UwTestSupport.JSON);
    }

    @Test
    void sendsTheTokenAndClientHeaders() {
        transport.then(ok("{\"data\":[]}"));

        client(null).getData("/api/market/market-tide", Map.of("date", "2024-01-18"));

        assertThat(transport.uris.get(0).toString())
                .isEqualTo("https://api.unusualwhales.com/api/market/market-tide?date=2024-01-18")
                .doesNotContain(TOKEN);
        assertThat(transport.headers.get(0))
                .containsEntry("Authorization", "Bearer " + TOKEN)
                .containsEntry("UW-CLIENT-API-ID", "100001")
                .containsEntry("Accept", "application/json");
        assertThat(health.status()).isEqualTo(ProviderStatus.UP);
    }

    @Test
    void encodesQueryValuesAndRepeatsListParameters() {
        Map<String, Object> query = new LinkedHashMap<>();
        query.put("search_term", "rate cut & jobs");
        query.put("option_symbol[]", List.of("AAPL240202C00185000", "AAPL240202P00150000"));
        query.put("skipped", null);

        assertThat(UnusualWhalesClient.queryString(query)).isEqualTo(
                "?search_term=rate+cut+%26+jobs&option_symbol%5B%5D=AAPL240202C00185000"
                        + "&option_symbol%5B%5D=AAPL240202P00150000");
        assertThat(UnusualWhalesClient.queryString(Map.of())).isEmpty();
    }

    @Test
    void retriesRateLimitsHonouringRetryAfterThenSucceeds() {
        transport.then(status(429, "", Map.of("Retry-After", List.of("3"))))
                .then(status(503, "", Map.of()))
                .then(ok("{\"data\":{\"close\":\"1\"}}"));

        assertThat(client(null).getData("/api/stock/SPY/stock-state", Map.of()).get("close").asText()).isEqualTo("1");

        assertThat(sleeper.delays).containsExactly(Duration.ofSeconds(3), Duration.ofSeconds(1));
        assertThat(transport.uris).hasSize(3);
        assertThat(health.status()).isEqualTo(ProviderStatus.UP);
    }

    @Test
    void givesUpAfterBoundedRetriesAndMarksTheProviderDown() {
        for (int i = 0; i < 4; i++) {
            transport.then(status(502, "", Map.of()));
        }

        assertThatThrownBy(() -> client(null).get("/api/stock/SPY/stock-state", Map.of()))
                .isInstanceOf(UnusualWhalesException.Unavailable.class)
                .hasMessageContaining("/api/stock/SPY/stock-state")
                .hasMessageNotContaining(TOKEN);

        assertThat(transport.uris).hasSize(4);
        assertThat(sleeper.delays).containsExactly(Duration.ofMillis(500), Duration.ofSeconds(1), Duration.ofSeconds(2));
        assertThat(health.status()).isEqualTo(ProviderStatus.DEGRADED);

        for (int i = 0; i < 8; i++) {
            transport.then(status(502, "", Map.of()));
        }
        assertThatThrownBy(() -> client(null).get("/api/stock/SPY/stock-state", Map.of()));
        assertThatThrownBy(() -> client(null).get("/api/stock/SPY/stock-state", Map.of()));
        assertThat(health.status()).isEqualTo(ProviderStatus.DOWN);
    }

    @Test
    void retriesNetworkFailures() {
        transport.thenFail(new IOException("connection reset")).then(ok("{\"data\":[]}"));

        client(null).getData("/api/news/headlines", Map.of());

        assertThat(transport.uris).hasSize(2);
    }

    @Test
    void rateLimitThatNeverClearsIsReportedAsQuota() {
        for (int i = 0; i < 4; i++) {
            transport.then(status(429, "", Map.of("Retry-After", List.of("600"))));
        }

        assertThatThrownBy(() -> client(null).get("/api/news/headlines", Map.of()))
                .isInstanceOf(UnusualWhalesException.QuotaExceeded.class);
        assertThat(sleeper.delays).allMatch(d -> d.equals(Duration.ofSeconds(10)));
    }

    @Test
    void anEndpointOutsideThePlanIsNotRetriedAndDoesNotDegradeHealth() {
        transport.then(status(403, "{\"code\":\"api_feature_access_required\",\"message\":\"upgrade\"}", Map.of()));

        assertThatThrownBy(() -> client(null).get("/api/stock/SPY/spot-exposures/strike", Map.of()))
                .isInstanceOf(UnusualWhalesException.NotEntitled.class)
                .hasMessageContaining("api_feature_access_required");

        assertThat(transport.uris).hasSize(1);
        assertThat(health.status()).isEqualTo(ProviderStatus.UNKNOWN);
    }

    @Test
    void aRejectedTokenIsNotRetried() {
        transport.then(status(401, "{}", Map.of()));

        assertThatThrownBy(() -> client(null).get("/api/news/headlines", Map.of()))
                .isInstanceOf(UnusualWhalesException.AuthenticationFailed.class)
                .hasMessageNotContaining(TOKEN);
        assertThat(transport.uris).hasSize(1);
        assertThat(health.status()).isEqualTo(ProviderStatus.DEGRADED);
    }

    @Test
    void invalidRequestsAreNotRetried() {
        transport.then(status(422, "{}", Map.of()));

        assertThatThrownBy(() -> client(null).get("/api/stock/SPY/greeks", Map.of()))
                .isInstanceOf(UnusualWhalesException.InvalidRequest.class);
        assertThat(transport.uris).hasSize(1);
    }

    @Test
    void stopsBeforeTheMonthlyBudgetIsExceeded() {
        transport.then(ok("{\"data\":[]}")).then(ok("{\"data\":[]}"));
        UnusualWhalesClient client = client(2);

        client.get("/api/news/headlines", Map.of());
        client.get("/api/news/headlines", Map.of());

        assertThatThrownBy(() -> client.get("/api/news/headlines", Map.of()))
                .isInstanceOf(UnusualWhalesException.QuotaExceeded.class)
                .hasMessageContaining("monthly request budget");
        assertThat(transport.uris).hasSize(2);
        assertThat(client.budget().remainingThisMonth()).isZero();
    }

    @Test
    void retriesCountAgainstTheBudget() {
        transport.then(status(500, "", Map.of())).then(ok("{\"data\":[]}"));
        UnusualWhalesClient client = client(10);

        client.get("/api/news/headlines", Map.of());

        assertThat(client.budget().usedThisMonth()).isEqualTo(2);
    }

    @Test
    void readsEveryPageUntilAShortPage() {
        transport.then(ok("{\"data\":[{\"n\":1},{\"n\":2}]}")).then(ok("{\"data\":[{\"n\":3}]}"));

        UnusualWhalesClient.Paged paged = client(null).getAllPages("/api/news/headlines", Map.of(), 2, 5);

        assertThat(paged.items()).hasSize(3);
        assertThat(paged.complete()).isTrue();
        assertThat(transport.uris.get(1).getQuery()).isEqualTo("limit=2&page=1");
    }

    @Test
    void stopsAtThePageCapAndSaysMoreMayRemain() {
        transport.then(ok("{\"data\":[{\"n\":1},{\"n\":2}]}")).then(ok("{\"data\":[{\"n\":3},{\"n\":4}]}"));

        UnusualWhalesClient.Paged paged = client(null).getAllPages("/api/news/headlines", Map.of(), 2, 2);

        assertThat(paged.items()).hasSize(4);
        assertThat(paged.complete()).isFalse();
    }

    @Test
    void refusesPathsAndTickersThatCouldChangeTheEndpoint() {
        UnusualWhalesClient client = client(null);

        assertThatThrownBy(() -> client.get("https://evil.example/api/x", Map.of()))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> client.get("/api/stock/../../admin", Map.of()))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> UnusualWhalesClient.ticker("SPY/../x")).isInstanceOf(IllegalArgumentException.class);
        assertThat(UnusualWhalesClient.ticker(" brk.b ")).isEqualTo("BRK.B");
        assertThat(transport.uris).isEmpty();
    }

    @Test
    void needsATokenAndNeverPrintsIt() {
        UnusualWhalesProperties withToken = properties(null);
        assertThat(withToken.toString()).doesNotContain(TOKEN).contains("token=***");

        UnusualWhalesProperties noToken = new UnusualWhalesProperties(true, withToken.baseUrl(),
                withToken.socketUrl(), " ", "100001", "ua", null, 3, 3, Duration.ofMillis(1), Duration.ofMillis(1),
                Duration.ofSeconds(1), null);
        assertThatThrownBy(() -> new UnusualWhalesClient(noToken, transport, new RequestBudget(null, clock()), health,
                sleeper, UwTestSupport.JSON))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("UW_API_TOKEN");
    }
}
