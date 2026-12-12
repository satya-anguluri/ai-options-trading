package com.aioptionstrading.research.optionomega;

/** Trouble talking to an MCP server. Messages never contain the access token. */
public class McpException extends RuntimeException {

    private final boolean unavailable;

    public McpException(String message, boolean unavailable) {
        super(message);
        this.unavailable = unavailable;
    }

    public McpException(String message, Throwable cause) {
        super(message, cause);
        this.unavailable = true;
    }

    /** True when the server could not be reached or used now, false when it answered with an error. */
    public boolean unavailable() {
        return unavailable;
    }
}
