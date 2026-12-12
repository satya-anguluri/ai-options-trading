package com.aioptionstrading.research.optionomega;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.io.IOException;
import java.net.URI;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicLong;

/**
 * A small client for an MCP server over streamable HTTP: initialize, list tools and call a tool.
 * Replies may come as JSON or as a server-sent event stream. The bearer token comes from an
 * {@link AccessTokenSource}, is only ever put in the Authorization header and is never logged or put in
 * an error. When the server turns a token down, the source is told once and, if it has a new token
 * (a refreshed sign-in), the request is sent once more.
 */
public class McpClient {

    public static final String PROTOCOL_VERSION = "2025-06-18";

    /** Most tools/list pages read; a catalog that needs more is refused rather than read in part. */
    static final int MAX_PAGES = 50;
    static final int MAX_TOOLS = 10_000;

    private final URI endpoint;
    private final AccessTokenSource tokens;
    private volatile String lastToken;
    private final Duration timeout;
    private final McpTransport transport;
    private final ObjectMapper json;
    private final AtomicLong ids = new AtomicLong();
    private volatile String sessionId;

    /**
     * The token travels on every request, so the client refuses any address that is not https, whoever
     * builds it (the adapter, a live check or a test).
     */
    public McpClient(URI endpoint, String token, Duration timeout, McpTransport transport, ObjectMapper json) {
        this(endpoint, AccessTokenSource.fixed(token), timeout, transport, json);
    }

    public McpClient(URI endpoint, AccessTokenSource tokens, Duration timeout, McpTransport transport,
            ObjectMapper json) {
        if (endpoint == null || !"https".equalsIgnoreCase(endpoint.getScheme())) {
            throw new IllegalArgumentException("The Option Omega MCP address must be an https address");
        }
        this.endpoint = endpoint;
        this.tokens = tokens;
        this.timeout = timeout;
        this.transport = transport;
        this.json = json;
    }

    /** A tool as the server lists it, with its input schema as given. */
    public record Tool(String name, String description, JsonNode inputSchema) {

        /** Property names the schema marks as required. */
        public List<String> required() {
            List<String> names = new ArrayList<>();
            if (inputSchema != null && inputSchema.path("required").isArray()) {
                inputSchema.path("required").forEach(n -> names.add(n.asText()));
            }
            return names;
        }
    }

    /** What a tool call returned. */
    public record ToolResult(boolean isError, String text, JsonNode structured) {
    }

    public synchronized void initialize() {
        if (sessionId != null) {
            return;
        }
        ObjectNode params = json.createObjectNode();
        params.put("protocolVersion", PROTOCOL_VERSION);
        params.putObject("capabilities");
        params.putObject("clientInfo").put("name", "ai-options-trading").put("version", "0.1");
        Reply reply = send("initialize", params, null, null);
        String negotiated = reply.result.path("protocolVersion").asText("");
        if (!PROTOCOL_VERSION.equals(negotiated)) {
            // This client speaks one version; anything else could make every later request incompatible.
            throw new McpException("MCP server offered protocol version '" + negotiated + "'; this client supports only "
                    + PROTOCOL_VERSION, true);
        }
        String session = reply.sessionId == null ? "" : reply.sessionId;
        notifyInitialized(session);
        // Only now is the handshake complete; a failure above leaves it to be retried from the start.
        sessionId = session;
    }

    public List<Tool> listTools() {
        initialize();
        List<Tool> tools = new ArrayList<>();
        java.util.Set<String> seen = new java.util.HashSet<>();
        String cursor = null;
        int pages = 0;
        do {
            if (++pages > MAX_PAGES) {
                throw new McpException("MCP tool catalog runs past " + MAX_PAGES + " pages; refusing a partial list",
                        false);
            }
            ObjectNode params = json.createObjectNode();
            if (cursor != null) {
                params.put("cursor", cursor);
            }
            JsonNode result = send("tools/list", params, null, sessionId).result;
            result.path("tools").forEach(t -> tools.add(
                    new Tool(t.path("name").asText(), t.path("description").asText(""), t.get("inputSchema"))));
            if (tools.size() > MAX_TOOLS) {
                throw new McpException("MCP tool catalog lists more than " + MAX_TOOLS + " tools; refusing it", false);
            }
            cursor = result.hasNonNull("nextCursor") ? result.get("nextCursor").asText() : null;
            if (cursor != null && !seen.add(cursor)) {
                throw new McpException("MCP tool catalog repeated a page cursor; refusing a partial list", false);
            }
        } while (cursor != null);
        return tools;
    }

    /** Calls a tool. {@code reference} goes into the request's metadata so the provider can trace it. */
    public ToolResult callTool(String name, Map<String, Object> arguments, String reference) {
        initialize();
        ObjectNode params = json.createObjectNode();
        params.put("name", name);
        params.set("arguments", json.valueToTree(arguments));
        if (reference != null) {
            params.putObject("_meta").put("requestReference", reference);
        }
        JsonNode result = send("tools/call", params, reference, sessionId).result;
        StringBuilder text = new StringBuilder();
        result.path("content").forEach(c -> {
            if ("text".equals(c.path("type").asText())) {
                if (!text.isEmpty()) {
                    text.append('\n');
                }
                text.append(c.path("text").asText());
            }
        });
        return new ToolResult(result.path("isError").asBoolean(false), text.toString(), result.get("structuredContent"));
    }

    private void notifyInitialized(String session) {
        ObjectNode message = json.createObjectNode();
        message.put("jsonrpc", "2.0");
        message.put("method", "notifications/initialized");
        McpTransport.Response response = post(message.toString(), session);
        if (response.status() == 401 && tokens.rejected(lastToken)) {
            response = post(message.toString(), session);
        }
        if (response.status() >= 300) {
            throw new McpException("MCP server refused the initialized notification with HTTP " + response.status(),
                    true);
        }
    }

    private record Reply(JsonNode result, String sessionId) {
    }

    private Reply send(String method, JsonNode params, String reference, String session) {
        long id = ids.incrementAndGet();
        ObjectNode message = json.createObjectNode();
        message.put("jsonrpc", "2.0");
        message.put("id", reference == null ? String.valueOf(id) : reference);
        message.put("method", method);
        message.set("params", params);
        McpTransport.Response response = post(message.toString(), session);
        if (response.status() == 401 && tokens.rejected(lastToken)) {
            response = post(message.toString(), session);
        }
        if (response.status() == 401 || response.status() == 403) {
            throw new McpException("MCP server rejected the credentials (HTTP " + response.status() + ")", true);
        }
        if (response.status() == 404 && sessionId != null && !sessionId.isEmpty()) {
            sessionId = null;
            throw new McpException("MCP session expired; it will be renewed on the next request", true);
        }
        if (response.status() == 429) {
            throw new McpException("MCP server is rate limiting requests", true);
        }
        if (response.status() >= 300) {
            throw new McpException("MCP server answered " + method + " with HTTP " + response.status(), true);
        }
        JsonNode body = parse(response);
        if (body.has("error")) {
            // The server's own words, with the token taken out and cut short: an auth diagnostic can echo it.
            throw new McpException("MCP " + method + " failed: " + redact(body.path("error").path("message").asText("error")),
                    false);
        }
        if (!body.has("result")) {
            throw new McpException("MCP " + method + " returned no result", false);
        }
        return new Reply(body.get("result"), response.header("Mcp-Session-Id"));
    }

    /** Removes the token, and any bearer credential, from text the server wrote. */
    String redact(String text) {
        String out = text;
        String token = lastToken;
        if (token != null && !token.isBlank()) {
            out = out.replace(token, "[redacted]");
        }
        out = out.replaceAll("(?i)bearer\\s+[A-Za-z0-9._~+/=-]+", "Bearer [redacted]");
        return out.length() > 300 ? out.substring(0, 300) + "..." : out;
    }

    private McpTransport.Response post(String body, String session) {
        Map<String, String> headers = new LinkedHashMap<>();
        headers.put("Content-Type", "application/json");
        headers.put("Accept", "application/json, text/event-stream");
        headers.put("MCP-Protocol-Version", PROTOCOL_VERSION);
        String token = tokens.accessToken();
        lastToken = token;
        headers.put("Authorization", "Bearer " + token);
        if (session != null && !session.isEmpty()) {
            headers.put("Mcp-Session-Id", session);
        }
        try {
            return transport.post(endpoint, headers, body, timeout);
        } catch (IOException e) {
            throw new McpException("MCP server could not be reached: " + e.getClass().getSimpleName(), e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new McpException("Interrupted while waiting for the MCP server", e);
        }
    }

    private JsonNode parse(McpTransport.Response response) {
        String contentType = response.header("Content-Type");
        String body = response.body();
        try {
            if (contentType != null && contentType.startsWith("text/event-stream")) {
                JsonNode last = null;
                StringBuilder data = new StringBuilder();
                for (String line : (body + "\n\n").split("\\r?\\n", -1)) {
                    if (line.startsWith("data:")) {
                        data.append(line.substring(5).strip());
                    } else if (line.isEmpty() && !data.isEmpty()) {
                        JsonNode event = json.readTree(data.toString());
                        data.setLength(0);
                        if (event.has("result") || event.has("error")) {
                            last = event;
                        }
                    }
                }
                if (last == null) {
                    throw new McpException("MCP event stream held no reply", false);
                }
                return last;
            }
            return json.readTree(body);
        } catch (IOException e) {
            throw new McpException("MCP reply could not be read", false);
        }
    }
}
