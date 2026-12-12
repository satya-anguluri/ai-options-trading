package com.aioptionstrading.broker.alpaca;

import com.aioptionstrading.broker.BrokerException;
import com.aioptionstrading.broker.Sleeper;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.MissingNode;
import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.StringJoiner;
import java.util.regex.Pattern;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Low-level REST client for Alpaca's trading API.
 *
 * <ul>
 *   <li>Sends the key id and secret in Alpaca's {@code APCA-API-KEY-ID} and
 *       {@code APCA-API-SECRET-KEY} headers. Neither is ever logged or put in a message.</li>
 *   <li>Paces itself under the per-minute request limit.</li>
 *   <li>Retries reads and cancels on network errors, 429 and 5xx with backoff capped at
 *       {@code maxBackoff}; a longer {@code Retry-After} from the broker is still waited out.</li>
 *   <li>Never retries an order submission or replacement after it may have reached the broker. A
 *       network error, timeout or 5xx there throws {@link BrokerException.OutcomeUnknown}, so the
 *       caller looks the order up instead. A 429 means the broker turned the request away before
 *       acting on it, so that alone is retried.</li>
 * </ul>
 */
class AlpacaClient {

    private static final Logger log = LoggerFactory.getLogger(AlpacaClient.class);
    private static final Pattern PATH = Pattern.compile("^/v2/[A-Za-z0-9_\\-./:]+$");

    /** How a request may be retried. */
    enum Retry {
        /** Reads and cancels: safe to send again. */
        SAFE,
        /** Orders and replacements: only a 429 may be retried. */
        WRITE
    }

    private final URI baseUrl;
    private final String keyId;
    private final String secret;
    private final AlpacaProperties properties;
    private final AlpacaHttp http;
    private final RateLimiter limiter;
    private final Sleeper sleeper;
    private final ObjectMapper json;

    AlpacaClient(URI baseUrl, String keyId, String secret, AlpacaProperties properties, AlpacaHttp http, Clock clock,
            Sleeper sleeper, ObjectMapper json) {
        this.baseUrl = Objects.requireNonNull(baseUrl, "baseUrl");
        this.keyId = requireText(keyId, "key id");
        this.secret = requireText(secret, "secret");
        this.properties = properties;
        this.http = http;
        this.limiter = new RateLimiter(properties.requestsPerMinute(), clock, sleeper);
        this.sleeper = sleeper;
        this.json = json;
    }

    JsonNode get(String path, Map<String, ?> query) {
        return send("GET", path, query, null, Retry.SAFE).body();
    }

    /** GET that returns {@code null} on 404 instead of throwing. */
    JsonNode getOrNull(String path, Map<String, ?> query) {
        try {
            return get(path, query);
        } catch (BrokerException.NotFound e) {
            return null;
        }
    }

    JsonNode post(String path, Object body) {
        return send("POST", path, Map.of(), write(body), Retry.WRITE).body();
    }

    JsonNode patch(String path, Object body) {
        return send("PATCH", path, Map.of(), write(body), Retry.WRITE).body();
    }

    /** Returns the HTTP status: 204 when the cancel was accepted, 422 when the order can't be cancelled. */
    int delete(String path) {
        return send("DELETE", path, Map.of(), null, Retry.SAFE).status();
    }

    record Reply(int status, JsonNode body) {
    }

    Reply send(String method, String path, Map<String, ?> query, String body, Retry retry) {
        if (path == null || !PATH.matcher(path).matches() || path.contains("..")) {
            throw new IllegalArgumentException("Not an Alpaca trading API path: " + path);
        }
        URI uri = URI.create(baseUrl.toString().replaceAll("/+$", "") + path + queryString(query));
        Map<String, String> headers = new LinkedHashMap<>();
        headers.put("APCA-API-KEY-ID", keyId);
        headers.put("APCA-API-SECRET-KEY", secret);
        headers.put("Accept", "application/json");
        if (body != null) {
            headers.put("Content-Type", "application/json");
        }
        String what = method + " " + path;
        int attempt = 0;
        while (true) {
            AlpacaHttp.Response response;
            try {
                limiter.acquire();
                response = http.send(method, uri, headers, body, properties.requestTimeout());
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw retry == Retry.WRITE
                        ? new BrokerException.OutcomeUnknown("Interrupted during " + what, 0, e)
                        : new BrokerException.Unavailable("Interrupted during " + what, 0, e);
            } catch (IOException e) {
                if (retry == Retry.WRITE) {
                    throw new BrokerException.OutcomeUnknown("No response to " + what, 0, e);
                }
                if (attempt >= properties.maxRetries()) {
                    throw new BrokerException.Unavailable("No response to " + what, 0, e);
                }
                backoff(what, attempt++, null, "network error");
                continue;
            }

            int status = response.status();
            if (status >= 200 && status < 300) {
                try {
                    return new Reply(status, parse(what, response));
                } catch (BrokerException.Unavailable e) {
                    if (retry == Retry.WRITE) {
                        // The broker accepted the request but its reply can't be read.
                        throw new BrokerException.OutcomeUnknown("Unreadable reply to " + what, status, e);
                    }
                    throw e;
                }
            }
            if (status == 429) {
                if (attempt >= properties.maxRetries()) {
                    throw new BrokerException.Unavailable("Rate limited on " + what + " after retries", status, null);
                }
                backoff(what, attempt++, response.header("Retry-After"), "rate limited");
                continue;
            }
            if (status >= 500) {
                if (retry == Retry.WRITE) {
                    throw new BrokerException.OutcomeUnknown("Status " + status + " from " + what, status, null);
                }
                if (attempt >= properties.maxRetries()) {
                    throw new BrokerException.Unavailable("Status " + status + " from " + what, status, null);
                }
                backoff(what, attempt++, response.header("Retry-After"), "status " + status);
                continue;
            }
            if (status == 401) {
                throw new BrokerException.AuthenticationFailed("Alpaca refused the paper keys on " + what, status);
            }
            if (status == 404) {
                throw new BrokerException.NotFound("Not found: " + what);
            }
            if (status == 422 && "DELETE".equals(method)) {
                return new Reply(status, MissingNode.getInstance());
            }
            if (status == 403 && retry == Retry.SAFE) {
                throw new BrokerException.AuthenticationFailed("Alpaca refused access on " + what, status);
            }
            throw new BrokerException.Rejected("Alpaca rejected " + what + errorDetail(response), status);
        }
    }

    private void backoff(String what, int attempt, String retryAfter, String why) {
        Duration delay = properties.initialBackoff().multipliedBy(1L << Math.min(attempt, 20));
        if (delay.compareTo(properties.maxBackoff()) > 0) {
            delay = properties.maxBackoff();
        }
        // The cap bounds our own backoff only; the broker's Retry-After stays a minimum, or the
        // retry would arrive while the account is still rate limited.
        Duration hinted = retryAfterSeconds(retryAfter);
        if (hinted != null && hinted.compareTo(delay) > 0) {
            delay = hinted;
        }
        log.info("Retrying {} after {} ({}), attempt {} of {}", what, delay, why, attempt + 1, properties.maxRetries());
        try {
            sleeper.sleep(delay);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new BrokerException.Unavailable("Interrupted while waiting to retry " + what, 0, e);
        }
    }

    private static Duration retryAfterSeconds(String value) {
        if (value == null) {
            return null;
        }
        try {
            long seconds = Long.parseLong(value.trim());
            return seconds >= 0 ? Duration.ofSeconds(seconds) : null;
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private JsonNode parse(String what, AlpacaHttp.Response response) {
        if (response.body().isBlank()) {
            return MissingNode.getInstance();
        }
        try {
            return json.readTree(response.body());
        } catch (JsonProcessingException e) {
            throw new BrokerException.Unavailable("Unreadable response to " + what, response.status(), e);
        }
    }

    /** Alpaca's error code and message, kept short. Bodies never contain the keys. */
    private String errorDetail(AlpacaHttp.Response response) {
        try {
            JsonNode body = json.readTree(response.body());
            String code = body.path("code").asText("");
            String message = body.path("message").asText("");
            if (message.length() > 200) {
                message = message.substring(0, 200);
            }
            message = message.replaceAll("[\\r\\n]+", " ");
            if (code.isEmpty() && message.isEmpty()) {
                return " (status " + response.status() + ")";
            }
            return " (status " + response.status() + (code.isEmpty() ? "" : ", code " + code)
                    + (message.isEmpty() ? "" : ": " + message) + ")";
        } catch (JsonProcessingException | RuntimeException e) {
            return " (status " + response.status() + ")";
        }
    }

    private String write(Object body) {
        try {
            return json.writeValueAsString(body);
        } catch (JsonProcessingException e) {
            throw new IllegalArgumentException("Could not write request body", e);
        }
    }

    static String queryString(Map<String, ?> query) {
        if (query == null || query.isEmpty()) {
            return "";
        }
        StringJoiner joined = new StringJoiner("&", "?", "");
        query.forEach((key, value) -> {
            if (value != null) {
                joined.add(encode(key) + "=" + encode(String.valueOf(value)));
            }
        });
        return joined.length() == 1 ? "" : joined.toString();
    }

    private static String encode(String value) {
        return URLEncoder.encode(value, StandardCharsets.UTF_8);
    }

    private static String requireText(String value, String name) {
        if (value == null || value.isBlank()) {
            throw new IllegalStateException("The Alpaca paper " + name + " is not set");
        }
        return value;
    }

    @Override
    public String toString() {
        return "AlpacaClient[baseUrl=" + baseUrl + ", keys=***]";
    }
}
