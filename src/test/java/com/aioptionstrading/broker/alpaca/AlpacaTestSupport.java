package com.aioptionstrading.broker.alpaca;

import com.aioptionstrading.account.TradingMode;
import com.aioptionstrading.broker.Sleeper;
import com.aioptionstrading.config.TradingProperties;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.Map;

/** Fakes shared by the Alpaca tests. Nothing here touches the network. */
final class AlpacaTestSupport {

    static final String KEY_ID = "PKTESTKEYID00000NOTREAL";
    static final String SECRET = "test-secret-3c9a1d-not-real";
    static final Instant NOW = Instant.parse("2026-12-14T15:15:00Z");
    static final ObjectMapper JSON = new ObjectMapper();

    private AlpacaTestSupport() {
    }

    static TradingProperties paperTrading(String baseUrl) {
        return new TradingProperties(TradingMode.PAPER,
                new TradingProperties.Environment(baseUrl, new TradingProperties.BrokerCredentials(KEY_ID, SECRET)),
                new TradingProperties.LiveEnvironment(false, null, null));
    }

    static AlpacaProperties properties(int perMinute) {
        return new AlpacaProperties(true, perMinute, 3, Duration.ofMillis(500), Duration.ofSeconds(10),
                Duration.ofSeconds(15), 3, Duration.ofSeconds(2));
    }

    static String fixture(String name) {
        try (InputStream in = AlpacaTestSupport.class.getResourceAsStream("/fixtures/alpaca/" + name)) {
            if (in == null) {
                throw new IllegalArgumentException("No fixture " + name);
            }
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }

    static AlpacaHttp.Response ok(String body) {
        return new AlpacaHttp.Response(200, Map.of(), body);
    }

    static AlpacaHttp.Response status(int status, String body) {
        return new AlpacaHttp.Response(status, Map.of(), body);
    }

    static AlpacaHttp.Response status(int status, String body, Map<String, List<String>> headers) {
        return new AlpacaHttp.Response(status, headers, body);
    }

    /** One request the fake received. */
    record Sent(String method, URI uri, Map<String, String> headers, String body) {

        String path() {
            return uri.getRawPath();
        }

        String query() {
            return uri.getRawQuery() == null ? "" : uri.getRawQuery();
        }
    }

    /** Returns queued responses in order and records every request. */
    static final class FakeHttp implements AlpacaHttp {

        final List<Sent> sent = new ArrayList<>();
        private final Deque<Object> responses = new ArrayDeque<>();

        FakeHttp then(Response response) {
            responses.add(response);
            return this;
        }

        FakeHttp thenFixture(String name) {
            return then(ok(fixture(name)));
        }

        FakeHttp thenFail(IOException error) {
            responses.add(error);
            return this;
        }

        @Override
        public Response send(String method, URI uri, Map<String, String> headers, String body, Duration timeout)
                throws IOException {
            sent.add(new Sent(method, uri, Map.copyOf(headers), body));
            Object next = responses.poll();
            if (next == null) {
                throw new AssertionError("Unexpected request " + method + " " + uri);
            }
            if (next instanceof IOException e) {
                throw e;
            }
            return (Response) next;
        }

        Sent last() {
            return sent.get(sent.size() - 1);
        }
    }

    /** A clock that only moves when the code under test sleeps. */
    static final class FakeClock extends Clock {

        private Instant now;
        final List<Duration> sleeps = new ArrayList<>();

        FakeClock(Instant start) {
            this.now = start;
        }

        Sleeper sleeper() {
            return d -> {
                sleeps.add(d);
                now = now.plus(d);
            };
        }

        @Override
        public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return now;
        }
    }

    static AlpacaPaperBroker broker(FakeHttp http, FakeClock clock) {
        return AlpacaPaperBroker.create(paperTrading(null), properties(190), http, clock, clock.sleeper(), JSON);
    }
}
