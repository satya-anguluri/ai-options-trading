package com.aioptionstrading.marketdata.unusualwhales;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.WebSocket;
import java.time.Duration;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;

/** A text websocket, kept behind an interface so stream tests run without a network. */
public interface UwSocket {

    void send(String text);

    void close();

    /** Receives what the socket delivers. Text may arrive in parts; {@code last} marks the end of a message. */
    interface Listener {
        void onText(CharSequence text, boolean last);

        void onClosed(int code, String reason);

        void onError(Throwable error);
    }

    /** Opens sockets. */
    @FunctionalInterface
    interface Connector {
        CompletableFuture<UwSocket> connect(URI uri, Map<String, String> headers, Listener listener);
    }

    /** The JDK websocket client. */
    static Connector jdk(Duration connectTimeout) {
        HttpClient http = HttpClient.newBuilder().connectTimeout(connectTimeout).build();
        return (uri, headers, listener) -> {
            WebSocket.Builder builder = http.newWebSocketBuilder().connectTimeout(connectTimeout);
            headers.forEach(builder::header);
            return builder.buildAsync(uri, new WebSocket.Listener() {
                @Override
                public CompletionStage<?> onText(WebSocket ws, CharSequence data, boolean last) {
                    listener.onText(data, last);
                    ws.request(1);
                    return null;
                }

                @Override
                public CompletionStage<?> onClose(WebSocket ws, int statusCode, String reason) {
                    listener.onClosed(statusCode, reason);
                    return null;
                }

                @Override
                public void onError(WebSocket ws, Throwable error) {
                    listener.onError(error);
                }
            }).thenApply(ws -> new UwSocket() {
                @Override
                public void send(String text) {
                    ws.sendText(text, true);
                }

                @Override
                public void close() {
                    ws.sendClose(WebSocket.NORMAL_CLOSURE, "closing");
                }
            });
        };
    }
}
