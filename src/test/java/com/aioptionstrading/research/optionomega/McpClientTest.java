package com.aioptionstrading.research.optionomega;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.net.URI;
import java.time.Duration;
import java.util.Map;
import org.junit.jupiter.api.Test;

class McpClientTest {

    FakeMcpServer server = new FakeMcpServer();
    McpClient client = new McpClient(URI.create("https://mcp.example.test/mcp"), FakeMcpServer.TOKEN,
            Duration.ofSeconds(5), server, new ObjectMapper());

    @Test
    void initializesOnceAndReusesTheSession() {
        server.toolsJson = "[" + FakeMcpServer.backtestTool("[]") + "]";

        assertThat(client.listTools()).extracting(McpClient.Tool::name).containsExactly("run_backtest");
        client.listTools();

        assertThat(server.received).extracting(m -> m.path("method").asText())
                .containsExactly("initialize", "notifications/initialized", "tools/list", "tools/list");
        assertThat(server.received.get(0).path("params").path("protocolVersion").asText()).isEqualTo("2025-06-18");
        assertThat(server.headers.get(2)).containsEntry("Mcp-Session-Id", "session-1")
                .containsEntry("Authorization", "Bearer " + FakeMcpServer.TOKEN);
    }

    @Test
    void readsRepliesSentAsAnEventStream() {
        server.sse = true;
        server.toolsJson = "[" + FakeMcpServer.backtestTool("[\"strategy\"]") + "]";

        McpClient.Tool tool = client.listTools().get(0);
        assertThat(tool.required()).containsExactly("strategy");
    }

    @Test
    void sendsTheReferenceAndCollectsTextAndStructuredResults() {
        server.onCall = p -> "{\"content\":[{\"type\":\"text\",\"text\":\"done\"}],\"structuredContent\":{\"trades\":3}}";

        McpClient.ToolResult r = client.callTool("run_backtest", Map.of("underlying", "SPY"), "rr-1");

        assertThat(r.isError()).isFalse();
        assertThat(r.text()).isEqualTo("done");
        assertThat(r.structured().path("trades").asInt()).isEqualTo(3);
        assertThat(server.calls().get(0).path("id").asText()).isEqualTo("rr-1");
        assertThat(server.calls().get(0).path("params").path("_meta").path("requestReference").asText())
                .isEqualTo("rr-1");
    }

    @Test
    void aRejectedTokenIsUnavailableAndNeverEchoed() {
        server.failStatus = 401;

        assertThatThrownBy(client::listTools).isInstanceOfSatisfying(McpException.class, e -> {
            assertThat(e.unavailable()).isTrue();
            assertThat(e.getMessage()).contains("401").doesNotContain(FakeMcpServer.TOKEN);
        });
    }

    @Test
    void anUnreachableServerIsUnavailable() {
        server.failWith = new IOException("connection refused to " + FakeMcpServer.TOKEN);

        assertThatThrownBy(client::listTools).isInstanceOfSatisfying(McpException.class, e -> {
            assertThat(e.unavailable()).isTrue();
            assertThat(e.getMessage()).doesNotContain(FakeMcpServer.TOKEN);
        });
    }

    @Test
    void aProtocolErrorIsAFailureNotAnOutage() {
        server.onCall = p -> null;

        assertThatThrownBy(() -> client.callTool("x", Map.of(), "rr-2"))
                .isInstanceOfSatisfying(McpException.class, e -> assertThat(e.unavailable()).isFalse());
    }
}
