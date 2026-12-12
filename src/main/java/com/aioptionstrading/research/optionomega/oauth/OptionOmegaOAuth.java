package com.aioptionstrading.research.optionomega.oauth;

import com.aioptionstrading.research.optionomega.AccessTokenSource;
import com.aioptionstrading.research.optionomega.McpException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Signs the app in to Option Omega the way its MCP server expects: in a browser, with the
 * authorization code flow, PKCE (S256) and a resource indicator, as the MCP authorization spec
 * describes. An admin starts a sign-in and opens the address it returns; Option Omega sends the
 * browser back to the callback, and the code is traded for tokens there.
 *
 * <p>The refresh token is stored only encrypted; access tokens stay in memory and are refreshed a
 * minute before they run out, or when the server turns one down. A refresh token that rotates is
 * replaced. When the refresh token stops working, calls fail with a message to sign in again;
 * nothing falls back to another credential.
 *
 * <p>Started sign-ins are held in memory for ten minutes and can be completed once, so a sign-in has
 * to finish on the instance that started it.
 */
public class OptionOmegaOAuth implements AccessTokenSource {

    public static final String PROVIDER = "option-omega";
    static final Duration PENDING_TTL = Duration.ofMinutes(10);
    static final Duration EARLY = Duration.ofSeconds(60);
    static final int MAX_PENDING = 20;
    private static final SecureRandom RANDOM = new SecureRandom();

    private final URI mcpUrl;
    private final URI redirectUri;
    private final String configuredClientId;
    private final String scope;
    private final TokenCipher cipher;
    private final OAuthDiscovery discovery;
    private final OAuthHttp http;
    private final SignInStore store;
    private final ObjectMapper json;
    private final Clock clock;

    private final Map<String, Pending> pending = new LinkedHashMap<>();
    private final Map<String, Client> registered = new LinkedHashMap<>();
    private AuthorizationServer server;
    private String accessToken;
    private Instant accessExpires;

    private record Pending(AuthorizationServer server, Client client, String verifier, String by, Instant expires) {
    }

    private record Client(String id, String secret) {
    }

    /** What an admin opens in a browser to approve the sign-in. */
    public record Started(URI authorizationUrl, Instant expiresAt) {
    }

    /** Who signed in and when. No secret. */
    public record Status(boolean signedIn, String signedInBy, Instant signedInAt, Instant updatedAt) {
    }

    public OptionOmegaOAuth(URI mcpUrl, URI redirectUri, String configuredClientId, String scope, TokenCipher cipher,
            OAuthDiscovery discovery, OAuthHttp http, SignInStore store, ObjectMapper json, Clock clock) {
        this.mcpUrl = OAuthHttp.https(mcpUrl);
        this.redirectUri = checkRedirect(redirectUri);
        this.configuredClientId = blankToNull(configuredClientId);
        this.scope = blankToNull(scope);
        if (cipher == null) {
            throw new IllegalStateException("Option Omega sign-in needs OPTION_OMEGA_TOKEN_KEY to store it encrypted");
        }
        this.cipher = cipher;
        this.discovery = discovery;
        this.http = http;
        this.store = store;
        this.json = json;
        this.clock = clock;
    }

    /** The callback must be https, or plain http only on this machine (RFC 8252 loopback). */
    static URI checkRedirect(URI uri) {
        if (uri == null || uri.getHost() == null) {
            throw new IllegalStateException("Option Omega sign-in needs OPTION_OMEGA_OAUTH_REDIRECT_URI");
        }
        String scheme = uri.getScheme() == null ? "" : uri.getScheme().toLowerCase();
        String host = uri.getHost().toLowerCase();
        boolean loopback = host.equals("localhost") || host.equals("127.0.0.1") || host.equals("[::1]");
        if (!scheme.equals("https") && !(scheme.equals("http") && loopback)) {
            throw new IllegalStateException("OPTION_OMEGA_OAUTH_REDIRECT_URI must be https (or http on localhost)");
        }
        if (uri.getRawFragment() != null) {
            throw new IllegalStateException("OPTION_OMEGA_OAUTH_REDIRECT_URI must not have a fragment");
        }
        return uri;
    }

    public synchronized Started start(String by) {
        Instant now = clock.instant();
        pending.values().removeIf(p -> !p.expires().isAfter(now));
        if (pending.size() >= MAX_PENDING) {
            throw new OAuthException("Too many sign-ins are waiting; finish one or wait ten minutes");
        }
        AuthorizationServer as = discovery.discover(mcpUrl);
        Client client = clientFor(as);
        String state = random();
        String verifier = random();
        Instant expires = now.plus(PENDING_TTL);
        pending.put(state, new Pending(as, client, verifier, by, expires));

        Map<String, String> query = new LinkedHashMap<>();
        query.put("response_type", "code");
        query.put("client_id", client.id());
        query.put("redirect_uri", redirectUri.toString());
        query.put("code_challenge", challenge(verifier));
        query.put("code_challenge_method", "S256");
        query.put("state", state);
        query.put("resource", mcpUrl.toString());
        if (scope != null) {
            query.put("scope", scope);
        }
        String base = as.authorizationEndpoint().toString();
        String url = base + (base.contains("?") ? "&" : "?") + OAuthHttp.encode(query);
        return new Started(URI.create(url), expires);
    }

    /** Finishes a sign-in from the browser's return to the callback. */
    public synchronized void complete(String state, String code, String error) {
        Pending p = state == null ? null : pending.remove(state);
        if (p == null || !p.expires().isAfter(clock.instant())) {
            throw new OAuthException("This sign-in is unknown or has expired; start a new one");
        }
        if (error != null && !error.isBlank()) {
            throw new OAuthException("Option Omega did not approve the sign-in");
        }
        if (code == null || code.isBlank()) {
            throw new OAuthException("Option Omega sent no sign-in code");
        }
        Map<String, String> form = new LinkedHashMap<>();
        form.put("grant_type", "authorization_code");
        form.put("code", code);
        form.put("redirect_uri", redirectUri.toString());
        form.put("code_verifier", p.verifier());
        form.put("resource", mcpUrl.toString());
        JsonNode tokens = tokenRequest(p.server(), p.client(), form);
        String refresh = tokens.path("refresh_token").asText("");
        Instant now = clock.instant();
        store.save(new OAuthSignIn(PROVIDER, p.server().issuer(), p.client().id(), cipher.encrypt(p.client().secret()),
                refresh.isEmpty() ? null : cipher.encrypt(refresh), tokens.path("scope").asText(scope), p.by(), now));
        server = p.server();
        keep(tokens, now);
    }

    public synchronized Status status() {
        return store.load(PROVIDER)
                .map(s -> new Status(true, s.getSignedInBy(), s.getSignedInAt(), s.getUpdatedAt()))
                .orElse(new Status(false, null, null, null));
    }

    public synchronized void signOut() {
        store.delete(PROVIDER);
        accessToken = null;
        accessExpires = null;
    }

    @Override
    public synchronized String accessToken() {
        if (accessToken != null && accessExpires.isAfter(clock.instant().plus(EARLY))) {
            return accessToken;
        }
        return refresh();
    }

    @Override
    public synchronized boolean rejected(String rejected) {
        if (accessToken != null && !accessToken.equals(rejected)) {
            return true; // Already replaced since that request went out.
        }
        accessToken = null;
        accessExpires = null;
        return store.load(PROVIDER).map(s -> s.getRefreshTokenEnc() != null).orElse(false);
    }

    private String refresh() {
        OAuthSignIn signIn = store.load(PROVIDER).orElseThrow(() -> new McpException(
                "Option Omega is not signed in; an admin can sign in from /api/v1/admin/option-omega/sign-in", true));
        if (signIn.getRefreshTokenEnc() == null) {
            throw new McpException("The Option Omega sign-in has expired; an admin needs to sign in again", true);
        }
        try {
            if (server == null) {
                server = discovery.discover(mcpUrl);
            }
            if (!server.issuer().equals(signIn.getIssuer())) {
                throw new McpException("Option Omega now signs in elsewhere; an admin needs to sign in again", true);
            }
            Client client = new Client(signIn.getClientId(), cipher.decrypt(signIn.getClientSecretEnc()));
            Map<String, String> form = new LinkedHashMap<>();
            form.put("grant_type", "refresh_token");
            form.put("refresh_token", cipher.decrypt(signIn.getRefreshTokenEnc()));
            form.put("resource", mcpUrl.toString());
            JsonNode tokens;
            try {
                tokens = tokenRequest(server, client, form);
            } catch (Refused e) {
                if ("invalid_grant".equals(e.error)) {
                    signIn.replaceRefreshToken(null, clock.instant());
                    store.save(signIn);
                    throw new McpException("The Option Omega sign-in has expired; an admin needs to sign in again", true);
                }
                throw new McpException("Option Omega would not refresh the sign-in (" + e.error + ")", true);
            }
            Instant now = clock.instant();
            String rotated = tokens.path("refresh_token").asText("");
            if (!rotated.isEmpty()) {
                signIn.replaceRefreshToken(cipher.encrypt(rotated), now);
                store.save(signIn);
            }
            keep(tokens, now);
            return accessToken;
        } catch (OAuthException e) {
            throw new McpException(e.getMessage(), true);
        }
    }

    private void keep(JsonNode tokens, Instant now) {
        accessToken = tokens.path("access_token").asText();
        long seconds = tokens.path("expires_in").asLong(3600);
        accessExpires = now.plusSeconds(Math.max(seconds, 0));
    }

    /** A token endpoint said no; {@code error} is its OAuth error code, never its free text. */
    static final class Refused extends OAuthException {
        final String error;

        Refused(String error) {
            super("Option Omega refused the sign-in (" + error + ")");
            this.error = error;
        }
    }

    private JsonNode tokenRequest(AuthorizationServer as, Client client, Map<String, String> form) {
        Map<String, String> headers = new LinkedHashMap<>();
        boolean basicOnly = as.tokenEndpointAuthMethods().contains("client_secret_basic")
                && !as.tokenEndpointAuthMethods().contains("client_secret_post");
        if (client.secret() != null && basicOnly) {
            String pair = URLEncoder.encode(client.id(), StandardCharsets.UTF_8) + ":"
                    + URLEncoder.encode(client.secret(), StandardCharsets.UTF_8);
            headers.put("Authorization", "Basic " + Base64.getEncoder().encodeToString(pair.getBytes(StandardCharsets.UTF_8)));
        } else {
            form.put("client_id", client.id());
            if (client.secret() != null) {
                form.put("client_secret", client.secret());
            }
        }
        OAuthHttp.Response r;
        try {
            r = http.postForm(as.tokenEndpoint(), form, headers);
        } catch (IOException e) {
            throw new OAuthException("Could not reach Option Omega's sign-in server", e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new OAuthException("Interrupted during sign-in", e);
        }
        JsonNode body = readOrNull(r.body());
        if (r.status() != 200) {
            String error = body == null ? "" : body.path("error").asText("");
            throw new Refused(error.matches("[a-z_]{1,40}") ? error : "HTTP " + r.status());
        }
        if (body == null || body.path("access_token").asText("").isEmpty()
                || !"bearer".equalsIgnoreCase(body.path("token_type").asText(""))) {
            throw new OAuthException("Option Omega's sign-in server sent no usable token");
        }
        return body;
    }

    private Client clientFor(AuthorizationServer as) {
        if (configuredClientId != null) {
            return new Client(configuredClientId, null);
        }
        String key = as.issuer() + " " + redirectUri;
        Client known = registered.get(key);
        if (known != null) {
            return known;
        }
        if (as.registrationEndpoint() == null) {
            throw new OAuthException("Option Omega does not let apps register themselves; set OPTION_OMEGA_OAUTH_CLIENT_ID");
        }
        ObjectNode request = json.createObjectNode();
        request.put("client_name", "ai-options-trading");
        request.putArray("redirect_uris").add(redirectUri.toString());
        request.putArray("grant_types").add("authorization_code").add("refresh_token");
        request.putArray("response_types").add("code");
        request.put("token_endpoint_auth_method", "none");
        OAuthHttp.Response r;
        try {
            r = http.postJson(as.registrationEndpoint(), request.toString());
        } catch (IOException e) {
            throw new OAuthException("Could not reach Option Omega to register the app", e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new OAuthException("Interrupted during sign-in", e);
        }
        JsonNode body = readOrNull(r.body());
        if ((r.status() != 200 && r.status() != 201) || body == null || body.path("client_id").asText("").isEmpty()) {
            throw new OAuthException("Option Omega would not register the app (HTTP " + r.status() + ")");
        }
        String secret = body.path("client_secret").asText("");
        Client client = new Client(body.path("client_id").asText(), secret.isEmpty() ? null : secret);
        registered.put(key, client);
        return client;
    }

    private JsonNode readOrNull(String text) {
        try {
            return text == null || text.isBlank() ? null : json.readTree(text);
        } catch (IOException e) {
            return null;
        }
    }

    static String random() {
        byte[] b = new byte[32];
        RANDOM.nextBytes(b);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(b);
    }

    static String challenge(String verifier) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(verifier.getBytes(StandardCharsets.US_ASCII));
            return Base64.getUrlEncoder().withoutPadding().encodeToString(digest);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    private static String blankToNull(String s) {
        return s == null || s.isBlank() ? null : s.strip();
    }
}
