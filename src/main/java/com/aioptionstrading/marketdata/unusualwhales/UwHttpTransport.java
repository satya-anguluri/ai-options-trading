package com.aioptionstrading.marketdata.unusualwhales;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.List;
import java.util.Map;

/** Sends one GET request. Swapped for a fake in tests so no test touches the network. */
@FunctionalInterface
public interface UwHttpTransport {

    Response get(URI uri, Map<String, String> headers, Duration timeout) throws IOException, InterruptedException;

    /** The parts of an HTTP response the client needs. */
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

    /** The JDK HTTP client. */
    static UwHttpTransport jdk(Duration connectTimeout) {
        HttpClient http = HttpClient.newBuilder()
                .connectTimeout(connectTimeout)
                .followRedirects(HttpClient.Redirect.NEVER)
                .build();
        return (uri, headers, timeout) -> {
            HttpRequest.Builder request = HttpRequest.newBuilder(uri).timeout(timeout).GET();
            headers.forEach(request::header);
            HttpResponse<String> response = http.send(request.build(), HttpResponse.BodyHandlers.ofString());
            return new Response(response.statusCode(), response.headers().map(), response.body());
        };
    }
}
