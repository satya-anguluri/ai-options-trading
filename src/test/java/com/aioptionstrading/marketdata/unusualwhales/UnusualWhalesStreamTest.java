package com.aioptionstrading.marketdata.unusualwhales;

import static com.aioptionstrading.marketdata.unusualwhales.UwTestSupport.TOKEN;
import static com.aioptionstrading.marketdata.unusualwhales.UwTestSupport.fixture;
import static com.aioptionstrading.marketdata.unusualwhales.UwTestSupport.properties;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.aioptionstrading.marketdata.ProviderHealth;
import com.aioptionstrading.marketdata.ProviderStatus;
import java.io.IOException;
import java.net.URI;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class UnusualWhalesStreamTest {

    private Instant now = Instant.parse("2024-09-18T14:00:00Z");
    private final Clock clock = new Clock() {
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
    };

    private final List<FakeSocket> sockets = new ArrayList<>();
    private final List<URI> connectedTo = new ArrayList<>();
    private final List<Duration> scheduledDelays = new ArrayList<>();
    private final List<Runnable> scheduled = new ArrayList<>();
    private boolean failNextConnect;
    private ProviderHealth health;
    private UnusualWhalesStream stream;
    private final List<UnusualWhalesStream.Message> received = new ArrayList<>();
    private final List<UnusualWhalesStream.Gap> gaps = new ArrayList<>();

    @BeforeEach
    void setUp() {
        health = new ProviderHealth(UnusualWhalesClient.PROVIDER, true, clock);
        UwSocket.Connector connector = (uri, headers, listener) -> {
            connectedTo.add(uri);
            if (failNextConnect) {
                failNextConnect = false;
                return CompletableFuture.failedFuture(new IOException("refused"));
            }
            FakeSocket socket = new FakeSocket(listener, headers);
            sockets.add(socket);
            return CompletableFuture.completedFuture(socket);
        };
        stream = new UnusualWhalesStream(properties(null), connector, health, UwTestSupport.JSON, clock,
                (task, delay) -> {
                    scheduledDelays.add(delay);
                    scheduled.add(task);
                });
        stream.subscribe("flow-alerts", received::add);
        stream.onGap(gaps::add);
    }

    @Test
    void joinsSubscribedChannelsAndDeliversMessages() {
        stream.start();

        FakeSocket socket = sockets.get(0);
        assertThat(socket.sent).containsExactly("{\"channel\":\"flow-alerts\",\"msg_type\":\"join\"}");
        assertThat(socket.headers).containsEntry("User-Agent", "ai-options-trading/test");
        assertThat(connectedTo.get(0).getQuery()).isEqualTo("token=" + TOKEN);
        assertThat(health.status()).isEqualTo(ProviderStatus.UP);

        socket.receive("[\"flow-alerts\",{\"response\":{},\"status\":\"ok\"}]");
        socket.receive(fixture("socket-flow-alert.json"));

        assertThat(received).singleElement().satisfies(m -> {
            assertThat(m.channel()).isEqualTo("flow-alerts");
            assertThat(m.payload().get("ticker").asText()).isEqualTo("DIA");
            assertThat(m.provenance().endpoint()).isEqualTo("socket:flow-alerts");
            assertThat(m.provenance().asOf()).isEqualTo(Instant.ofEpochMilli(1726670212748L));
        });
    }

    @Test
    void laterSubscriptionsJoinImmediately() {
        stream.start();
        List<String> spy = new ArrayList<>();

        stream.subscribe("option_trades:SPY", m -> spy.add(m.channel()));
        sockets.get(0).receive("[\"option_trades:SPY\",{\"id\":\"t1\",\"price\":1}]");

        assertThat(sockets.get(0).sent).contains("{\"channel\":\"option_trades:SPY\",\"msg_type\":\"join\"}");
        assertThat(spy).containsExactly("option_trades:SPY");
        assertThat(received).isEmpty();
    }

    @Test
    void typedSubscriptionsDeliverRecordsAndCountWhatCannotBeRead() {
        stream.start();
        List<com.aioptionstrading.marketdata.UnderlyingQuote> prices = new ArrayList<>();

        stream.subscribe(StreamChannel.PRICE, "spy", prices::add);
        sockets.get(0).receive(fixture("socket-price.json"));
        sockets.get(0).receive("[\"price:SPY\",{\"ticker\":\"SPY\",\"time\":1726670327999}]");

        assertThat(sockets.get(0).sent).contains("{\"channel\":\"price:SPY\",\"msg_type\":\"join\"}");
        assertThat(prices).singleElement().satisfies(q -> {
            assertThat(q.last()).isEqualByComparingTo("562.82");
            assertThat(q.provenance().asOf()).isEqualTo(Instant.ofEpochMilli(1726670327692L));
            assertThat(q.provenance().receivedAt()).isEqualTo(now);
        });
        assertThat(stream.unreadableRecords()).isEqualTo(1);
        assertThat(received).isEmpty();
    }

    @Test
    void dropsRepeatedMessages() {
        stream.start();
        String alert = fixture("socket-flow-alert.json");

        sockets.get(0).receive(alert);
        sockets.get(0).receive(alert);
        sockets.get(0).receive("[\"flow-alerts\",{\"ticker\":\"NOID\",\"executed_at\":1726670212748}]");
        sockets.get(0).receive("[\"flow-alerts\",{\"ticker\":\"NOID\",\"executed_at\":1726670212748}]");

        assertThat(received).hasSize(2);
        assertThat(stream.duplicateMessages()).isEqualTo(2);
    }

    @Test
    void untimedValuesThatReturnToAnEarlierValueAreStillDelivered() {
        stream.start();
        List<com.aioptionstrading.marketdata.ImpliedVolatilityPoint> iv = new ArrayList<>();
        stream.subscribe(StreamChannel.INTERPOLATED_IV, "AAPL", iv::add);
        String a = "[\"interpolated_iv:AAPL\",{\"ticker\":\"AAPL\",\"date\":\"2024-09-18\",\"days\":30,"
                + "\"volatility\":0.299,\"implied_move_perc\":0.058}]";
        String b = a.replace("0.299", "0.301");

        sockets.get(0).receive(a);
        now = now.plusSeconds(5);
        sockets.get(0).receive(b);
        now = now.plusSeconds(5);
        sockets.get(0).receive(a);

        assertThat(iv).extracting(p -> p.impliedVolatility().toPlainString()).containsExactly("0.299", "0.301", "0.299");
        assertThat(iv).extracting(p -> p.provenance().asOf()).doesNotHaveDuplicates();
        assertThat(stream.duplicateMessages()).isZero();
    }

    @Test
    void aTypedListenerOnTheWholeChannelIgnoresOneTickerFrames() {
        stream.start();
        List<com.aioptionstrading.marketdata.OptionTrade> all = new ArrayList<>();
        List<com.aioptionstrading.marketdata.OptionTrade> tsla = new ArrayList<>();
        stream.subscribe(StreamChannel.OPTION_TRADES, null, all::add);
        stream.subscribe(StreamChannel.OPTION_TRADES, "TSLA", tsla::add);
        String perTicker = fixture("socket-option-trade.json");
        String whole = perTicker.replace("[\"option_trades:TSLA\"", "[\"option_trades\"");

        sockets.get(0).receive(whole);
        sockets.get(0).receive(perTicker);

        assertThat(all).hasSize(1);
        assertThat(tsla).hasSize(1);
        assertThat(stream.unreadableRecords()).isZero();
    }

    @Test
    void assemblesMessagesThatArriveInParts() {
        stream.start();
        String alert = fixture("socket-flow-alert.json");

        sockets.get(0).listener.onText(alert.substring(0, 40), false);
        sockets.get(0).listener.onText(alert.substring(40), true);

        assertThat(received).hasSize(1);
    }

    @Test
    void ignoresUnreadableMessagesAndKeepsGoing() {
        stream.start();

        sockets.get(0).receive("not json");
        sockets.get(0).receive("{\"channel\":\"flow-alerts\"}");
        sockets.get(0).receive(fixture("socket-flow-alert.json"));

        assertThat(stream.malformedMessages()).isEqualTo(2);
        assertThat(received).hasSize(1);
    }

    @Test
    void aFailingListenerDoesNotStopOthers() {
        List<String> second = new ArrayList<>();
        stream.subscribe("flow-alerts", m -> {
            throw new IllegalStateException("boom");
        });
        stream.subscribe("flow-alerts", m -> second.add(m.channel()));
        stream.start();

        sockets.get(0).receive(fixture("socket-flow-alert.json"));

        assertThat(received).hasSize(1);
        assertThat(second).hasSize(1);
    }

    @Test
    void reconnectsWithBackoffRejoinsAndReportsTheGap() {
        stream.start();
        Instant lostAt = now;
        sockets.get(0).listener.onClosed(1006, "abnormal");

        assertThat(stream.isConnected()).isFalse();
        assertThat(health.status()).isEqualTo(ProviderStatus.DEGRADED);
        assertThat(health.snapshot().lastFailureReason()).doesNotContain(TOKEN);
        assertThat(scheduledDelays).containsExactly(Duration.ofSeconds(1));

        failNextConnect = true;
        now = now.plusSeconds(1);
        scheduled.get(0).run();
        assertThat(scheduledDelays).containsExactly(Duration.ofSeconds(1), Duration.ofSeconds(2));

        now = now.plusSeconds(2);
        scheduled.get(1).run();

        assertThat(stream.isConnected()).isTrue();
        assertThat(sockets).hasSize(2);
        assertThat(sockets.get(1).sent).containsExactly("{\"channel\":\"flow-alerts\",\"msg_type\":\"join\"}");
        assertThat(health.status()).isEqualTo(ProviderStatus.UP);
        assertThat(gaps).containsExactly(new UnusualWhalesStream.Gap("flow-alerts", lostAt, now));

        sockets.get(1).listener.onError(new IOException("reset"));
        assertThat(scheduledDelays.get(2)).isEqualTo(Duration.ofSeconds(1));
    }

    @Test
    void backoffIsCapped() {
        stream.start();
        for (int i = 0; i < 6; i++) {
            failNextConnect = true;
            if (i == 0) {
                sockets.get(0).listener.onClosed(1006, "abnormal");
            }
            scheduled.get(scheduled.size() - 1).run();
        }
        assertThat(scheduledDelays).containsExactly(Duration.ofSeconds(1), Duration.ofSeconds(2),
                Duration.ofSeconds(4), Duration.ofSeconds(8), Duration.ofSeconds(8), Duration.ofSeconds(8),
                Duration.ofSeconds(8));
    }

    @Test
    void messagesFromAnOldSocketAreIgnored() {
        stream.start();
        FakeSocket old = sockets.get(0);
        old.listener.onClosed(1006, "abnormal");
        scheduled.get(0).run();

        old.receive(fixture("socket-flow-alert.json"));
        old.listener.onClosed(1000, "late");

        assertThat(received).isEmpty();
        assertThat(scheduled).hasSize(1);
        assertThat(stream.isConnected()).isTrue();
    }

    @Test
    void stopClosesAndDoesNotReconnect() {
        stream.start();
        FakeSocket socket = sockets.get(0);

        stream.stop();
        socket.listener.onClosed(1000, "bye");

        assertThat(socket.closed).isTrue();
        assertThat(scheduled).isEmpty();
        assertThat(stream.isRunning()).isFalse();
        assertThat(health.status()).isEqualTo(ProviderStatus.UNKNOWN);
    }

    @Test
    void refusesChannelNamesThatCouldAlterTheJoinMessage() {
        assertThatThrownBy(() -> stream.subscribe("flow-alerts\",\"msg_type\":\"leave", m -> { }))
                .isInstanceOf(IllegalArgumentException.class);
    }

    private static final class FakeSocket implements UwSocket {
        final UwSocket.Listener listener;
        final Map<String, String> headers;
        final List<String> sent = new ArrayList<>();
        boolean closed;

        FakeSocket(UwSocket.Listener listener, Map<String, String> headers) {
            this.listener = listener;
            this.headers = headers;
        }

        void receive(String text) {
            listener.onText(text, true);
        }

        @Override
        public void send(String text) {
            sent.add(text);
        }

        @Override
        public void close() {
            closed = true;
        }
    }
}
