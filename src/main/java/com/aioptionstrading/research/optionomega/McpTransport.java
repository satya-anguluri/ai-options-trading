package com.aioptionstrading.research.optionomega;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpTimeoutException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

/** Sends one MCP message as an HTTP POST. Swapped for a fake in tests so no test touches the network. */
@FunctionalInterface
public interface McpTransport {

    Response post(URI uri, Map<String, String> headers, String body, Duration timeout)
            throws IOException, InterruptedException;

    record Response(int status, Map<String, List<String>> headers, String body) {

        public Response {
            headers = headers == null ? Map.of() : headers;
            body = body == null ? "" : body;
        }

        public String header(String name) {
            for (Map.Entry<String, List<String>> e : headers.entrySet()) {
                if (e.getKey() != null && e.getKey().equalsIgnoreCase(name) && !e.getValue().isEmpty()) {
                    return e.getValue().get(0);
                }
            }
            return null;
        }
    }

    /**
     * The JDK client. A JSON reply is read whole. An event stream is read only until the event that
     * carries the reply (a {@code result} or {@code error}), then closed, because a server may keep the
     * stream open afterwards. The whole read, stream included, ends at {@code timeout}.
     */
    static McpTransport jdk(Duration connectTimeout) {
        HttpClient http = HttpClient.newBuilder()
                .connectTimeout(connectTimeout)
                .followRedirects(HttpClient.Redirect.NEVER)
                .build();
        ObjectMapper json = new ObjectMapper();
        return (uri, headers, body, timeout) -> {
            HttpRequest.Builder request = HttpRequest.newBuilder(uri).timeout(timeout)
                    .POST(HttpRequest.BodyPublishers.ofString(body));
            headers.forEach(request::header);
            HttpResponse<InputStream> response = http.send(request.build(), HttpResponse.BodyHandlers.ofInputStream());
            InputStream in = response.body();
            Watchdog watchdog = closeAfter(in, timeout);
            try (in; watchdog) {
                String type = response.headers().firstValue("Content-Type").orElse("");
                String text = type.startsWith("text/event-stream") ? untilReply(in, json)
                        : new String(in.readAllBytes(), StandardCharsets.UTF_8);
                if (watchdog.fired()) {
                    throw new HttpTimeoutException("MCP reply did not arrive within " + timeout);
                }
                return new Response(response.statusCode(), response.headers().map(), text);
            } catch (IOException e) {
                if (watchdog.fired()) {
                    throw new HttpTimeoutException("MCP reply did not arrive within " + timeout);
                }
                throw e;
            }
        };
    }

    /** Reads events up to and including the first one that is a reply, and returns that much of the stream. */
    static String untilReply(InputStream in, ObjectMapper json) throws IOException {
        BufferedReader reader = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8));
        StringBuilder seen = new StringBuilder();
        StringBuilder data = new StringBuilder();
        String line;
        while ((line = reader.readLine()) != null) {
            seen.append(line).append('\n');
            if (line.startsWith("data:")) {
                data.append(line.substring(5).strip());
            } else if (line.isEmpty() && !data.isEmpty()) {
                try {
                    JsonNode event = json.readTree(data.toString());
                    if (event != null && (event.has("result") || event.has("error"))) {
                        return seen.toString();
                    }
                } catch (IOException notJson) {
                    // Not a JSON-RPC message; keep reading.
                }
                data.setLength(0);
            }
        }
        return seen.toString();
    }

    /** Closes the stream when the time is up, so a read that would wait for ever returns. */
    private static Watchdog closeAfter(InputStream in, Duration timeout) {
        Watchdog w = new Watchdog();
        w.task = CompletableFuture.runAsync(() -> {
            w.fired = true;
            try {
                in.close();
            } catch (IOException ignored) {
                // Already closed.
            }
        }, CompletableFuture.delayedExecutor(timeout.toMillis(), TimeUnit.MILLISECONDS));
        return w;
    }

    final class Watchdog implements AutoCloseable {
        private volatile boolean fired;
        private CompletableFuture<Void> task;

        boolean fired() {
            return fired;
        }

        @Override
        public void close() {
            task.cancel(false);
        }
    }
}
