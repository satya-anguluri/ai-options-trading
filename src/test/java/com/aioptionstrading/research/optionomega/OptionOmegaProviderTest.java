package com.aioptionstrading.research.optionomega;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.aioptionstrading.marketdata.unusualwhales.RequestBudget;
import com.aioptionstrading.research.BacktestRequest;
import com.aioptionstrading.research.ResearchCapabilities;
import com.aioptionstrading.research.ResearchOutcome;
import com.aioptionstrading.research.StrategyKind;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.math.BigDecimal;
import java.net.URI;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;

class OptionOmegaProviderTest {

    static final Clock CLOCK = Clock.fixed(Instant.parse("2026-12-12T15:00:00Z"), ZoneOffset.UTC);
    FakeMcpServer server = new FakeMcpServer();

    static BacktestRequest request(StrategyKind kind, LocalDate start) {
        return new BacktestRequest(kind, "SPY", start, LocalDate.of(2025, 12, 31),
                Map.of("dte", "45", "shortDelta", "0.16"), new BigDecimal("1.00"), new BigDecimal("0.05"),
                new BigDecimal("100000"));
    }

    static BacktestRequest condor() {
        return request(StrategyKind.IRON_CONDOR, LocalDate.of(2020, 1, 1));
    }

    static OptionOmegaProperties props(String tool, Set<StrategyKind> verified, Integer budget,
            Map<String, String> rename) {
        return new OptionOmegaProperties(true, URI.create("https://mcp.example.test/mcp"), FakeMcpServer.TOKEN, tool,
                verified, List.of("SPX/SPY options since 2013"), LocalDate.of(2013, 1, 1), null, rename, budget,
                Duration.ofSeconds(30), Duration.ofHours(1));
    }

    OptionOmegaProvider provider(OptionOmegaProperties p) {
        McpClient client = new McpClient(p.mcpUrl(), p.token(), p.requestTimeout(), server, new ObjectMapper());
        return new OptionOmegaProvider(p, client, new RequestBudget(p.monthlyCallBudget(), CLOCK), new ObjectMapper(),
                CLOCK);
    }

    OptionOmegaProvider standard() {
        server.toolsJson = "[" + FakeMcpServer.backtestTool("[\"strategy\",\"underlying\"]") + "]";
        return provider(props("run_backtest", Set.of(StrategyKind.IRON_CONDOR), null, null));
    }

    @Test
    void aTurnedOffProviderIsUnavailableAndSendsNothing() {
        OptionOmegaProvider off = new OptionOmegaProvider(OptionOmegaProperties.disabled(), null,
                new RequestBudget(null, CLOCK), new ObjectMapper(), CLOCK);

        assertThat(off.discover().problems()).containsExactly("Option Omega is turned off");
        assertThat(off.run(condor(), "rr").status()).isEqualTo(ResearchOutcome.Status.UNAVAILABLE);
    }

    @Test
    void enablingWithoutATokenOrHttpsStopsStartup() {
        assertThatThrownBy(() -> new OptionOmegaProperties(true, URI.create("https://x.test"), " ", null, null, null,
                null, null, null, null, Duration.ofSeconds(1), Duration.ofHours(1)))
                .hasMessageContaining("OPTION_OMEGA_MCP_TOKEN");
        assertThatThrownBy(() -> new OptionOmegaProperties(true, URI.create("http://x.test"), "t", null, null, null,
                null, null, null, null, Duration.ofSeconds(1), Duration.ofHours(1)))
                .hasMessageContaining("https");
        assertThat(props("t", Set.of(), null, null).toString()).doesNotContain(FakeMcpServer.TOKEN);
    }

    @Test
    void discoversTheCatalogAndOffersOnlyVerifiedStrategies() {
        ResearchCapabilities caps = standard().discover();

        assertThat(caps.usable()).isTrue();
        assertThat(caps.tools()).containsExactly("run_backtest");
        assertThat(caps.strategies()).containsExactly(StrategyKind.IRON_CONDOR);
        assertThat(caps.unsupportedReason(request(StrategyKind.CALENDAR, LocalDate.of(2020, 1, 1))))
                .contains("no verified support for CALENDAR");
        assertThat(caps.unsupportedReason(request(StrategyKind.IRON_CONDOR, LocalDate.of(2010, 1, 1))))
                .contains("data starts 2013-01-01");
    }

    @Test
    void withNoBacktestToolChosenNothingIsSupported() {
        server.toolsJson = "[" + FakeMcpServer.backtestTool("[]") + "]";
        ResearchCapabilities caps = provider(props(null, Set.of(StrategyKind.IRON_CONDOR), null, null)).discover();

        assertThat(caps.usable()).isFalse();
        assertThat(caps.strategies()).isEmpty();
        assertThat(caps.tools()).containsExactly("run_backtest");
    }

    @Test
    void aConfiguredToolTheServerDoesNotListIsAProblem() {
        server.toolsJson = "[]";
        ResearchCapabilities caps = provider(props("run_backtest", Set.of(StrategyKind.IRON_CONDOR), null, null))
                .discover();
        assertThat(caps.problems()).containsExactly("The server does not list a tool named run_backtest");
    }

    @Test
    void aToolThatNeedsArgumentsWeCannotFillIsAProblem() {
        server.toolsJson = "[" + FakeMcpServer.backtestTool("[\"strategy\",\"accountId\"]") + "]";
        ResearchCapabilities caps = provider(props("run_backtest", Set.of(StrategyKind.IRON_CONDOR), null, null))
                .discover();
        assertThat(caps.problems()).singleElement().asString().contains("accountId");
    }

    @Test
    void runsAVerifiedStrategyAndNormalizesItsFigures() {
        server.onCall = p -> "{\"content\":[{\"type\":\"text\",\"text\":\"ok\"}],\"structuredContent\":"
                + "{\"tradeCount\":212,\"winRate\":0.83,\"totalPnl\":18450.5,\"maxDrawdown\":-6210,\"cagr\":0.071}}";

        ResearchOutcome o = standard().run(condor(), "rr-9");

        assertThat(o.status()).isEqualTo(ResearchOutcome.Status.COMPLETED);
        assertThat(o.metrics().trades()).isEqualTo(212);
        assertThat(o.metrics().winRate()).isEqualByComparingTo("0.83");
        assertThat(o.metrics().netProfit()).isEqualByComparingTo("18450.5");
        assertThat(o.metrics().maxDrawdown()).isEqualByComparingTo("-6210");
        assertThat(o.metrics().cagr()).isEqualByComparingTo("0.071");
        assertThat(o.metrics().sharpe()).isNull();
        assertThat(o.raw()).contains("tradeCount");
        assertThat(o.requestReference()).isEqualTo("rr-9");
    }

    static final String ALL_BUT_REFERENCE = "\"strategy\":{},\"startDate\":{},\"endDate\":{},\"parameters\":{},"
            + "\"commissionPerContract\":{},\"slippagePerContract\":{},\"startingCapital\":{}";

    @Test
    void sendsArgumentsUnderTheirConfiguredNamesAndLeavesOutOnlyTheReference() {
        server.toolsJson = "[{\"name\":\"bt\",\"inputSchema\":{\"properties\":{\"ticker\":{}," + ALL_BUT_REFERENCE
                + "},\"required\":[\"ticker\"]}}]";
        OptionOmegaProvider p = provider(props("bt", Set.of(StrategyKind.IRON_CONDOR), null,
                Map.of("underlying", "ticker")));

        p.run(condor(), "rr-3");

        var args = server.calls().get(0).path("params").path("arguments");
        assertThat(args.path("ticker").asText()).isEqualTo("SPY");
        assertThat(args.path("strategy").asText()).isEqualTo("IRON_CONDOR");
        assertThat(args.has("underlying")).isFalse();
        assertThat(args.has("requestReference")).isFalse();
        assertThat(args.path("startingCapital").asText()).isEqualTo("100000");
    }

    @Test
    void aToolWithNoPlaceForCostsOrCapitalIsNotUsed() {
        server.toolsJson = "[{\"name\":\"bt\",\"inputSchema\":{\"properties\":{\"underlying\":{},\"strategy\":{},"
                + "\"startDate\":{},\"endDate\":{},\"parameters\":{}}}}]";
        OptionOmegaProvider p = provider(props("bt", Set.of(StrategyKind.IRON_CONDOR), null, null));

        ResearchCapabilities caps = p.discover();
        ResearchOutcome o = p.run(condor(), "rr");

        assertThat(caps.usable()).isFalse();
        assertThat(caps.problems()).singleElement().asString()
                .contains("no argument for commissionPerContract, slippagePerContract, startingCapital");
        assertThat(o.status()).isEqualTo(ResearchOutcome.Status.UNAVAILABLE);
        assertThat(server.calls()).isEmpty();
    }

    @Test
    void requiredArgumentsAreCheckedAgainstTheNamesActuallySent() {
        server.toolsJson = "[{\"name\":\"bt\",\"inputSchema\":{\"properties\":{\"ticker\":{},\"underlying\":{},"
                + ALL_BUT_REFERENCE + "},\"required\":[\"underlying\"]}}]";
        ResearchCapabilities renamed = provider(props("bt", Set.of(StrategyKind.IRON_CONDOR), null,
                Map.of("underlying", "ticker"))).discover();
        ResearchCapabilities madeUp = provider(props("bt", Set.of(StrategyKind.IRON_CONDOR), null,
                Map.of("underlying", "underlying", "accountId", "accountId"))).discover();

        assertThat(renamed.problems()).singleElement().asString()
                .contains("requires arguments this adapter does not send: underlying");
        assertThat(madeUp.problems()).singleElement().asString().contains("does not send: accountId");
    }

    @Test
    void amountsFollowTheTypesTheSchemaDeclares() {
        server.toolsJson = "[{\"name\":\"bt\",\"inputSchema\":{\"properties\":{\"underlying\":{},\"strategy\":{},"
                + "\"startDate\":{},\"endDate\":{},\"parameters\":{},\"commissionPerContract\":{\"type\":\"number\"},"
                + "\"slippagePerContract\":{\"type\":\"string\"},\"startingCapital\":{\"type\":\"integer\"}}}}]";
        OptionOmegaProvider p = provider(props("bt", Set.of(StrategyKind.IRON_CONDOR), null, null));

        p.run(condor(), "rr");

        var args = server.calls().get(0).path("params").path("arguments");
        assertThat(args.path("commissionPerContract").isNumber()).isTrue();
        assertThat(args.path("commissionPerContract").decimalValue()).isEqualByComparingTo("1.00");
        assertThat(args.path("slippagePerContract").isTextual()).isTrue();
        assertThat(args.path("startingCapital").isIntegralNumber()).isTrue();
        assertThat(args.path("startingCapital").asLong()).isEqualTo(100000L);
    }

    @Test
    void readsFiguresFromJsonTextWhenThereIsNoStructuredOutput() {
        server.onCall = p -> "{\"content\":[{\"type\":\"text\",\"text\":\"{\\\"trades\\\":5,\\\"pnl\\\":-120}\"}]}";
        ResearchOutcome o = standard().run(condor(), "rr");
        assertThat(o.metrics().trades()).isEqualTo(5);
        assertThat(o.metrics().netProfit()).isEqualByComparingTo("-120");
    }

    @Test
    void aRunThatIsNotReportedFinishedIsPendingWithNoFigures() {
        server.onCall = p -> "{\"content\":[{\"type\":\"text\",\"text\":\"Backtest queued; see the dashboard\"}]}";
        ResearchOutcome o = standard().run(condor(), "rr");
        assertThat(o.status()).isEqualTo(ResearchOutcome.Status.PENDING);
        assertThat(o.metrics().empty()).isTrue();
        assertThat(o.raw()).isEqualTo("Backtest queued; see the dashboard");
        assertThat(o.reasons().get(0)).contains("neither reported the backtest finished");

        server.onCall = p -> "{\"content\":[],\"structuredContent\":{\"status\":\"queued\",\"trades\":0}}";
        ResearchOutcome queued = standard().run(condor(), "rr-2");
        assertThat(queued.status()).isEqualTo(ResearchOutcome.Status.PENDING);
        assertThat(queued.metrics().empty()).isTrue();
        assertThat(queued.reasons().get(0)).contains("status queued");
    }

    @Test
    void aReportedStatusDecidesBetweenCompletedAndFailed() {
        server.onCall = p -> "{\"content\":[],\"structuredContent\":{\"status\":\"Completed\"}}";
        ResearchOutcome done = standard().run(condor(), "rr-1");
        server.onCall = p -> "{\"content\":[],\"structuredContent\":{\"state\":\"failed\",\"trades\":4}}";
        ResearchOutcome failed = standard().run(condor(), "rr-2");

        assertThat(done.status()).isEqualTo(ResearchOutcome.Status.COMPLETED);
        assertThat(done.reasons().get(0)).contains("no recognized figures");
        assertThat(failed.status()).isEqualTo(ResearchOutcome.Status.FAILED);
        assertThat(failed.metrics().empty()).isTrue();
    }

    @Test
    void keepsTheTextBesideStructuredOutput() {
        server.onCall = p -> "{\"content\":[{\"type\":\"text\",\"text\":\"Fills assumed at mid\"}],"
                + "\"structuredContent\":{\"trades\":7}}";
        ResearchOutcome o = standard().run(condor(), "rr");
        assertThat(o.raw()).contains("Fills assumed at mid").contains("\"trades\":7");
    }

    @Test
    void anUnreadableTradeCountIsAFailureThatKeepsTheRawResult() {
        server.onCall = p -> "{\"content\":[],\"structuredContent\":{\"trades\":3.5,\"pnl\":10}}";
        ResearchOutcome fraction = standard().run(condor(), "rr-1");
        server.onCall = p -> "{\"content\":[],\"structuredContent\":{\"trades\":2147483648}}";
        ResearchOutcome huge = standard().run(condor(), "rr-2");

        assertThat(fraction.status()).isEqualTo(ResearchOutcome.Status.FAILED);
        assertThat(fraction.raw()).contains("3.5");
        assertThat(huge.status()).isEqualTo(ResearchOutcome.Status.FAILED);
    }

    @Test
    void aToolErrorIsAFailureWithNoFigures() {
        server.onCall = p -> "{\"content\":[{\"type\":\"text\",\"text\":\"invalid delta\"}],\"isError\":true,"
                + "\"structuredContent\":{\"trades\":9}}";
        ResearchOutcome o = standard().run(condor(), "rr");
        assertThat(o.status()).isEqualTo(ResearchOutcome.Status.FAILED);
        assertThat(o.metrics().empty()).isTrue();
    }

    @Test
    void anUnverifiedStrategyIsUnsupportedAndNotSent() {
        ResearchOutcome o = standard().run(request(StrategyKind.TRANSFORMATION, LocalDate.of(2020, 1, 1)), "rr");
        assertThat(o.status()).isEqualTo(ResearchOutcome.Status.UNSUPPORTED);
        assertThat(server.calls()).isEmpty();
    }

    @Test
    void stopsWhenTheMonthlyBudgetIsUsedUp() {
        server.toolsJson = "[" + FakeMcpServer.backtestTool("[]") + "]";
        server.onCall = p2 -> "{\"content\":[],\"structuredContent\":{\"trades\":1}}";
        OptionOmegaProvider p = provider(props("run_backtest", Set.of(StrategyKind.IRON_CONDOR), 1, null));

        assertThat(p.run(condor(), "a").status()).isEqualTo(ResearchOutcome.Status.COMPLETED);
        ResearchOutcome second = p.run(condor(), "b");
        assertThat(second.status()).isEqualTo(ResearchOutcome.Status.UNAVAILABLE);
        assertThat(second.reasons().get(0)).contains("budget");
        assertThat(server.calls()).hasSize(1);
    }

    @Test
    void anOutageDuringACallIsUnavailable() {
        OptionOmegaProvider p = standard();
        p.discover();
        server.failStatus = 503;
        ResearchOutcome o = p.run(condor(), "rr");
        assertThat(o.status()).isEqualTo(ResearchOutcome.Status.UNAVAILABLE);
        assertThat(o.reasons().get(0)).contains("503");
    }

    @Test
    void cachesTheCatalogForItsLifetime() {
        OptionOmegaProvider p = standard();
        p.discover();
        p.discover();
        assertThat(server.received.stream().filter(m -> "tools/list".equals(m.path("method").asText()))).hasSize(1);
    }
}
