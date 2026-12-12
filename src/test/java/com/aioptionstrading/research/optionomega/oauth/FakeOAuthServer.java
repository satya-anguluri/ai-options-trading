package com.aioptionstrading.research.optionomega.oauth;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.net.URI;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** An in-memory MCP authorization setup: resource metadata, issuer metadata, registration and tokens. */
class FakeOAuthServer implements OAuthHttp {

    static final String MCP = "https://mcp.example.test/mcp";
    static final String ISSUER = "https://auth.example.test";

    final ObjectMapper json = new ObjectMapper();
    final Map<String, Response> gets = new HashMap<>();
    final List<URI> fetched = new ArrayList<>();
    final List<Map<String, String>> tokenForms = new ArrayList<>();
    final List<Map<String, String>> tokenHeaders = new ArrayList<>();
    final List<JsonNode> registrations = new ArrayList<>();
    /** Codes the server issued and the PKCE challenge each one was approved for. */
    final Map<String, String> codes = new LinkedHashMap<>();
    int issued;
    boolean rotate = true;
    long expiresIn = 3600;
    String refreshError;
    String currentRefresh;

    FakeOAuthServer() {
        gets.put("https://mcp.example.test/.well-known/oauth-protected-resource/mcp", ok(
                "{\"resource\":\"" + MCP + "\",\"authorization_servers\":[\"" + ISSUER + "\"],\"scopes_supported\":[\"mcp\"]}"));
        gets.put(ISSUER + "/.well-known/oauth-authorization-server", ok("{\"issuer\":\"" + ISSUER + "\","
                + "\"authorization_endpoint\":\"" + ISSUER + "/authorize\",\"token_endpoint\":\"" + ISSUER + "/token\","
                + "\"registration_endpoint\":\"" + ISSUER + "/register\",\"code_challenge_methods_supported\":[\"S256\"],"
                + "\"token_endpoint_auth_methods_supported\":[\"none\",\"client_secret_post\"]}"));
    }

    static Response ok(String body) {
        return new Response(200, body);
    }

    @Override
    public Response get(URI uri) {
        fetched.add(uri);
        return gets.getOrDefault(uri.toString(), new Response(404, ""));
    }

    @Override
    public Response postJson(URI uri, String body) throws IOException {
        registrations.add(json.readTree(body));
        return new Response(201, "{\"client_id\":\"client-1\"}");
    }

    /** Plays the browser: approves the sign-in and returns the code Option Omega would send back. */
    String approve(URI authorizationUrl) {
        String challenge = null;
        for (String pair : authorizationUrl.getRawQuery().split("&")) {
            if (pair.startsWith("code_challenge=")) {
                challenge = java.net.URLDecoder.decode(pair.substring(15), java.nio.charset.StandardCharsets.UTF_8);
            }
        }
        String code = "code-" + codes.size();
        codes.put(code, challenge);
        return code;
    }

    @Override
    public Response postForm(URI uri, Map<String, String> form, Map<String, String> headers) {
        tokenForms.add(Map.copyOf(form));
        tokenHeaders.add(Map.copyOf(headers));
        String grant = form.get("grant_type");
        if ("authorization_code".equals(grant)) {
            String challenge = codes.remove(form.get("code"));
            if (challenge == null || !OptionOmegaOAuth.challenge(form.get("code_verifier")).equals(challenge)) {
                return new Response(400, "{\"error\":\"invalid_grant\"}");
            }
            return tokens(true);
        }
        if ("refresh_token".equals(grant)) {
            if (refreshError != null) {
                return new Response(400, "{\"error\":\"" + refreshError + "\",\"error_description\":\"secret-ish text\"}");
            }
            if (!form.get("refresh_token").equals(currentRefresh)) {
                return new Response(400, "{\"error\":\"invalid_grant\"}");
            }
            return tokens(rotate);
        }
        return new Response(400, "{\"error\":\"unsupported_grant_type\"}");
    }

    private Response tokens(boolean newRefresh) {
        issued++;
        String refresh = newRefresh ? "refresh-" + issued : null;
        if (refresh != null) {
            currentRefresh = refresh;
        }
        return ok("{\"access_token\":\"access-" + issued + "\",\"token_type\":\"Bearer\",\"expires_in\":" + expiresIn
                + (refresh == null ? "" : ",\"refresh_token\":\"" + refresh + "\"") + "}");
    }
}
