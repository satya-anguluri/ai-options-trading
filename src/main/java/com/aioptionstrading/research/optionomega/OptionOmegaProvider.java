package com.aioptionstrading.research.optionomega;

import com.aioptionstrading.marketdata.unusualwhales.RequestBudget;
import com.aioptionstrading.research.BacktestMetrics;
import com.aioptionstrading.research.BacktestRequest;
import com.aioptionstrading.research.ResearchCapabilities;
import com.aioptionstrading.research.ResearchOutcome;
import com.aioptionstrading.research.ResearchProvider;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Option Omega as a research provider over MCP. It lists the server's tools to check that the
 * configured backtest tool exists and that this adapter can fill every argument it requires, then
 * offers only the strategy families the operator has verified. Results are read from the tool's
 * structured output; a figure the tool did not give stays empty.
 */
public class OptionOmegaProvider implements ResearchProvider {

    public static final String NAME = "option-omega";
    private static final Logger log = LoggerFactory.getLogger(OptionOmegaProvider.class);

    private static final Map<String, List<String>> METRIC_NAMES = Map.of(
            "trades", List.of("trades", "tradeCount", "totalTrades", "trade_count"),
            "winRate", List.of("winRate", "win_rate", "winPercentage"),
            "netProfit", List.of("netProfit", "net_profit", "totalPnl", "pnl", "profit"),
            "maxDrawdown", List.of("maxDrawdown", "max_drawdown", "drawdown"),
            "cagr", List.of("cagr", "CAGR"),
            "sharpe", List.of("sharpe", "sharpeRatio", "sharpe_ratio"));

    private final OptionOmegaProperties properties;
    private final McpClient client;
    private final RequestBudget budget;
    private final ObjectMapper json;
    private final Clock clock;
    private ResearchCapabilities cached;
    private McpClient.Tool backtest;

    /** @param client {@code null} when the integration is turned off */
    public OptionOmegaProvider(OptionOmegaProperties properties, McpClient client, RequestBudget budget,
            ObjectMapper json, Clock clock) {
        this.properties = properties;
        this.client = client;
        this.budget = budget;
        this.json = json;
        this.clock = clock;
    }

    @Override
    public String name() {
        return NAME;
    }

    @Override
    public synchronized ResearchCapabilities discover() {
        Instant now = clock.instant();
        if (cached != null && cached.verifiedAt().plus(properties.capabilityTtl()).isAfter(now)) {
            return cached;
        }
        if (!properties.enabled() || client == null) {
            return ResearchCapabilities.unavailable(NAME, now, "Option Omega is turned off");
        }
        List<McpClient.Tool> tools;
        try {
            tools = client.listTools();
        } catch (McpException e) {
            log.warn("Option Omega tool listing failed: {}", e.getMessage());
            return ResearchCapabilities.unavailable(NAME, now, e.getMessage());
        }
        List<String> problems = new ArrayList<>();
        backtest = null;
        String wanted = properties.backtestTool();
        if (wanted == null || wanted.isBlank()) {
            problems.add("No backtest tool is configured; choose one of the listed tools");
        } else {
            backtest = tools.stream().filter(t -> t.name().equals(wanted)).findFirst().orElse(null);
            if (backtest == null) {
                problems.add("The server does not list a tool named " + wanted);
            } else {
                List<String> missing = backtest.required().stream()
                        .filter(r -> !properties.argumentNames().containsValue(r) && !ARGUMENTS.contains(r)).toList();
                if (!missing.isEmpty()) {
                    problems.add(wanted + " requires arguments this adapter does not send: " + String.join(", ", missing));
                }
            }
        }
        cached = new ResearchCapabilities(NAME, now, tools.stream().map(McpClient.Tool::name).toList(),
                problems.isEmpty() ? properties.verifiedStrategies() : java.util.Set.of(), properties.datasets(),
                properties.coverageStart(), properties.coverageEnd(), problems);
        return cached;
    }

    /** The argument names this adapter fills, before any renaming. */
    static final List<String> ARGUMENTS = List.of("strategy", "underlying", "startDate", "endDate", "parameters",
            "commissionPerContract", "slippagePerContract", "startingCapital", "requestReference");

    @Override
    public ResearchOutcome run(BacktestRequest request, String reference) {
        ResearchCapabilities caps = discover();
        String no = caps.unsupportedReason(request);
        if (no != null) {
            return ResearchOutcome.of(caps.usable() ? ResearchOutcome.Status.UNSUPPORTED
                    : ResearchOutcome.Status.UNAVAILABLE, NAME, reference, no);
        }
        if (!budget.tryAcquire()) {
            return ResearchOutcome.of(ResearchOutcome.Status.UNAVAILABLE, NAME, reference,
                    "This month's Option Omega call budget is used up");
        }
        McpClient.ToolResult result;
        try {
            result = client.callTool(backtest.name(), arguments(request, reference), reference);
        } catch (McpException e) {
            log.warn("Option Omega call {} failed: {}", reference, e.getMessage());
            return ResearchOutcome.of(e.unavailable() ? ResearchOutcome.Status.UNAVAILABLE
                    : ResearchOutcome.Status.FAILED, NAME, reference, e.getMessage());
        }
        String raw = result.structured() != null ? result.structured().toString() : result.text();
        if (result.isError()) {
            return new ResearchOutcome(ResearchOutcome.Status.FAILED, NAME, reference, null, raw,
                    List.of("Option Omega reported an error for this backtest"));
        }
        JsonNode data = result.structured();
        if (data == null || !data.isObject()) {
            data = tryParse(result.text());
        }
        BacktestMetrics metrics = data == null ? BacktestMetrics.none() : metrics(data);
        List<String> reasons = metrics.empty()
                ? List.of("Completed, but no recognized figures were returned; the raw result is kept")
                : List.of("Completed by Option Omega");
        return new ResearchOutcome(ResearchOutcome.Status.COMPLETED, NAME, reference, metrics, raw, reasons);
    }

    Map<String, Object> arguments(BacktestRequest r, String reference) {
        Map<String, Object> args = new LinkedHashMap<>();
        args.put("strategy", r.strategy().name());
        args.put("underlying", r.underlying());
        args.put("startDate", r.start().toString());
        args.put("endDate", r.end().toString());
        args.put("parameters", r.parameters());
        args.put("commissionPerContract", r.commissionPerContract().toPlainString());
        args.put("slippagePerContract", r.slippagePerContract().toPlainString());
        args.put("startingCapital", r.startingCapital().toPlainString());
        args.put("requestReference", reference);
        Map<String, Object> renamed = new LinkedHashMap<>();
        args.forEach((k, v) -> renamed.put(properties.argumentNames().getOrDefault(k, k), v));
        JsonNode props = backtest.inputSchema() == null ? null : backtest.inputSchema().get("properties");
        if (props != null && props.isObject()) {
            renamed.keySet().removeIf(k -> !props.has(k));
        }
        return renamed;
    }

    private JsonNode tryParse(String text) {
        try {
            JsonNode node = json.readTree(text);
            return node != null && node.isObject() ? node : null;
        } catch (Exception e) {
            return null;
        }
    }

    private static BacktestMetrics metrics(JsonNode data) {
        BigDecimal trades = number(data, "trades");
        return new BacktestMetrics(trades == null ? null : trades.intValueExact(), number(data, "winRate"),
                number(data, "netProfit"), number(data, "maxDrawdown"), number(data, "cagr"), number(data, "sharpe"));
    }

    private static BigDecimal number(JsonNode data, String metric) {
        for (String name : METRIC_NAMES.get(metric)) {
            JsonNode v = data.get(name);
            if (v != null && v.isNumber()) {
                return v.decimalValue();
            }
        }
        return null;
    }
}
