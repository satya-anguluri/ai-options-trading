package com.aioptionstrading.marketdata.unusualwhales;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.Map;

/** Fakes shared by the Unusual Whales tests. Nothing here touches the network. */
final class UwTestSupport {

    static final String TOKEN = "test-token-6b1f0c2e-not-real";
    static final Instant NOW = Instant.parse("2024-02-01T21:00:00Z");
    static final ObjectMapper JSON = new ObjectMapper();

    private UwTestSupport() {
    }

    static Clock clock() {
        return Clock.fixed(NOW, ZoneOffset.UTC);
    }

    static UnusualWhalesProperties properties(Integer monthlyBudget) {
        return new UnusualWhalesProperties(true, URI.create("https://api.unusualwhales.com"),
                URI.create("wss://api.unusualwhales.com/socket"), TOKEN, "100001", "ai-options-trading/test",
                monthlyBudget, 3, 3, Duration.ofMillis(500), Duration.ofSeconds(10), Duration.ofSeconds(15),
                new UnusualWhalesProperties.Stream(true, Duration.ofSeconds(1), Duration.ofSeconds(8), 100));
    }

    static String fixture(String name) {
        try (InputStream in = UwTestSupport.class.getResourceAsStream("/fixtures/unusualwhales/" + name)) {
            if (in == null) {
                throw new IllegalArgumentException("No fixture " + name);
            }
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }

    static UwHttpTransport.Response ok(String body) {
        return new UwHttpTransport.Response(200, Map.of(), body);
    }

    static UwHttpTransport.Response status(int status, String body, Map<String, List<String>> headers) {
        return new UwHttpTransport.Response(status, headers, body);
    }

    /** Returns queued responses in order and records every request. */
    static final class FakeTransport implements UwHttpTransport {

        final List<URI> uris = new ArrayList<>();
        final List<Map<String, String>> headers = new ArrayList<>();
        private final Deque<Object> responses = new ArrayDeque<>();

        FakeTransport then(Response response) {
            responses.add(response);
            return this;
        }

        FakeTransport thenFail(IOException error) {
            responses.add(error);
            return this;
        }

        @Override
        public Response get(URI uri, Map<String, String> requestHeaders, Duration timeout) throws IOException {
            uris.add(uri);
            headers.add(requestHeaders);
            Object next = responses.poll();
            if (next == null) {
                throw new AssertionError("Unexpected request to " + uri.getPath());
            }
            if (next instanceof IOException e) {
                throw e;
            }
            return (Response) next;
        }
    }

    /** Records backoff delays instead of sleeping. */
    static final class RecordingSleeper implements UnusualWhalesClient.Sleeper {
        final List<Duration> delays = new ArrayList<>();

        @Override
        public void sleep(Duration duration) {
            delays.add(duration);
        }
    }
}
