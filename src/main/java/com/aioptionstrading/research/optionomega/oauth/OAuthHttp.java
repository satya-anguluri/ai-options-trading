package com.aioptionstrading.research.optionomega.oauth;

import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * The few HTTP calls a sign-in needs: read metadata, register the app and trade codes for tokens.
 * Redirects are never followed and every address must be https. Swapped for a fake in tests, so no
 * test touches the network.
 */
public interface OAuthHttp {

    record Response(int status, String body) {
        public Response {
            body = body == null ? "" : body;
        }
    }

    Response get(URI uri) throws IOException, InterruptedException;

    /** Posts a form. {@code headers} may carry an Authorization header for a client secret. */
    Response postForm(URI uri, Map<String, String> form, Map<String, String> headers)
            throws IOException, InterruptedException;

    Response postJson(URI uri, String json) throws IOException, InterruptedException;

    static String encode(Map<String, String> form) {
        return form.entrySet().stream()
                .map(e -> URLEncoder.encode(e.getKey(), StandardCharsets.UTF_8) + "="
                        + URLEncoder.encode(e.getValue(), StandardCharsets.UTF_8))
                .collect(Collectors.joining("&"));
    }

    static OAuthHttp jdk(Duration timeout) {
        HttpClient http = HttpClient.newBuilder().connectTimeout(timeout)
                .followRedirects(HttpClient.Redirect.NEVER).build();
        return new OAuthHttp() {
            @Override
            public Response get(URI uri) throws IOException, InterruptedException {
                return send(HttpRequest.newBuilder(https(uri)).timeout(timeout)
                        .header("Accept", "application/json").GET());
            }

            @Override
            public Response postForm(URI uri, Map<String, String> form, Map<String, String> headers)
                    throws IOException, InterruptedException {
                HttpRequest.Builder b = HttpRequest.newBuilder(https(uri)).timeout(timeout)
                        .header("Content-Type", "application/x-www-form-urlencoded")
                        .header("Accept", "application/json")
                        .POST(HttpRequest.BodyPublishers.ofString(encode(form)));
                headers.forEach(b::header);
                return send(b);
            }

            @Override
            public Response postJson(URI uri, String json) throws IOException, InterruptedException {
                return send(HttpRequest.newBuilder(https(uri)).timeout(timeout)
                        .header("Content-Type", "application/json").header("Accept", "application/json")
                        .POST(HttpRequest.BodyPublishers.ofString(json)));
            }

            private Response send(HttpRequest.Builder request) throws IOException, InterruptedException {
                HttpResponse<String> r = http.send(request.build(), HttpResponse.BodyHandlers.ofString());
                return new Response(r.statusCode(), r.body());
            }
        };
    }

    /** Refuses any address that is not https, so no secret or code travels in plain text. */
    static URI https(URI uri) {
        if (uri == null || !"https".equalsIgnoreCase(uri.getScheme()) || uri.getHost() == null) {
            throw new IllegalArgumentException("Sign-in addresses must be https");
        }
        return uri;
    }
}
