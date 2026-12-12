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
    /** The checked catalog and the tool it found, replaced whole so a run never sees half of a refresh. */
    private record Snapshot(ResearchCapabilities capabilities, McpClient.Tool backtest) {
    }

    private Snapshot snapshot;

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

    /**
     * The server's tools as it lists them, for an admin choosing the backtest tool. Runs nothing.
     * Empty while Option Omega is off.
     */
    public java.util.List<McpClient.Tool> listTools() {
        return client == null ? java.util.List.of() : client.listTools();
    }

    @Override
    public ResearchCapabilities discover() {
        return current().capabilities();
    }

    private synchronized Snapshot current() {
        Instant now = clock.instant();
        if (snapshot != null && snapshot.capabilities().verifiedAt().plus(properties.capabilityTtl()).isAfter(now)) {
            return snapshot;
        }
        if (!properties.enabled() || client == null) {
            return new Snapshot(ResearchCapabilities.unavailable(NAME, now, "Option Omega is turned off"), null);
        }
        List<McpClient.Tool> tools;
        try {
            tools = client.listTools();
        } catch (McpException e) {
            log.warn("Option Omega tool listing failed: {}", e.getMessage());
            return new Snapshot(ResearchCapabilities.unavailable(NAME, now, e.getMessage()), null);
        }
        List<String> problems = new ArrayList<>();
        McpClient.Tool backtest = null;
        String wanted = properties.backtestTool();
        List<String> unknownSources = properties.argumentNames().keySet().stream()
                .filter(k -> !ARGUMENTS.contains(k)).sorted().toList();
        if (!unknownSources.isEmpty()) {
            problems.add("Argument renames name fields this adapter does not send: " + String.join(", ", unknownSources));
        }
        if (wanted == null || wanted.isBlank()) {
            problems.add("No backtest tool is configured; choose one of the listed tools");
        } else {
            backtest = tools.stream().filter(t -> t.name().equals(wanted)).findFirst().orElse(null);
            if (backtest == null) {
                problems.add("The server does not list a tool named " + wanted);
            } else {
                problems.addAll(fit(backtest));
            }
        }
        ResearchCapabilities caps = new ResearchCapabilities(NAME, now, tools.stream().map(McpClient.Tool::name).toList(),
                problems.isEmpty() ? properties.verifiedStrategies() : java.util.Set.of(), properties.datasets(),
                properties.coverageStart(), properties.coverageEnd(), problems);
        snapshot = new Snapshot(caps, problems.isEmpty() ? backtest : null);
        return snapshot;
    }

    /**
     * Why the tool cannot run this adapter's requests faithfully: an argument it requires that is not
     * among the names actually sent, or an input that changes the result (dates, parameters, costs,
     * capital) that its schema has no place for and would be dropped.
     */
    private List<String> fit(McpClient.Tool tool) {
        List<String> problems = new ArrayList<>();
        JsonNode props = properties(tool);
        List<String> sent = ARGUMENTS.stream().map(this::sentName)
                .filter(n -> props == null || props.has(n)).toList();
        List<String> missing = tool.required().stream().filter(r -> !sent.contains(r)).toList();
        if (!missing.isEmpty()) {
            problems.add(tool.name() + " requires arguments this adapter does not send: " + String.join(", ", missing));
        }
        if (props != null) {
            List<String> dropped = RESULT_ARGUMENTS.stream().filter(a -> !props.has(sentName(a)))
                    .map(a -> sentName(a).equals(a) ? a : a + " (as " + sentName(a) + ")").toList();
            if (!dropped.isEmpty()) {
                problems.add(tool.name() + " has no argument for " + String.join(", ", dropped)
                        + ", so its results would not reflect the request");
            }
        }
        return problems;
    }

    private String sentName(String argument) {
        return properties.argumentNames().getOrDefault(argument, argument);
    }

    private static JsonNode properties(McpClient.Tool tool) {
        JsonNode props = tool.inputSchema() == null ? null : tool.inputSchema().get("properties");
        return props != null && props.isObject() ? props : null;
    }

    /** The argument names this adapter fills, before any renaming. */
    static final List<String> ARGUMENTS = List.of("strategy", "underlying", "startDate", "endDate", "parameters",
            "commissionPerContract", "slippagePerContract", "startingCapital", "requestReference");

    /** The arguments that change a backtest's result; a tool must accept every one of them. */
    static final List<String> RESULT_ARGUMENTS = ARGUMENTS.stream().filter(a -> !a.equals("requestReference")).toList();

    private static final java.util.Set<String> DONE = java.util.Set.of("completed", "complete", "done", "finished",
            "success", "succeeded");
    private static final java.util.Set<String> FAILED = java.util.Set.of("failed", "failure", "error", "errored",
            "canceled", "cancelled");

    @Override
    public ResearchOutcome run(BacktestRequest request, String reference) {
        Snapshot now = current();
        ResearchCapabilities caps = now.capabilities();
        String no = caps.unsupportedReason(request);
        if (no != null) {
            return ResearchOutcome.of(caps.usable() ? ResearchOutcome.Status.UNSUPPORTED
                    : ResearchOutcome.Status.UNAVAILABLE, NAME, reference, no);
        }
        Map<String, Object> arguments = arguments(request, reference, now.backtest());
        if (!budget.tryAcquire()) {
            return ResearchOutcome.of(ResearchOutcome.Status.UNAVAILABLE, NAME, reference,
                    "This month's Option Omega call budget is used up");
        }
        McpClient.ToolResult result;
        try {
            result = client.callTool(now.backtest().name(), arguments, reference);
        } catch (McpException e) {
            log.warn("Option Omega call {} failed: {}", reference, e.getMessage());
            return ResearchOutcome.of(e.unavailable() ? ResearchOutcome.Status.UNAVAILABLE
                    : ResearchOutcome.Status.FAILED, NAME, reference, e.getMessage());
        }
        String raw = raw(result);
        if (result.isError()) {
            return new ResearchOutcome(ResearchOutcome.Status.FAILED, NAME, reference, null, raw,
                    List.of("Option Omega reported an error for this backtest"));
        }
        JsonNode data = result.structured();
        if (data == null || !data.isObject()) {
            data = tryParse(result.text());
        }
        String state = data == null ? null : state(data);
        if (state != null && FAILED.contains(state)) {
            return new ResearchOutcome(ResearchOutcome.Status.FAILED, NAME, reference, null, raw,
                    List.of("Option Omega reported the backtest as " + state));
        }
        if (state != null && !DONE.contains(state)) {
            return new ResearchOutcome(ResearchOutcome.Status.PENDING, NAME, reference, null, raw,
                    List.of("Option Omega has not finished the backtest (status " + state
                            + "); no figures are recorded until it reports completion"));
        }
        BacktestMetrics metrics;
        try {
            metrics = data == null ? BacktestMetrics.none() : metrics(data);
        } catch (ArithmeticException e) {
            return new ResearchOutcome(ResearchOutcome.Status.FAILED, NAME, reference, null, raw,
                    List.of("Option Omega returned a trade count that is not a whole number in range; the raw result is"
                            + " kept"));
        }
        if (state == null && metrics.empty()) {
            return new ResearchOutcome(ResearchOutcome.Status.PENDING, NAME, reference, null, raw,
                    List.of("Option Omega accepted the call but neither reported the backtest finished nor returned"
                            + " recognized figures; the raw result is kept"));
        }
        List<String> reasons = metrics.empty()
                ? List.of("Completed, but no recognized figures were returned; the raw result is kept")
                : List.of("Completed by Option Omega");
        return new ResearchOutcome(ResearchOutcome.Status.COMPLETED, NAME, reference, metrics, raw, reasons);
    }

    /** Both the text and the structured output, so caveats and error explanations stay in the audit record. */
    private String raw(McpClient.ToolResult result) {
        if (result.structured() == null) {
            return result.text();
        }
        if (result.text() == null || result.text().isEmpty()) {
            return result.structured().toString();
        }
        com.fasterxml.jackson.databind.node.ObjectNode both = json.createObjectNode();
        both.put("text", result.text());
        both.set("structuredContent", result.structured());
        return both.toString();
    }

    /** The run's reported status in lower case, or {@code null} when it gives none. */
    private static String state(JsonNode data) {
        for (String name : List.of("status", "state")) {
            JsonNode v = data.get(name);
            if (v != null && v.isTextual() && !v.asText().isBlank()) {
                return v.asText().strip().toLowerCase(java.util.Locale.ROOT);
            }
        }
        return null;
    }

    Map<String, Object> arguments(BacktestRequest r, String reference, McpClient.Tool backtest) {
        Map<String, Object> args = new LinkedHashMap<>();
        args.put("strategy", r.strategy().name());
        args.put("underlying", r.underlying());
        args.put("startDate", r.start().toString());
        args.put("endDate", r.end().toString());
        args.put("parameters", r.parameters());
        args.put("commissionPerContract", r.commissionPerContract());
        args.put("slippagePerContract", r.slippagePerContract());
        args.put("startingCapital", r.startingCapital());
        args.put("requestReference", reference);
        JsonNode props = properties(backtest);
        Map<String, Object> sent = new LinkedHashMap<>();
        args.forEach((k, v) -> {
            String name = sentName(k);
            if (props != null && !props.has(name)) {
                if (RESULT_ARGUMENTS.contains(k)) {
                    // Discovery refuses such a tool; never send a request that would ignore part of itself.
                    throw new IllegalStateException(backtest.name() + " has no argument for " + k);
                }
                return;
            }
            sent.put(name, typed(v, props == null ? null : props.get(name)));
        });
        return sent;
    }

    /** Amounts go as JSON numbers when the schema declares a number, and as plain strings otherwise. */
    private static Object typed(Object value, JsonNode schema) {
        if (!(value instanceof BigDecimal amount)) {
            return value;
        }
        String type = schema == null ? "" : schema.path("type").asText("");
        if (type.equals("number")) {
            return amount;
        }
        if (type.equals("integer")) {
            return amount.stripTrailingZeros().scale() <= 0 ? amount.toBigIntegerExact() : amount.toPlainString();
        }
        return amount.toPlainString();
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
