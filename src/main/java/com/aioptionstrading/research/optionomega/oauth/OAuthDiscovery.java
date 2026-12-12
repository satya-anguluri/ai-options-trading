package com.aioptionstrading.research.optionomega.oauth;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.net.URI;
import java.util.ArrayList;
import java.util.List;

/**
 * Finds out how to sign in to an MCP server, the way the MCP authorization spec (2025-06-18) says:
 * the server's protected resource metadata (RFC 9728) names its authorization server, whose metadata
 * (RFC 8414, or OpenID Connect discovery) gives the endpoints. Everything must be https, the
 * metadata must name the same resource and issuer that were asked for, and the server must offer
 * PKCE with S256.
 */
public class OAuthDiscovery {

    private final OAuthHttp http;
    private final ObjectMapper json;

    public OAuthDiscovery(OAuthHttp http, ObjectMapper json) {
        this.http = http;
        this.json = json;
    }

    public AuthorizationServer discover(URI mcpUrl) {
        OAuthHttp.https(mcpUrl);
        JsonNode resource = firstFound(wellKnown(mcpUrl, "oauth-protected-resource", false));
        String issuer;
        List<String> scopes = new ArrayList<>();
        if (resource != null) {
            String named = resource.path("resource").asText("");
            if (!named.isEmpty() && !sameResource(named, mcpUrl.toString())) {
                throw new OAuthException("The MCP server's metadata describes a different address");
            }
            JsonNode servers = resource.path("authorization_servers");
            if (!servers.isArray() || servers.isEmpty()) {
                throw new OAuthException("The MCP server names no authorization server");
            }
            issuer = servers.get(0).asText();
            resource.path("scopes_supported").forEach(s -> scopes.add(s.asText()));
        } else {
            // Servers built to the 2025-03-26 spec publish no resource metadata; their own origin signs in.
            issuer = origin(mcpUrl);
        }
        URI issuerUri = OAuthHttp.https(URI.create(issuer));
        JsonNode meta = firstFound(issuerMetadata(issuerUri));
        if (meta == null) {
            throw new OAuthException("The authorization server publishes no metadata");
        }
        if (!stripSlash(meta.path("issuer").asText("")).equals(stripSlash(issuer))) {
            throw new OAuthException("The authorization server's metadata names a different issuer");
        }
        JsonNode methods = meta.path("code_challenge_methods_supported");
        boolean s256 = false;
        for (JsonNode m : methods) {
            s256 |= "S256".equals(m.asText());
        }
        if (!s256) {
            throw new OAuthException("The authorization server does not offer PKCE with S256");
        }
        List<String> authMethods = new ArrayList<>();
        meta.path("token_endpoint_auth_methods_supported").forEach(m -> authMethods.add(m.asText()));
        String registration = meta.path("registration_endpoint").asText("");
        return new AuthorizationServer(mcpUrl, issuer, endpoint(meta, "authorization_endpoint"),
                endpoint(meta, "token_endpoint"),
                registration.isEmpty() ? null : OAuthHttp.https(URI.create(registration)), authMethods, scopes);
    }

    private static URI endpoint(JsonNode meta, String name) {
        String value = meta.path(name).asText("");
        if (value.isEmpty()) {
            throw new OAuthException("The authorization server's metadata has no " + name);
        }
        return OAuthHttp.https(URI.create(value));
    }

    /** RFC 9728 and RFC 8414 put the path after the well-known segment; the root form comes second. */
    static List<URI> wellKnown(URI base, String name, boolean appendAfter) {
        String path = base.getPath() == null ? "" : stripSlash(base.getPath());
        List<URI> out = new ArrayList<>();
        if (!path.isEmpty()) {
            out.add(URI.create(origin(base) + "/.well-known/" + name + path));
        }
        out.add(URI.create(origin(base) + "/.well-known/" + name));
        if (appendAfter && !path.isEmpty()) {
            out.add(URI.create(origin(base) + path + "/.well-known/" + name));
        }
        return out;
    }

    private static List<URI> issuerMetadata(URI issuer) {
        List<URI> out = new ArrayList<>(wellKnown(issuer, "oauth-authorization-server", false));
        out.addAll(wellKnown(issuer, "openid-configuration", true));
        return out.stream().distinct().toList();
    }

    private JsonNode firstFound(List<URI> candidates) {
        for (URI uri : candidates) {
            OAuthHttp.Response r;
            try {
                r = http.get(uri);
            } catch (IOException e) {
                throw new OAuthException("Could not reach " + uri.getHost() + " during sign-in", e);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new OAuthException("Interrupted during sign-in", e);
            }
            if (r.status() == 200) {
                try {
                    return json.readTree(r.body());
                } catch (IOException e) {
                    throw new OAuthException("Sign-in metadata at " + uri.getHost() + " could not be read");
                }
            }
        }
        return null;
    }

    static String origin(URI uri) {
        return uri.getScheme().toLowerCase() + "://" + uri.getRawAuthority();
    }

    private static boolean sameResource(String a, String b) {
        return stripSlash(a).equalsIgnoreCase(stripSlash(b));
    }

    private static String stripSlash(String s) {
        return s.endsWith("/") ? s.substring(0, s.length() - 1) : s;
    }
}
