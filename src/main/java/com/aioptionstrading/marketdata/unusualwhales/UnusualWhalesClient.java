package com.aioptionstrading.marketdata.unusualwhales;

import com.aioptionstrading.marketdata.ProviderHealth;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.StringJoiner;
import java.util.concurrent.Semaphore;
import java.util.regex.Pattern;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Low-level REST client for the Unusual Whales API.
 *
 * <ul>
 *   <li>Sends the bearer token and the client id header the provider requires.</li>
 *   <li>Retries rate limits (429), server errors and network failures a bounded number of times
 *       with exponential backoff, honouring {@code Retry-After}. Never retries 401, 403 or 4xx.</li>
 *   <li>Stops before the monthly request budget is used up, and keeps no more requests in flight
 *       than the provider allows.</li>
 *   <li>Records every outcome in {@link ProviderHealth} so degraded data is visible.</li>
 *   <li>Logs and reports the endpoint path only. The token is never logged or put in a message.</li>
 * </ul>
 */
public class UnusualWhalesClient {

    public static final String PROVIDER = "unusual_whales";

    private static final Logger log = LoggerFactory.getLogger(UnusualWhalesClient.class);
    private static final Pattern PATH = Pattern.compile("^/api/[A-Za-z0-9_\\-./]+$");
    private static final Pattern TICKER = Pattern.compile("^[A-Z0-9][A-Z0-9.\\-]{0,9}$");

    private final UnusualWhalesProperties properties;
    private final UwHttpTransport transport;
    private final RequestBudget budget;
    private final ProviderHealth health;
    private final Sleeper sleeper;
    private final Semaphore inFlight;
    private final ObjectMapper json;

    public UnusualWhalesClient(UnusualWhalesProperties properties, UwHttpTransport transport, RequestBudget budget,
            ProviderHealth health, Sleeper sleeper, ObjectMapper json) {
        if (!properties.hasToken()) {
            throw new IllegalStateException("Unusual Whales is enabled but UW_API_TOKEN is not set");
        }
        this.properties = properties;
        this.transport = transport;
        this.budget = budget;
        this.health = health;
        this.sleeper = sleeper;
        this.inFlight = new Semaphore(properties.maxConcurrentRequests(), true);
        this.json = json;
    }

    /** Checks a ticker before it goes into a URL path, so input can never change the endpoint. */
    public static String ticker(String ticker) {
        String upper = ticker == null ? "" : ticker.trim().toUpperCase();
        if (!TICKER.matcher(upper).matches()) {
            throw new IllegalArgumentException("Not a ticker symbol: " + ticker);
        }
        return upper;
    }

    /** GETs an endpoint and returns its {@code data} element (or the whole body when there is none). */
    public JsonNode getData(String path, Map<String, ?> query) {
        JsonNode body = get(path, query);
        JsonNode data = body.get("data");
        return data != null ? data : body;
    }

    /**
     * Reads every page of a {@code limit}/{@code page} endpoint, up to {@code maxPages}. Paging stops
     * at the first page with fewer than {@code pageSize} rows.
     */
    public Paged getAllPages(String path, Map<String, ?> query, int pageSize, int maxPages) {
        return getAllPages(path, query, pageSize, maxPages, PageEnd.SHORT_PAGE);
    }

    /** How a paged endpoint marks its last page. */
    public enum PageEnd {
        /** A page with fewer than {@code limit} rows is the last one. */
        SHORT_PAGE,
        /** Only an empty page ends the walk; a short page may still be followed by more rows. */
        EMPTY_PAGE
    }

    /**
     * Reads every page of a {@code limit}/{@code page} endpoint, up to {@code maxPages}, stopping as
     * {@code end} says. A 503 on a page is retried on that same page by {@link #get}.
     */
    public Paged getAllPages(String path, Map<String, ?> query, int pageSize, int maxPages, PageEnd end) {
        if (pageSize < 1 || maxPages < 1) {
            throw new IllegalArgumentException("pageSize and maxPages must be positive");
        }
        List<JsonNode> items = new ArrayList<>();
        for (int page = 0; page < maxPages; page++) {
            Map<String, Object> pageQuery = new LinkedHashMap<>(query);
            pageQuery.put("limit", pageSize);
            pageQuery.put("page", page);
            JsonNode data = getData(path, pageQuery);
            if (!data.isArray()) {
                throw new UnusualWhalesException(path, 200, "Expected a list from " + path);
            }
            data.forEach(items::add);
            boolean last = end == PageEnd.EMPTY_PAGE ? data.isEmpty() : data.size() < pageSize;
            if (last) {
                return new Paged(List.copyOf(items), true);
            }
        }
        log.warn("Stopped reading {} after {} pages; more rows may exist", path, maxPages);
        return new Paged(List.copyOf(items), false);
    }

    /** Rows from a paged endpoint. {@code complete} is false when paging stopped at the page cap. */
    public record Paged(List<JsonNode> items, boolean complete) {
    }

    /** GETs an endpoint and returns the parsed body. */
    public JsonNode get(String path, Map<String, ?> query) {
        if (path == null || !PATH.matcher(path).matches() || path.contains("..")) {
            throw new IllegalArgumentException("Not an Unusual Whales API path: " + path);
        }
        URI uri = URI.create(properties.baseUrl().toString().replaceAll("/+$", "") + path + queryString(query));
        Map<String, String> headers = Map.of(
                "Authorization", "Bearer " + properties.token(),
                "UW-CLIENT-API-ID", properties.clientApiId(),
                "Accept", "application/json",
                "User-Agent", properties.userAgent());

        int attempt = 0;
        while (true) {
            if (!budget.tryAcquire()) {
                throw new UnusualWhalesException.QuotaExceeded(path, "monthly request budget used up");
            }
            UwHttpTransport.Response response;
            try {
                response = send(uri, headers);
            } catch (IOException e) {
                if (attempt >= properties.maxRetries()) {
                    health.recordFailure("No response from " + path);
                    throw new UnusualWhalesException.Unavailable(path, 0, e);
                }
                backoff(path, attempt++, null, "network error");
                continue;
            }

            int status = response.status();
            if (status >= 200 && status < 300) {
                JsonNode body = parse(path, response);
                health.recordSuccess();
                return body;
            }
            if (status == 401) {
                health.recordFailure("Token rejected");
                throw new UnusualWhalesException.AuthenticationFailed(path);
            }
            if (status == 403) {
                throw new UnusualWhalesException.NotEntitled(path, errorCode(response));
            }
            if (status == 429 || status >= 500) {
                if (attempt >= properties.maxRetries()) {
                    health.recordFailure((status == 429 ? "Rate limited on " : "Status " + status + " from ") + path);
                    if (status == 429) {
                        throw new UnusualWhalesException.QuotaExceeded(path, "rate limited after retries");
                    }
                    throw new UnusualWhalesException.Unavailable(path, status, null);
                }
                backoff(path, attempt++, response.header("Retry-After"), "status " + status);
                continue;
            }
            throw new UnusualWhalesException.InvalidRequest(path, status);
        }
    }

    public RequestBudget budget() {
        return budget;
    }

    private UwHttpTransport.Response send(URI uri, Map<String, String> headers) throws IOException {
        try {
            inFlight.acquire();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IOException("Interrupted while waiting for a request slot", e);
        }
        try {
            return transport.get(uri, headers, properties.requestTimeout());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IOException("Interrupted during request", e);
        } finally {
            inFlight.release();
        }
    }

    private void backoff(String path, int attempt, String retryAfter, String why) {
        Duration delay = properties.initialBackoff().multipliedBy(1L << Math.min(attempt, 20));
        Duration hinted = retryAfterSeconds(retryAfter);
        if (hinted != null && hinted.compareTo(delay) > 0) {
            delay = hinted;
        }
        if (delay.compareTo(properties.maxBackoff()) > 0) {
            delay = properties.maxBackoff();
        }
        log.info("Retrying {} after {} ({}), attempt {} of {}", path, delay, why, attempt + 1, properties.maxRetries());
        try {
            sleeper.sleep(delay);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new UnusualWhalesException.Unavailable(path, 0, e);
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
            return null; // HTTP-date form; fall back to exponential backoff
        }
    }

    private JsonNode parse(String path, UwHttpTransport.Response response) {
        try {
            return json.readTree(response.body());
        } catch (JsonProcessingException e) {
            health.recordFailure("Unreadable response from " + path);
            throw new UnusualWhalesException(path, response.status(), "Unreadable response from " + path);
        }
    }

    private String errorCode(UwHttpTransport.Response response) {
        try {
            JsonNode body = json.readTree(response.body());
            for (String field : List.of("code", "error", "error_code")) {
                JsonNode value = body.get(field);
                if (value != null && value.isTextual() && value.asText().matches("[a-z_]{1,64}")) {
                    return value.asText();
                }
            }
        } catch (JsonProcessingException | RuntimeException ignored) {
            // the status alone is enough
        }
        return null;
    }

    static String queryString(Map<String, ?> query) {
        if (query == null || query.isEmpty()) {
            return "";
        }
        StringJoiner joined = new StringJoiner("&", "?", "");
        query.forEach((key, value) -> {
            if (value instanceof Collection<?> values) {
                values.forEach(v -> joined.add(encode(key) + "=" + encode(String.valueOf(v))));
            } else if (value != null) {
                joined.add(encode(key) + "=" + encode(String.valueOf(value)));
            }
        });
        return joined.length() == 1 ? "" : joined.toString();
    }

    private static String encode(String value) {
        return URLEncoder.encode(value, StandardCharsets.UTF_8);
    }

    /** Waits between retries. Tests pass one that records the delay instead of sleeping. */
    @FunctionalInterface
    public interface Sleeper {
        void sleep(Duration duration) throws InterruptedException;

        Sleeper REAL = duration -> Thread.sleep(duration.toMillis());
    }
}
