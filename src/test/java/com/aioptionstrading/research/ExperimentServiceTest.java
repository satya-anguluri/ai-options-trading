package com.aioptionstrading.research;

import static org.assertj.core.api.Assertions.assertThat;

import com.aioptionstrading.research.optionomega.FakeMcpServer;
import com.aioptionstrading.research.optionomega.McpTransport;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.test.context.ActiveProfiles;

/** End to end through Spring, the router, a fake Option Omega MCP server and the database. */
@SpringBootTest(properties = {
        "integrations.option-omega.enabled=true",
        "integrations.option-omega.mcp-url=https://mcp.example.test/mcp",
        "integrations.option-omega.token=" + FakeMcpServer.TOKEN,
        "integrations.option-omega.backtest-tool=run_backtest",
        "integrations.option-omega.verified-strategies=IRON_CONDOR,VERTICAL_SPREAD"})
@ActiveProfiles("test")
class ExperimentServiceTest {

    static final FakeMcpServer SERVER = new FakeMcpServer();

    static {
        SERVER.toolsJson = "[" + FakeMcpServer.backtestTool("[\"strategy\"]") + "]";
        SERVER.onCall = p -> "{\"content\":[],\"structuredContent\":{\"trades\":40,\"winRate\":0.7,"
                + "\"netProfit\":3200,\"maxDrawdown\":-900}}";
    }

    @TestConfiguration
    static class FakeServer {
        @Bean
        @Primary
        McpTransport fakeOptionOmegaTransport() {
            return SERVER;
        }
    }

    @Autowired ExperimentService experiments;

    static BacktestRequest condor(Map<String, String> params, String commission) {
        return new BacktestRequest(StrategyKind.IRON_CONDOR, "SPY", LocalDate.of(2021, 1, 1), LocalDate.of(2024, 12, 31),
                params, new BigDecimal(commission), new BigDecimal("0.05"), new BigDecimal("100000"));
    }

    @Test
    void recordsARunAndReproducesItUnderTheSameKey() {
        Map<String, String> params = new LinkedHashMap<>();
        params.put("shortDelta", "0.16");
        params.put("dte", "45");
        ExperimentRecord first = experiments.run(condor(params, "1.00"));

        assertThat(first.getStatus()).isEqualTo(ResearchOutcome.Status.COMPLETED);
        assertThat(first.getProvider()).isEqualTo("option-omega");
        assertThat(first.getMetrics().trades()).isEqualTo(40);
        assertThat(first.getMetrics().netProfit()).isEqualByComparingTo("3200");
        assertThat(first.getRequestReference()).startsWith("rr-");
        assertThat(first.getRequestJson()).isEqualTo("{\"commissionPerContract\":1,\"end\":\"2024-12-31\","
                + "\"parameters\":{\"dte\":\"45\",\"shortDelta\":\"0.16\"},\"slippagePerContract\":0.05,"
                + "\"start\":\"2021-01-01\",\"startingCapital\":100000,\"strategy\":\"IRON_CONDOR\","
                + "\"underlying\":\"SPY\"}");
        assertThat(first.getCapabilitiesJson()).contains("run_backtest").doesNotContain(FakeMcpServer.TOKEN);

        ExperimentRecord same = experiments.run(condor(Map.of("dte", "45", "shortDelta", "0.16"), "1"));
        ExperimentRecord again = experiments.rerun(first.getId());

        assertThat(same.getExperimentKey()).isEqualTo(first.getExperimentKey());
        assertThat(again.getExperimentKey()).isEqualTo(first.getExperimentKey());
        assertThat(again.getRequestReference()).isNotEqualTo(first.getRequestReference());
        assertThat(experiments.runsOf(first.getExperimentKey())).hasSize(3);
    }

    @Test
    void recordsRequestsThatCouldNotRunWithTheReason() {
        ExperimentRecord r = experiments.run(new BacktestRequest(StrategyKind.TRANSFORMATION, "SPY",
                LocalDate.of(2021, 1, 1), LocalDate.of(2022, 1, 1), Map.of(), BigDecimal.ONE, BigDecimal.ZERO,
                new BigDecimal("10000")));

        assertThat(r.getStatus()).isEqualTo(ResearchOutcome.Status.UNSUPPORTED);
        assertThat(r.getMetrics().empty()).isTrue();
        assertThat(r.getReasons()).contains("no verified support for TRANSFORMATION")
                .contains("no fallback engine is configured");
    }
}
