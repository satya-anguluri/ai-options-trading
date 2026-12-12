package com.aioptionstrading.research.optionomega;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.net.URI;
import java.time.Duration;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

/**
 * Optional check against your own Option Omega MCP server. Skipped unless you run it with
 * {@code OPTION_OMEGA_LIVE_CHECK=true}, {@code OPTION_OMEGA_MCP_URL} and {@code OPTION_OMEGA_MCP_TOKEN};
 * it never runs in CI. It only lists tools, runs no backtest, and prints each tool's name and
 * required arguments without printing the token. The address must be https: {@link McpClient} refuses
 * anything else before the token is sent.
 *
 * <pre>
 * OPTION_OMEGA_LIVE_CHECK=true OPTION_OMEGA_MCP_URL=... OPTION_OMEGA_MCP_TOKEN=... \
 *   mvn -B verify -Dit.test=OptionOmegaLiveCatalogIT
 * </pre>
 */
@EnabledIfEnvironmentVariable(named = "OPTION_OMEGA_LIVE_CHECK", matches = "true")
class OptionOmegaLiveCatalogIT {

    @Test
    void listsTheToolCatalog() {
        McpClient client = new McpClient(URI.create(System.getenv("OPTION_OMEGA_MCP_URL")),
                System.getenv("OPTION_OMEGA_MCP_TOKEN"), Duration.ofSeconds(60), McpTransport.jdk(Duration.ofSeconds(10)),
                new ObjectMapper());

        List<McpClient.Tool> tools = client.listTools();
        tools.forEach(t -> System.out.println("tool " + t.name() + " requires " + t.required() + ": " + t.description()));
        assertThat(tools).isNotEmpty();
    }
}
