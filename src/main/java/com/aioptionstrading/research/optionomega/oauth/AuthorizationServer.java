package com.aioptionstrading.research.optionomega.oauth;

import java.net.URI;
import java.util.List;

/**
 * What discovery learned about the server that signs people in for an MCP server.
 *
 * @param resource the MCP server address tokens are requested for (RFC 8707)
 * @param registrationEndpoint where the app can register itself, or null when it must be given a client id
 * @param scopes scopes the MCP server says it uses, if it said
 */
public record AuthorizationServer(URI resource, String issuer, URI authorizationEndpoint, URI tokenEndpoint,
        URI registrationEndpoint, List<String> tokenEndpointAuthMethods, List<String> scopes) {

    public AuthorizationServer {
        tokenEndpointAuthMethods = tokenEndpointAuthMethods == null ? List.of() : List.copyOf(tokenEndpointAuthMethods);
        scopes = scopes == null ? List.of() : List.copyOf(scopes);
    }
}
