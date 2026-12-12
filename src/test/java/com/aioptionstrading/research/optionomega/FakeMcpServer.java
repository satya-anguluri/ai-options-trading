package com.aioptionstrading.research.optionomega;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.io.IOException;
import java.net.URI;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.Function;

/** An in-memory MCP server for tests. Records every message and its headers. */
public class FakeMcpServer implements McpTransport {

    public static final String TOKEN = "test-token-not-real";

    final ObjectMapper json = new ObjectMapper();
    public final List<JsonNode> received = new ArrayList<>();
    public final List<Map<String, String>> headers = new ArrayList<>();
    public String toolsJson = "[]";
    public Function<JsonNode, String> onCall = params -> "{\"content\":[],\"isError\":false}";
    public boolean sse;
    public int failStatus;
    public String protocolVersion = "2025-06-18";
    /** When set, answers tools/list from the request's params instead of {@link #toolsJson}. */
    public Function<JsonNode, String> onList;
    /** How many initialized notifications to refuse with HTTP 500 before accepting. */
    public int refuseNotifications;
    /** The message of the error returned when a method has no result. */
    public String errorMessage = "Method not found";
    public IOException failWith;

    public static String backtestTool(String requiredJson) {
        return "{\"name\":\"run_backtest\",\"description\":\"Runs a backtest\",\"inputSchema\":{\"type\":\"object\","
                + "\"properties\":{\"strategy\":{},\"underlying\":{},\"startDate\":{},\"endDate\":{},"
                + "\"parameters\":{},\"commissionPerContract\":{},\"slippagePerContract\":{},\"startingCapital\":{},"
                + "\"requestReference\":{}},"
                + "\"required\":" + requiredJson + "}}";
    }

    @Override
    public Response post(URI uri, Map<String, String> h, String body, Duration timeout) throws IOException {
        if (failWith != null) {
            throw failWith;
        }
        JsonNode message = json.readTree(body);
        received.add(message);
        headers.add(Map.copyOf(h));
        if (failStatus != 0) {
            return new Response(failStatus, Map.of(), "");
        }
        String method = message.path("method").asText();
        if (!message.has("id")) {
            if (refuseNotifications > 0) {
                refuseNotifications--;
                return new Response(500, Map.of(), "");
            }
            return new Response(202, Map.of(), "");
        }
        String result = switch (method) {
            case "initialize" -> "{\"protocolVersion\":\"" + protocolVersion + "\",\"capabilities\":{\"tools\":{}},"
                    + "\"serverInfo\":{\"name\":\"fake\"}}";
            case "tools/list" -> onList != null ? onList.apply(message.get("params")) : "{\"tools\":" + toolsJson + "}";
            case "tools/call" -> onCall.apply(message.get("params"));
            default -> null;
        };
        ObjectNode reply = json.createObjectNode();
        reply.put("jsonrpc", "2.0");
        reply.set("id", message.get("id"));
        if (result == null) {
            reply.putObject("error").put("code", -32601).put("message", errorMessage);
        } else {
            reply.set("result", json.readTree(result));
        }
        Map<String, List<String>> out = method.equals("initialize")
                ? Map.of("Mcp-Session-Id", List.of("session-1"), "Content-Type", List.of(contentType()))
                : Map.of("Content-Type", List.of(contentType()));
        String text = sse ? "event: message\ndata: " + reply + "\n\n" : reply.toString();
        return new Response(200, out, text);
    }

    private String contentType() {
        return sse ? "text/event-stream" : "application/json";
    }

    public List<JsonNode> calls() {
        return received.stream().filter(m -> "tools/call".equals(m.path("method").asText())).toList();
    }
}
