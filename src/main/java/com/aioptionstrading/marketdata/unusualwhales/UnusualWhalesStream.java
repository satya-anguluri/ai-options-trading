package com.aioptionstrading.marketdata.unusualwhales;

import com.aioptionstrading.marketdata.DataProvenance;
import com.aioptionstrading.marketdata.ProviderHealth;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.net.URI;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Consumer;
import java.util.regex.Pattern;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.SmartLifecycle;

/**
 * Live Unusual Whales websocket channels (flow alerts, option trades, prices and so on).
 *
 * <ul>
 *   <li>Joins every subscribed channel on connect, and again after each reconnect.</li>
 *   <li>Reconnects with exponential backoff up to a cap until {@link #stop()} is called.</li>
 *   <li>Drops repeated messages, by their {@code id} where the channel has one, otherwise by
 *       their content when they carry their own time. Untimed messages are always delivered.</li>
 *   <li>The provider does not resend messages missed while disconnected, so each reconnect is
 *       reported as a {@link Gap} for callers to backfill over REST.</li>
 *   <li>Marks the provider degraded while disconnected. The token travels in the connection URL,
 *       which is never logged.</li>
 * </ul>
 *
 * <p>Websockets need an Unusual Whales plan that includes them (API Advanced at the time of writing).
 */
public class UnusualWhalesStream implements SmartLifecycle {

    private static final Logger log = LoggerFactory.getLogger(UnusualWhalesStream.class);
    private static final Pattern CHANNEL = Pattern.compile("^[A-Za-z0-9_\\-]+(:[A-Za-z0-9_.\\-]+)?$");

    private final UnusualWhalesProperties properties;
    private final UwSocket.Connector connector;
    private final ProviderHealth health;
    private final ObjectMapper json;
    private final Clock clock;
    private final Scheduler scheduler;

    private final Map<String, List<Consumer<Message>>> subscriptions = new LinkedHashMap<>();
    private final List<Consumer<Gap>> gapListeners = new CopyOnWriteArrayList<>();
    private final LinkedHashMap<String, Boolean> recentIds;

    private boolean running;
    private int generation;
    private int reconnectAttempt;
    private UwSocket socket;
    private Instant disconnectedAt;
    private StringBuilder partial = new StringBuilder();
    private long malformedMessages;
    private long duplicateMessages;
    private long unreadableRecords;

    public UnusualWhalesStream(UnusualWhalesProperties properties, UwSocket.Connector connector, ProviderHealth health,
            ObjectMapper json, Clock clock, Scheduler scheduler) {
        if (!properties.hasToken()) {
            throw new IllegalStateException("Unusual Whales streaming is enabled but UW_API_TOKEN is not set");
        }
        this.properties = properties;
        this.connector = connector;
        this.health = health;
        this.json = json;
        this.clock = clock;
        this.scheduler = scheduler;
        int window = Math.max(1, properties.stream().dedupeWindow());
        this.recentIds = new LinkedHashMap<>(16, 0.75f, false) {
            @Override
            protected boolean removeEldestEntry(Map.Entry<String, Boolean> eldest) {
                return size() > window;
            }
        };
    }

    /**
     * Receives messages from a channel, such as {@code flow-alerts} or {@code option_trades:SPY}.
     * Joins it straight away if the stream is connected.
     */
    public synchronized void subscribe(String channel, Consumer<Message> listener) {
        if (channel == null || !CHANNEL.matcher(channel).matches()) {
            throw new IllegalArgumentException("Not an Unusual Whales channel: " + channel);
        }
        boolean isNew = !subscriptions.containsKey(channel);
        subscriptions.computeIfAbsent(channel, c -> new CopyOnWriteArrayList<>()).add(listener);
        if (isNew && socket != null) {
            join(socket, channel);
        }
    }

    /**
     * Receives a channel's messages as records, such as {@link StreamChannel#PRICE} for one ticker.
     * Messages missing required fields are counted in {@link #unreadableRecords()} and skipped.
     *
     * @param ticker one ticker, or null for the whole channel
     */
    public <T> void subscribe(StreamChannel<T> channel, String ticker, Consumer<T> listener) {
        String joined = channel.forTicker(ticker);
        subscribe(joined, message -> {
            if (!joined.equals(message.channel())) {
                // A whole-channel listener also sees one-ticker frames, which may repeat what the
                // whole channel already sent under its own name.
                return;
            }
            T value = channel.read(message);
            if (value == null) {
                countUnreadableRecord(message.channel());
            } else {
                listener.accept(value);
            }
        });
    }

    /** Called after a reconnect with the window in which messages may have been missed. */
    public void onGap(Consumer<Gap> listener) {
        gapListeners.add(listener);
    }

    @Override
    public synchronized void start() {
        if (running) {
            return;
        }
        running = true;
        connect();
    }

    @Override
    public synchronized void stop() {
        running = false;
        generation++;
        if (socket != null) {
            UwSocket closing = socket;
            socket = null;
            try {
                closing.close();
            } catch (RuntimeException e) {
                log.debug("Error while closing the Unusual Whales stream", e);
            }
        }
        health.streamStopped();
    }

    @Override
    public synchronized boolean isRunning() {
        return running;
    }

    @Override
    public boolean isAutoStartup() {
        return properties.stream().enabled();
    }

    public synchronized boolean isConnected() {
        return socket != null;
    }

    public synchronized long malformedMessages() {
        return malformedMessages;
    }

    public synchronized long duplicateMessages() {
        return duplicateMessages;
    }

    /** Messages a typed subscription received but could not turn into a record. */
    public synchronized long unreadableRecords() {
        return unreadableRecords;
    }

    private void connect() {
        int myGeneration = ++generation;
        partial = new StringBuilder();
        URI uri = URI.create(properties.socketUrl() + "?token="
                + URLEncoder.encode(properties.token(), StandardCharsets.UTF_8));
        UwSocket.Listener listener = new UwSocket.Listener() {
            @Override
            public void onText(CharSequence text, boolean last) {
                received(myGeneration, text, last);
            }

            @Override
            public void onClosed(int code, String reason) {
                lost(myGeneration, "Stream closed with code " + code);
            }

            @Override
            public void onError(Throwable error) {
                lost(myGeneration, "Stream error: " + error.getClass().getSimpleName());
            }
        };
        log.info("Connecting to the Unusual Whales stream ({} channels)", subscriptions.size());
        connector.connect(uri, Map.of("User-Agent", properties.userAgent()), listener)
                .whenComplete((opened, error) -> {
                    if (error != null) {
                        lost(myGeneration, "Could not connect: " + rootCause(error).getClass().getSimpleName());
                    } else {
                        opened(myGeneration, opened);
                    }
                });
    }

    private synchronized void opened(int myGeneration, UwSocket opened) {
        if (myGeneration != generation || !running) {
            opened.close();
            return;
        }
        socket = opened;
        reconnectAttempt = 0;
        health.streamConnected();
        subscriptions.keySet().forEach(channel -> join(opened, channel));
        if (disconnectedAt != null) {
            Instant from = disconnectedAt;
            Instant to = clock.instant();
            disconnectedAt = null;
            List<String> channels = new ArrayList<>(subscriptions.keySet());
            for (String channel : channels) {
                Gap gap = new Gap(channel, from, to);
                gapListeners.forEach(l -> safely(() -> l.accept(gap)));
            }
        }
        log.info("Unusual Whales stream connected");
    }

    private synchronized void lost(int myGeneration, String reason) {
        if (myGeneration != generation || !running) {
            return;
        }
        generation++;
        socket = null;
        if (disconnectedAt == null) {
            disconnectedAt = clock.instant();
        }
        health.streamDisconnected(reason);
        Duration delay = properties.stream().initialReconnectDelay().multipliedBy(1L << Math.min(reconnectAttempt, 20));
        if (delay.compareTo(properties.stream().maxReconnectDelay()) > 0) {
            delay = properties.stream().maxReconnectDelay();
        }
        reconnectAttempt++;
        log.warn("Unusual Whales stream lost ({}); reconnecting in {}", reason, delay);
        scheduler.schedule(this::reconnect, delay);
    }

    private synchronized void reconnect() {
        if (running && socket == null) {
            connect();
        }
    }

    private void join(UwSocket target, String channel) {
        target.send("{\"channel\":\"" + channel + "\",\"msg_type\":\"join\"}");
    }

    private void received(int myGeneration, CharSequence text, boolean last) {
        String message;
        synchronized (this) {
            if (myGeneration != generation) {
                return;
            }
            partial.append(text);
            if (!last) {
                return;
            }
            message = partial.toString();
            partial = new StringBuilder();
        }
        handle(message);
    }

    private void handle(String message) {
        JsonNode frame;
        try {
            frame = json.readTree(message);
        } catch (Exception e) {
            countMalformed();
            return;
        }
        if (frame == null || !frame.isArray() || frame.size() != 2 || !frame.get(0).isTextual()) {
            countMalformed();
            return;
        }
        String channel = frame.get(0).asText();
        JsonNode payload = frame.get(1);
        if (payload.isObject() && payload.has("status") && payload.has("response")) {
            String status = payload.get("status").asText();
            if ("ok".equals(status)) {
                log.info("Joined Unusual Whales channel {}", channel);
            } else {
                log.warn("Unusual Whales refused channel {} with status {}", channel, status);
            }
            return;
        }
        Instant eventTime = eventTime(payload);
        String id = dedupeKey(channel, payload, message, eventTime);
        List<Consumer<Message>> listeners;
        synchronized (this) {
            if (id != null) {
                if (recentIds.containsKey(id)) {
                    duplicateMessages++;
                    return;
                }
                recentIds.put(id, Boolean.TRUE);
            }
            listeners = listenersFor(channel);
        }
        Instant now = clock.instant();
        Message delivered = new Message(channel, payload,
                new DataProvenance(UnusualWhalesClient.PROVIDER, "socket:" + channel, eventTime, now));
        for (Consumer<Message> listener : listeners) {
            safely(() -> listener.accept(delivered));
        }
    }

    private List<Consumer<Message>> listenersFor(String channel) {
        List<Consumer<Message>> out = new ArrayList<>();
        subscriptions.forEach((subscribed, listeners) -> {
            if (subscribed.equals(channel) || channel.startsWith(subscribed + ":")) {
                out.addAll(listeners);
            }
        });
        return out;
    }

    /**
     * The provider's id where the message has one. Otherwise the whole frame, but only when it
     * carries its own time: a frame without one, such as interpolated IV, can legitimately repeat
     * an earlier value, so it is never dropped as a duplicate.
     */
    private static String dedupeKey(String channel, JsonNode payload, String message, Instant eventTime) {
        if (payload.hasNonNull("id")) {
            return channel + "|" + payload.get("id").asText();
        }
        return eventTime == null ? null : channel + "#" + message.hashCode() + ":" + message.length();
    }

    private static Instant eventTime(JsonNode payload) {
        for (String field : List.of("executed_at", "timestamp", "time", "tape_time", "created_at", "end_time")) {
            Instant at = UwJson.instant(payload, field);
            if (at != null) {
                return at;
            }
        }
        return null;
    }

    private synchronized void countUnreadableRecord(String channel) {
        unreadableRecords++;
        if (unreadableRecords == 1 || unreadableRecords % 1000 == 0) {
            log.warn("Skipped {} Unusual Whales stream messages missing required fields, latest on {}",
                    unreadableRecords, channel);
        }
    }

    private synchronized void countMalformed() {
        malformedMessages++;
        if (malformedMessages == 1 || malformedMessages % 1000 == 0) {
            log.warn("Ignored {} unreadable Unusual Whales stream messages", malformedMessages);
        }
    }

    private static void safely(Runnable action) {
        try {
            action.run();
        } catch (RuntimeException e) {
            log.error("An Unusual Whales stream listener failed", e);
        }
    }

    private static Throwable rootCause(Throwable error) {
        Throwable cause = error;
        while (cause.getCause() != null && cause.getCause() != cause) {
            cause = cause.getCause();
        }
        return cause;
    }

    /** One message from a channel. */
    public record Message(String channel, JsonNode payload, DataProvenance provenance) {
    }

    /** A window in which a channel was disconnected and messages may have been missed. */
    public record Gap(String channel, Instant from, Instant to) {
    }

    /** Runs a task after a delay. */
    @FunctionalInterface
    public interface Scheduler {
        void schedule(Runnable task, Duration delay);
    }
}
