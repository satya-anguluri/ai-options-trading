package com.aioptionstrading.research.optionomega;

/**
 * Where {@link McpClient} gets the bearer token it sends. A fixed token never changes; a signed-in
 * Option Omega session refreshes its token when it runs out or the server turns it down.
 */
public interface AccessTokenSource {

    /** The token to send now. Throws {@link McpException} when there is none, such as before sign-in. */
    String accessToken();

    /**
     * Called once when the server rejects {@code rejected}. Returns true when a different token may now
     * be available, so the request is worth sending once more.
     */
    default boolean rejected(String rejected) {
        return false;
    }

    /** A source for a token that never changes. */
    static AccessTokenSource fixed(String token) {
        return () -> {
            if (token == null || token.isBlank()) {
                throw new McpException("No Option Omega token is set", true);
            }
            return token;
        };
    }
}
