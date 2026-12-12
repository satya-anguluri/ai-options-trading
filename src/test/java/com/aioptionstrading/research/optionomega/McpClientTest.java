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
    void refusesAnAddressThatIsNotHttpsSoTheTokenIsNeverSentInPlainText() {
        assertThatThrownBy(() -> new McpClient(URI.create("http://mcp.example.test/mcp"), FakeMcpServer.TOKEN,
                Duration.ofSeconds(5), server, new ObjectMapper()))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("https");
        assertThatThrownBy(() -> new McpClient(null, FakeMcpServer.TOKEN, Duration.ofSeconds(5), server,
                new ObjectMapper())).isInstanceOf(IllegalArgumentException.class);
        assertThat(server.received).isEmpty();
    }

    @Test
    void aRejectedTokenIsReplacedOnceAndTheRequestSentAgain() {
        server.toolsJson = "[" + FakeMcpServer.backtestTool("[]") + "]";
        java.util.List<String> rejected = new java.util.ArrayList<>();
        AccessTokenSource tokens = new AccessTokenSource() {
            String current = "stale-token";

            @Override
            public String accessToken() {
                return current;
            }

            @Override
            public boolean rejected(String token) {
                rejected.add(token);
                current = FakeMcpServer.TOKEN;
                return true;
            }
        };
        McpTransport refusesStale = (uri, h, body, timeout) -> "Bearer stale-token".equals(h.get("Authorization"))
                ? new McpTransport.Response(401, Map.of(), "") : server.post(uri, h, body, timeout);
        McpClient signedIn = new McpClient(URI.create("https://mcp.example.test/mcp"), tokens, Duration.ofSeconds(5),
                refusesStale, new ObjectMapper());

        assertThat(signedIn.listTools()).hasSize(1);
        assertThat(rejected).containsExactly("stale-token");
    }

    @Test
    void aTokenRejectedAgainAfterReplacingIsReportedNotRetriedForEver() {
        int[] posts = {0};
        McpTransport alwaysRefuses = (uri, h, body, timeout) -> {
            posts[0]++;
            return new McpTransport.Response(401, Map.of(), "");
        };
        AccessTokenSource tokens = new AccessTokenSource() {
            @Override
            public String accessToken() {
                return "t" + posts[0];
            }

            @Override
            public boolean rejected(String token) {
                return true;
            }
        };
        McpClient signedIn = new McpClient(URI.create("https://mcp.example.test/mcp"), tokens, Duration.ofSeconds(5),
                alwaysRefuses, new ObjectMapper());

        assertThatThrownBy(signedIn::listTools).isInstanceOf(McpException.class).hasMessageContaining("401");
        assertThat(posts[0]).isEqualTo(2);
    }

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
    void anotherProtocolVersionIsRefused() {
        server.protocolVersion = "2024-11-05";

        assertThatThrownBy(client::listTools).isInstanceOfSatisfying(McpException.class,
                e -> assertThat(e.getMessage()).contains("2024-11-05").contains("only 2025-06-18"));
        assertThat(server.received).extracting(m -> m.path("method").asText()).containsExactly("initialize");
    }

    @Test
    void aFailedHandshakeIsRetriedFromTheStart() {
        server.refuseNotifications = 1;

        assertThatThrownBy(client::listTools).isInstanceOf(McpException.class);
        client.listTools();

        assertThat(server.received).extracting(m -> m.path("method").asText()).containsExactly("initialize",
                "notifications/initialized", "initialize", "notifications/initialized", "tools/list");
    }

    @Test
    void aCatalogThatNeverEndsIsRefused() {
        server.onList = p -> "{\"tools\":[],\"nextCursor\":\"same\"}";
        assertThatThrownBy(client::listTools).hasMessageContaining("repeated a page cursor");

        java.util.concurrent.atomic.AtomicInteger page = new java.util.concurrent.atomic.AtomicInteger();
        server.onList = p -> "{\"tools\":[],\"nextCursor\":\"c" + page.incrementAndGet() + "\"}";
        assertThatThrownBy(client::listTools).hasMessageContaining("past 50 pages");
        assertThat(page.get()).isEqualTo(50);
    }

    @Test
    void aServerErrorThatEchoesTheTokenIsRedacted() {
        server.onCall = p -> null;
        server.errorMessage = "bad Authorization header: Bearer " + FakeMcpServer.TOKEN;

        assertThatThrownBy(() -> client.callTool("x", Map.of(), "rr-3")).isInstanceOfSatisfying(McpException.class,
                e -> assertThat(e.getMessage()).doesNotContain(FakeMcpServer.TOKEN).contains("[redacted]"));
    }

    @Test
    void anEventStreamIsReadOnlyUpToItsReply() throws IOException {
        byte[] events = ("event: message\ndata: {\"jsonrpc\":\"2.0\",\"method\":\"notifications/progress\"}\n\n"
                + "event: message\ndata: {\"jsonrpc\":\"2.0\",\"id\":\"1\",\"result\":{}}\n\n")
                .getBytes(java.nio.charset.StandardCharsets.UTF_8);
        // A stream the server keeps open: reading past the reply would fail the test instead of waiting.
        java.io.InputStream open = new java.io.InputStream() {
            int at;

            @Override
            public int read() {
                if (at >= events.length) {
                    throw new AssertionError("read past the reply");
                }
                return events[at++];
            }

            @Override
            public int read(byte[] b, int off, int len) {
                if (at >= events.length) {
                    throw new AssertionError("read past the reply");
                }
                int n = Math.min(len, events.length - at);
                System.arraycopy(events, at, b, off, n);
                at += n;
                return n;
            }
        };

        String read = McpTransport.untilReply(open, new ObjectMapper());

        assertThat(read).contains("\"result\":{}");
    }

    @Test
    void aProtocolErrorIsAFailureNotAnOutage() {
        server.onCall = p -> null;

        assertThatThrownBy(() -> client.callTool("x", Map.of(), "rr-2"))
                .isInstanceOfSatisfying(McpException.class, e -> assertThat(e.unavailable()).isFalse());
    }
}
