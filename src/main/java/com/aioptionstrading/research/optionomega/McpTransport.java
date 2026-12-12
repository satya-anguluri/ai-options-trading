package com.aioptionstrading.research.optionomega;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.List;
import java.util.Map;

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

    static McpTransport jdk(Duration connectTimeout) {
        HttpClient http = HttpClient.newBuilder()
                .connectTimeout(connectTimeout)
                .followRedirects(HttpClient.Redirect.NEVER)
                .build();
        return (uri, headers, body, timeout) -> {
            HttpRequest.Builder request = HttpRequest.newBuilder(uri).timeout(timeout)
                    .POST(HttpRequest.BodyPublishers.ofString(body));
            headers.forEach(request::header);
            HttpResponse<String> response = http.send(request.build(), HttpResponse.BodyHandlers.ofString());
            return new Response(response.statusCode(), response.headers().map(), response.body());
        };
    }
}
