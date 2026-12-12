package com.aioptionstrading.broker.alpaca;

import static com.aioptionstrading.broker.alpaca.AlpacaTestSupport.JSON;
import static com.aioptionstrading.broker.alpaca.AlpacaTestSupport.KEY_ID;
import static com.aioptionstrading.broker.alpaca.AlpacaTestSupport.NOW;
import static com.aioptionstrading.broker.alpaca.AlpacaTestSupport.SECRET;
import static com.aioptionstrading.broker.alpaca.AlpacaTestSupport.ok;
import static com.aioptionstrading.broker.alpaca.AlpacaTestSupport.properties;
import static com.aioptionstrading.broker.alpaca.AlpacaTestSupport.status;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.aioptionstrading.broker.BrokerException;
import com.aioptionstrading.broker.alpaca.AlpacaTestSupport.FakeClock;
import com.aioptionstrading.broker.alpaca.AlpacaTestSupport.FakeHttp;
import java.io.IOException;
import java.net.SocketTimeoutException;
import java.net.URI;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class AlpacaClientTest {

    private final FakeHttp http = new FakeHttp();
    private final FakeClock clock = new FakeClock(NOW);

    private AlpacaClient client(int perMinute) {
        return new AlpacaClient(AlpacaPaperBroker.PAPER_URL, KEY_ID, SECRET, properties(perMinute), http, clock,
                clock.sleeper(), JSON);
    }

    @Test
    void retriesAReadAfterAServerErrorAndANetworkError() {
        http.then(status(503, "")).thenFail(new IOException("connection reset")).then(ok("{\"is_open\":true}"));

        assertThat(client(190).get("/v2/clock", Map.of()).get("is_open").asBoolean()).isTrue();
        assertThat(http.sent).hasSize(3);
        assertThat(clock.sleeps).containsExactly(Duration.ofMillis(500), Duration.ofSeconds(1));
    }

    @Test
    void honoursRetryAfterOnARateLimit() {
        http.then(status(429, "", Map.of("Retry-After", List.of("7")))).then(ok("{}"));

        client(190).get("/v2/clock", Map.of());

        assertThat(clock.sleeps).containsExactly(Duration.ofSeconds(7));
    }

    @Test
    void aRetryAfterLongerThanTheBackoffCapIsStillWaitedOut() {
        http.then(status(429, "", Map.of("Retry-After", List.of("60")))).then(ok("{}"));

        client(190).get("/v2/clock", Map.of());

        assertThat(clock.sleeps).containsExactly(Duration.ofSeconds(60));
    }

    @Test
    void givesUpOnReadsAfterTheRetryLimit() {
        http.then(status(500, "")).then(status(500, "")).then(status(500, "")).then(status(500, ""));

        assertThatThrownBy(() -> client(190).get("/v2/clock", Map.of()))
                .isInstanceOf(BrokerException.Unavailable.class);
        assertThat(http.sent).hasSize(4);
    }

    @Test
    void neverResendsAnOrderAfterATimeout() {
        http.thenFail(new SocketTimeoutException("read timed out"));

        assertThatThrownBy(() -> client(190).post("/v2/orders", Map.of("client_order_id", "x")))
                .isInstanceOf(BrokerException.OutcomeUnknown.class);
        assertThat(http.sent).hasSize(1);
    }

    @Test
    void neverResendsAnOrderAfterAServerError() {
        http.then(status(502, ""));

        assertThatThrownBy(() -> client(190).post("/v2/orders", Map.of("client_order_id", "x")))
                .isInstanceOf(BrokerException.OutcomeUnknown.class);
        assertThat(http.sent).hasSize(1);
    }

    @Test
    void neverResendsAReplacementAfterATimeout() {
        http.thenFail(new SocketTimeoutException("read timed out"));

        assertThatThrownBy(() -> client(190).patch("/v2/orders/abc", Map.of("limit_price", "1")))
                .isInstanceOf(BrokerException.OutcomeUnknown.class);
        assertThat(http.sent).hasSize(1);
    }

    @Test
    void resendsAnOrderTheBrokerTurnedAwayForRateLimiting() {
        http.then(status(429, "")).then(ok("{\"id\":\"o1\"}"));

        assertThat(client(190).post("/v2/orders", Map.of("client_order_id", "x")).get("id").asText()).isEqualTo("o1");
        assertThat(http.sent).hasSize(2);
        assertThat(http.sent.get(0).body()).isEqualTo(http.sent.get(1).body());
    }

    @Test
    void retriesACancelBecauseCancellingTwiceIsHarmless() {
        http.thenFail(new IOException("reset")).then(status(204, ""));

        assertThat(client(190).delete("/v2/orders/abc")).isEqualTo(204);
    }

    @Test
    void doesNotRetryRefusedKeys() {
        http.then(status(401, "{\"message\":\"unauthorized\"}"));

        assertThatThrownBy(() -> client(190).get("/v2/account", Map.of()))
                .isInstanceOf(BrokerException.AuthenticationFailed.class)
                .hasMessageNotContaining(SECRET);
        assertThat(http.sent).hasSize(1);
    }

    @Test
    void waitsRatherThanGoOverThePerMinuteLimit() {
        http.then(ok("{}")).then(ok("{}")).then(ok("{}"));
        AlpacaClient client = client(2);

        client.get("/v2/clock", Map.of());
        client.get("/v2/clock", Map.of());
        assertThat(clock.sleeps).isEmpty();
        client.get("/v2/clock", Map.of());

        assertThat(clock.sleeps).containsExactly(Duration.ofMinutes(1));
    }

    @Test
    void refusesPathsOutsideTheTradingApi() {
        AlpacaClient client = client(190);

        assertThatThrownBy(() -> client.get("/v2/../admin", Map.of())).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> client.get("https://example.com/v2/account", Map.of()))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> client.get("/v1/account", Map.of())).isInstanceOf(IllegalArgumentException.class);
        assertThat(http.sent).isEmpty();
    }

    @Test
    void neverShowsTheKeys() {
        assertThat(client(190).toString()).doesNotContain(SECRET).doesNotContain(KEY_ID);
    }

    @Test
    void buildsEncodedQueryStrings() {
        assertThat(AlpacaClient.queryString(Map.of())).isEmpty();
        java.util.Map<String, Object> query = new java.util.LinkedHashMap<>();
        query.put("after", "2026-12-10T00:00:00Z");
        query.put("page_token", null);
        assertThat(AlpacaClient.queryString(query)).isEqualTo("?after=2026-12-10T00%3A00%3A00Z");
    }

    @Test
    void sendsToThePaperHostOnly() {
        http.then(ok("{}"));
        client(190).get("/v2/clock", Map.of());

        assertThat(http.last().uri()).isEqualTo(URI.create("https://paper-api.alpaca.markets/v2/clock"));
    }
}
