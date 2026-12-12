package com.aioptionstrading.research.optionomega.oauth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.aioptionstrading.research.optionomega.McpException;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.net.URI;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.util.Base64;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.Test;

class OptionOmegaOAuthTest {

    static final URI REDIRECT = URI.create("https://trading.example.test/api/v1/option-omega/callback");

    final FakeOAuthServer server = new FakeOAuthServer();
    final MemoryStore store = new MemoryStore();
    final MovingClock clock = new MovingClock();
    final TokenCipher cipher = TokenCipher.fromBase64(key());
    final ObjectMapper json = new ObjectMapper();
    OptionOmegaOAuth oauth = build(null);

    OptionOmegaOAuth build(String clientId) {
        return new OptionOmegaOAuth(URI.create(FakeOAuthServer.MCP), REDIRECT, clientId, null, cipher,
                new OAuthDiscovery(server, json), server, store, json, clock);
    }

    static String key() {
        byte[] k = new byte[32];
        new SecureRandom().nextBytes(k);
        return Base64.getEncoder().encodeToString(k);
    }

    static Map<String, String> query(URI uri) {
        Map<String, String> out = new LinkedHashMap<>();
        for (String pair : uri.getRawQuery().split("&")) {
            String[] kv = pair.split("=", 2);
            out.put(URLDecoder.decode(kv[0], StandardCharsets.UTF_8), URLDecoder.decode(kv[1], StandardCharsets.UTF_8));
        }
        return out;
    }

    /** Starts a sign-in, approves it as the browser would, and completes it. */
    Map<String, String> signIn() {
        OptionOmegaOAuth.Started started = oauth.start("admin");
        Map<String, String> q = query(started.authorizationUrl());
        oauth.complete(q.get("state"), server.approve(started.authorizationUrl()), null);
        return q;
    }

    @Test
    void startAsksForCodeWithPkceStateAndTheMcpResource() {
        OptionOmegaOAuth.Started started = oauth.start("admin");

        assertThat(started.authorizationUrl().toString()).startsWith(FakeOAuthServer.ISSUER + "/authorize?");
        Map<String, String> q = query(started.authorizationUrl());
        assertThat(q).containsEntry("response_type", "code").containsEntry("client_id", "client-1")
                .containsEntry("redirect_uri", REDIRECT.toString()).containsEntry("code_challenge_method", "S256")
                .containsEntry("resource", FakeOAuthServer.MCP);
        assertThat(q.get("state")).hasSizeGreaterThanOrEqualTo(43);
        assertThat(q.get("code_challenge")).hasSize(43);
        assertThat(started.expiresAt()).isEqualTo(clock.instant().plus(Duration.ofMinutes(10)));
        assertThat(server.registrations).singleElement().satisfies(r -> {
            assertThat(r.path("redirect_uris").get(0).asText()).isEqualTo(REDIRECT.toString());
            assertThat(r.path("token_endpoint_auth_method").asText()).isEqualTo("none");
        });

        oauth.start("admin");
        assertThat(server.registrations).as("the registered client is reused").hasSize(1);
    }

    @Test
    void completingTradesTheCodeWithItsVerifierAndStoresOnlyEncryptedTokens() {
        signIn();

        assertThat(server.tokenForms).singleElement().satisfies(f -> assertThat(f)
                .containsEntry("grant_type", "authorization_code").containsEntry("code", "code-0")
                .containsEntry("redirect_uri", REDIRECT.toString()).containsEntry("resource", FakeOAuthServer.MCP)
                .containsEntry("client_id", "client-1").containsKey("code_verifier"));
        OAuthSignIn stored = store.load(OptionOmegaOAuth.PROVIDER).orElseThrow();
        assertThat(stored.getRefreshTokenEnc()).startsWith("v1:").doesNotContain("refresh-1");
        assertThat(cipher.decrypt(stored.getRefreshTokenEnc())).isEqualTo("refresh-1");
        assertThat(stored.getSignedInBy()).isEqualTo("admin");
        assertThat(oauth.accessToken()).isEqualTo("access-1");
        assertThat(server.tokenForms).as("the fresh access token is used, not refreshed").hasSize(1);
        assertThat(oauth.status().signedIn()).isTrue();
        assertThat(oauth.status().signedInBy()).isEqualTo("admin");
    }

    @Test
    void aCodeIsRefusedWithAnyOtherVerifier() {
        OptionOmegaOAuth.Started first = oauth.start("admin");
        OptionOmegaOAuth.Started second = oauth.start("admin");
        String codeForFirst = server.approve(first.authorizationUrl());

        assertThatThrownBy(() -> oauth.complete(query(second.authorizationUrl()).get("state"), codeForFirst, null))
                .isInstanceOf(OAuthException.class).hasMessageContaining("invalid_grant");
        assertThat(store.map).isEmpty();
    }

    @Test
    void aConfiguredClientIdIsUsedWithoutRegistering() {
        oauth = build("issued-client");
        signIn();

        assertThat(server.registrations).isEmpty();
        assertThat(server.tokenForms.get(0)).containsEntry("client_id", "issued-client");
    }

    @Test
    void aSignInCompletesOnceAndOnlyBeforeItExpires() {
        OptionOmegaOAuth.Started started = oauth.start("admin");
        String state = query(started.authorizationUrl()).get("state");

        assertThatThrownBy(() -> oauth.complete("made-up", "c", null)).isInstanceOf(OAuthException.class)
                .hasMessageContaining("unknown or has expired");
        assertThatThrownBy(() -> oauth.complete(state, null, "access_denied")).isInstanceOf(OAuthException.class)
                .hasMessageContaining("did not approve");
        assertThatThrownBy(() -> oauth.complete(state, "c", null)).as("the state was used up")
                .isInstanceOf(OAuthException.class).hasMessageContaining("unknown or has expired");

        String late = query(oauth.start("admin").authorizationUrl()).get("state");
        clock.advance(Duration.ofMinutes(11));
        assertThatThrownBy(() -> oauth.complete(late, "c", null)).isInstanceOf(OAuthException.class)
                .hasMessageContaining("unknown or has expired");
        assertThat(store.map).isEmpty();
    }

    @Test
    void theAccessTokenIsRefreshedBeforeItRunsOutAndARotatedRefreshTokenIsKept() {
        signedInWith("refresh-1");

        assertThat(oauth.accessToken()).isEqualTo("access-1");
        assertThat(server.tokenForms.get(0)).containsEntry("grant_type", "refresh_token")
                .containsEntry("refresh_token", "refresh-1").containsEntry("resource", FakeOAuthServer.MCP);
        assertThat(oauth.accessToken()).as("cached until near expiry").isEqualTo("access-1");

        clock.advance(Duration.ofMinutes(59).plusSeconds(1));
        assertThat(oauth.accessToken()).isEqualTo("access-2");
        assertThat(server.tokenForms.get(1)).containsEntry("refresh_token", "refresh-1");
        assertThat(cipher.decrypt(store.load(OptionOmegaOAuth.PROVIDER).orElseThrow().getRefreshTokenEnc()))
                .isEqualTo("refresh-2");
    }

    @Test
    void aRejectedTokenIsDroppedSoTheNextCallRefreshes() {
        signedInWith("refresh-1");
        String first = oauth.accessToken();

        assertThat(oauth.rejected(first)).isTrue();
        assertThat(oauth.accessToken()).isEqualTo("access-2");
        assertThat(oauth.rejected(first)).as("already replaced").isTrue();
        assertThat(oauth.accessToken()).isEqualTo("access-2");
    }

    @Test
    void anExpiredSignInAsksForANewOneAndIsNotRetried() {
        signedInWith("refresh-1");
        server.refreshError = "invalid_grant";

        assertThatThrownBy(oauth::accessToken).isInstanceOf(McpException.class)
                .hasMessageContaining("sign in again").hasMessageNotContaining("secret-ish");
        assertThat(store.load(OptionOmegaOAuth.PROVIDER).orElseThrow().getRefreshTokenEnc()).isNull();
        assertThatThrownBy(oauth::accessToken).hasMessageContaining("sign in again");
        assertThat(server.tokenForms).as("no second refresh with a dead token").hasSize(1);
        assertThat(oauth.rejected("anything")).isFalse();
    }

    @Test
    void withoutASignInCallsSayHowToSignIn() {
        assertThatThrownBy(oauth::accessToken).isInstanceOf(McpException.class)
                .hasMessageContaining("not signed in").hasMessageContaining("/api/v1/admin/option-omega/sign-in");
        assertThat(oauth.status().signedIn()).isFalse();
    }

    @Test
    void signingOutForgetsTheStoredAndCachedTokens() {
        signedInWith("refresh-1");
        oauth.accessToken();

        oauth.signOut();

        assertThat(store.map).isEmpty();
        assertThatThrownBy(oauth::accessToken).hasMessageContaining("not signed in");
    }

    @Test
    void discoveryRefusesMetadataForAnotherResourceAnotherIssuerOrWithoutS256() {
        server.gets.put("https://mcp.example.test/.well-known/oauth-protected-resource/mcp", FakeOAuthServer.ok(
                "{\"resource\":\"https://elsewhere.test/mcp\",\"authorization_servers\":[\"" + FakeOAuthServer.ISSUER + "\"]}"));
        assertThatThrownBy(() -> oauth.start("admin")).isInstanceOf(OAuthException.class)
                .hasMessageContaining("different address");

        FakeOAuthServer other = new FakeOAuthServer();
        other.gets.put(FakeOAuthServer.ISSUER + "/.well-known/oauth-authorization-server", FakeOAuthServer.ok(
                "{\"issuer\":\"https://evil.test\",\"authorization_endpoint\":\"https://evil.test/a\","
                        + "\"token_endpoint\":\"https://evil.test/t\",\"code_challenge_methods_supported\":[\"S256\"]}"));
        assertThatThrownBy(() -> new OAuthDiscovery(other, json).discover(URI.create(FakeOAuthServer.MCP)))
                .hasMessageContaining("different issuer");

        FakeOAuthServer plain = new FakeOAuthServer();
        plain.gets.put(FakeOAuthServer.ISSUER + "/.well-known/oauth-authorization-server", FakeOAuthServer.ok(
                "{\"issuer\":\"" + FakeOAuthServer.ISSUER + "\",\"authorization_endpoint\":\"" + FakeOAuthServer.ISSUER
                        + "/a\",\"token_endpoint\":\"http://auth.example.test/t\",\"code_challenge_methods_supported\":[\"S256\"]}"));
        assertThatThrownBy(() -> new OAuthDiscovery(plain, json).discover(URI.create(FakeOAuthServer.MCP)))
                .hasMessageContaining("https");

        FakeOAuthServer noPkce = new FakeOAuthServer();
        noPkce.gets.put(FakeOAuthServer.ISSUER + "/.well-known/oauth-authorization-server", FakeOAuthServer.ok(
                "{\"issuer\":\"" + FakeOAuthServer.ISSUER + "\",\"authorization_endpoint\":\"" + FakeOAuthServer.ISSUER
                        + "/a\",\"token_endpoint\":\"" + FakeOAuthServer.ISSUER + "/t\"}"));
        assertThatThrownBy(() -> new OAuthDiscovery(noPkce, json).discover(URI.create(FakeOAuthServer.MCP)))
                .hasMessageContaining("S256");
    }

    @Test
    void discoveryFallsBackToTheRootResourceMetadata() {
        server.gets.put("https://mcp.example.test/.well-known/oauth-protected-resource",
                server.gets.remove("https://mcp.example.test/.well-known/oauth-protected-resource/mcp"));

        AuthorizationServer found = new OAuthDiscovery(server, json).discover(URI.create(FakeOAuthServer.MCP));

        assertThat(found.issuer()).isEqualTo(FakeOAuthServer.ISSUER);
        assertThat(found.tokenEndpoint()).isEqualTo(URI.create(FakeOAuthServer.ISSUER + "/token"));
        assertThat(found.scopes()).containsExactly("mcp");
    }

    @Test
    void theCallbackMustBeHttpsOrLocalAndAKeyIsRequired() {
        assertThatThrownBy(() -> OptionOmegaOAuth.checkRedirect(URI.create("http://trading.example.test/cb")))
                .hasMessageContaining("https");
        assertThat(OptionOmegaOAuth.checkRedirect(URI.create("http://localhost:8080/cb"))).isNotNull();
        assertThatThrownBy(() -> new OptionOmegaOAuth(URI.create(FakeOAuthServer.MCP), REDIRECT, null, null, null,
                new OAuthDiscovery(server, json), server, store, json, clock))
                .hasMessageContaining("OPTION_OMEGA_TOKEN_KEY");
        assertThatThrownBy(() -> TokenCipher.fromBase64("c2hvcnQ=")).hasMessageContaining("32 bytes");
    }

    @Test
    void aStoredSignInCannotBeReadWithAnotherKey() {
        String sealed = cipher.encrypt("refresh-1");
        assertThatThrownBy(() -> TokenCipher.fromBase64(key()).decrypt(sealed)).isInstanceOf(OAuthException.class)
                .hasMessageContaining("sign in again");
    }

    /** Stores a sign-in as if one had completed earlier, e.g. before a restart. */
    void signedInWith(String refresh) {
        server.currentRefresh = refresh;
        server.issued = 0;
        store.save(new OAuthSignIn(OptionOmegaOAuth.PROVIDER, FakeOAuthServer.ISSUER, "client-1", null,
                cipher.encrypt(refresh), null, "admin", clock.instant()));
    }

    static final class MemoryStore implements SignInStore {
        final Map<String, OAuthSignIn> map = new HashMap<>();

        @Override
        public Optional<OAuthSignIn> load(String provider) {
            return Optional.ofNullable(map.get(provider));
        }

        @Override
        public void save(OAuthSignIn signIn) {
            map.put(signIn.getProvider(), signIn);
        }

        @Override
        public void delete(String provider) {
            map.remove(provider);
        }
    }

    static final class MovingClock extends Clock {
        Instant now = Instant.parse("2026-12-11T15:00:00Z");

        void advance(Duration d) {
            now = now.plus(d);
        }

        @Override
        public ZoneId getZone() {
            return ZoneId.of("UTC");
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return now;
        }
    }
}
