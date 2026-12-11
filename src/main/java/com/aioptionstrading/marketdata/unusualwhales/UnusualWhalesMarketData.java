package com.aioptionstrading.marketdata.unusualwhales;

import static com.aioptionstrading.marketdata.unusualwhales.UwJson.date;
import static com.aioptionstrading.marketdata.unusualwhales.UwJson.decimal;
import static com.aioptionstrading.marketdata.unusualwhales.UwJson.flag;
import static com.aioptionstrading.marketdata.unusualwhales.UwJson.instant;
import static com.aioptionstrading.marketdata.unusualwhales.UwJson.strings;
import static com.aioptionstrading.marketdata.unusualwhales.UwJson.text;
import static com.aioptionstrading.marketdata.unusualwhales.UwJson.whole;

import com.aioptionstrading.market.OccSymbol;
import com.aioptionstrading.marketdata.DataProvenance;
import com.aioptionstrading.marketdata.EarningsReport;
import com.aioptionstrading.marketdata.EconomicEvent;
import com.aioptionstrading.marketdata.FlowAlert;
import com.aioptionstrading.marketdata.ImpliedVolatilityPoint;
import com.aioptionstrading.marketdata.MarketTidePoint;
import com.aioptionstrading.marketdata.NewsHeadline;
import com.aioptionstrading.marketdata.OptionContractSnapshot;
import com.aioptionstrading.marketdata.UnderlyingQuote;
import com.fasterxml.jackson.databind.JsonNode;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Unusual Whales data in the platform's own types, each tagged with its source endpoint and how
 * fresh it is. Endpoint shapes follow the provider's published documentation; see
 * {@code docs/unusual-whales.md} for what was verified and what is still a gap.
 */
public class UnusualWhalesMarketData {

    /** The provider's page size cap for option contracts. */
    static final int CONTRACT_PAGE_SIZE = 500;
    static final int MAX_FLOW_ALERTS = 200;
    static final int MAX_HEADLINES = 100;

    private static final Logger log = LoggerFactory.getLogger(UnusualWhalesMarketData.class);

    private final UnusualWhalesClient client;
    private final Clock clock;

    public UnusualWhalesMarketData(UnusualWhalesClient client, Clock clock) {
        this.client = client;
        this.clock = clock;
    }

    /** Latest price state for a stock or ETF. */
    public UnderlyingQuote quote(String ticker) {
        String symbol = UnusualWhalesClient.ticker(ticker);
        String path = "/api/stock/" + symbol + "/stock-state";
        JsonNode row = client.getData(path, Map.of());
        return new UnderlyingQuote(symbol, decimal(row, "close"), decimal(row, "open"), decimal(row, "high"),
                decimal(row, "low"), decimal(row, "prev_close"), whole(row, "total_volume"),
                text(row, "market_time"), provenance(path, instant(row, "tape_time")));
    }

    /**
     * Option contracts for a ticker with quotes, Greeks, volume and open interest.
     *
     * @param expiry   one expiry, or null for every expiry
     * @param maxPages the most pages of 500 rows to read; the result says if more were left
     */
    public OptionChain optionChain(String ticker, LocalDate expiry, int maxPages) {
        String symbol = UnusualWhalesClient.ticker(ticker);
        String path = "/api/stock/" + symbol + "/option-contracts";
        Map<String, Object> query = new LinkedHashMap<>();
        if (expiry != null) {
            query.put("expiry", expiry.toString());
        }
        UnusualWhalesClient.Paged paged = client.getAllPages(path, query, CONTRACT_PAGE_SIZE, maxPages);
        List<OptionContractSnapshot> contracts = new ArrayList<>();
        int unreadable = 0;
        for (JsonNode row : paged.items()) {
            OccSymbol contract = occ(text(row, "option_symbol"));
            if (contract == null) {
                unreadable++;
                continue;
            }
            contracts.add(new OptionContractSnapshot(contract, decimal(row, "nbbo_bid"), decimal(row, "nbbo_ask"),
                    decimal(row, "last_price"), decimal(row, "implied_volatility"), decimal(row, "delta"),
                    decimal(row, "gamma"), decimal(row, "theta"), decimal(row, "vega"), decimal(row, "rho"),
                    whole(row, "volume"), whole(row, "open_interest"), whole(row, "prev_oi"),
                    decimal(row, "total_premium"), provenance(path, instant(row, "last_tape_time"))));
        }
        if (unreadable > 0) {
            log.warn("Skipped {} option rows from {} with unreadable symbols", unreadable, path);
        }
        return new OptionChain(symbol, List.copyOf(contracts), paged.complete(), unreadable);
    }

    /** A ticker's option contracts. {@code complete} is false when paging stopped early. */
    public record OptionChain(String ticker, List<OptionContractSnapshot> contracts, boolean complete,
            int skippedRows) {
    }

    /** Implied volatility at standard horizons, with its percentile and expected move. */
    public List<ImpliedVolatilityPoint> impliedVolatility(String ticker) {
        String symbol = UnusualWhalesClient.ticker(ticker);
        String path = "/api/stock/" + symbol + "/interpolated-iv";
        List<ImpliedVolatilityPoint> points = new ArrayList<>();
        for (JsonNode row : rows(client.getData(path, Map.of()))) {
            Long days = whole(row, "days");
            if (days == null) {
                continue;
            }
            LocalDate tradingDate = date(row, "date");
            points.add(new ImpliedVolatilityPoint(symbol, tradingDate, days.intValue(), decimal(row, "volatility"),
                    decimal(row, "implied_move_perc"), decimal(row, "percentile"),
                    provenance(path, endOfDay(tradingDate))));
        }
        return points;
    }

    /**
     * Unusual options activity alerts, newest first, without duplicates.
     *
     * @param tickers    tickers to include, or empty for all
     * @param newerThan  only alerts after this time, or null for the provider's default window
     * @param limit      1 to 200
     */
    public List<FlowAlert> flowAlerts(List<String> tickers, Instant newerThan, int limit) {
        String path = "/api/option-trades/flow-alerts";
        Map<String, Object> query = new LinkedHashMap<>();
        if (tickers != null && !tickers.isEmpty()) {
            query.put("ticker_symbol", String.join(",", tickers.stream().map(UnusualWhalesClient::ticker).toList()));
        }
        if (newerThan != null) {
            query.put("newer_than", newerThan.toString());
        }
        query.put("limit", Math.max(1, Math.min(MAX_FLOW_ALERTS, limit)));
        Set<String> seen = new LinkedHashSet<>();
        List<FlowAlert> alerts = new ArrayList<>();
        for (JsonNode row : rows(client.getData(path, query))) {
            FlowAlert alert = flowAlert(row, path, false);
            if (alert != null && seen.add(alert.key())) {
                alerts.add(alert);
            }
        }
        return alerts;
    }

    /** Builds a flow alert from a REST row or a stream message; returns null if the contract is unreadable. */
    FlowAlert flowAlert(JsonNode row, String source, boolean streamed) {
        OccSymbol contract = occ(text(row, "option_chain"));
        if (contract == null) {
            return null;
        }
        Instant at = streamed ? firstNonNull(instant(row, "executed_at"), instant(row, "end_time"))
                : instant(row, "created_at");
        String key = text(row, "id");
        if (key == null) {
            key = contract.compact() + "|" + (at == null ? "?" : at.toEpochMilli()) + "|" + text(row, "total_size");
        }
        String rule = firstNonNull(text(row, "alert_rule"), text(row, "rule_name"));
        return new FlowAlert(key, text(row, "ticker"), contract, rule, decimal(row, "total_premium"),
                decimal(row, "total_ask_side_prem"), decimal(row, "total_bid_side_prem"), whole(row, "total_size"),
                whole(row, "volume"), whole(row, "open_interest"), decimal(row, "underlying_price"),
                flag(row, "has_sweep"), provenance(source, at));
    }

    /** Market-wide net premium by interval for a trading date (today when null). */
    public List<MarketTidePoint> marketTide(LocalDate tradingDate) {
        String path = "/api/market/market-tide";
        Map<String, Object> query = tradingDate == null ? Map.of() : Map.of("date", tradingDate.toString());
        List<MarketTidePoint> points = new ArrayList<>();
        for (JsonNode row : rows(client.getData(path, query))) {
            points.add(new MarketTidePoint(decimal(row, "net_call_premium"), decimal(row, "net_put_premium"),
                    whole(row, "net_volume"), provenance(path, instant(row, "timestamp"))));
        }
        return points;
    }

    /** Recent headlines, optionally for one ticker. */
    public List<NewsHeadline> news(String ticker, int limit) {
        String path = "/api/news/headlines";
        Map<String, Object> query = new LinkedHashMap<>();
        if (ticker != null) {
            query.put("ticker", UnusualWhalesClient.ticker(ticker));
        }
        query.put("limit", Math.max(1, Math.min(MAX_HEADLINES, limit)));
        List<NewsHeadline> headlines = new ArrayList<>();
        for (JsonNode row : rows(client.getData(path, query))) {
            String headline = text(row, "headline");
            if (headline == null) {
                continue;
            }
            headlines.add(new NewsHeadline(headline, text(row, "source"), strings(row, "tickers"),
                    flag(row, "is_major"), text(row, "sentiment"), provenance(path, instant(row, "created_at"))));
        }
        return headlines;
    }

    /** A ticker's past and upcoming earnings reports. */
    public List<EarningsReport> earnings(String ticker) {
        String symbol = UnusualWhalesClient.ticker(ticker);
        String path = "/api/earnings/" + symbol;
        List<EarningsReport> reports = new ArrayList<>();
        for (JsonNode row : rows(client.getData(path, Map.of()))) {
            LocalDate reportDate = date(row, "report_date");
            if (reportDate == null) {
                continue;
            }
            reports.add(new EarningsReport(symbol, reportDate, text(row, "report_time"),
                    "company".equals(text(row, "source")), decimal(row, "actual_eps"),
                    decimal(row, "street_mean_est"), decimal(row, "expected_move_perc"),
                    decimal(row, "post_earnings_move_1d"), provenance(path, null)));
        }
        return reports;
    }

    /** Upcoming economic reports, FOMC meetings and Fed speakers. */
    public List<EconomicEvent> economicCalendar() {
        String path = "/api/market/economic-calendar";
        List<EconomicEvent> events = new ArrayList<>();
        for (JsonNode row : rows(client.getData(path, Map.of()))) {
            String name = text(row, "event");
            if (name == null) {
                continue;
            }
            events.add(new EconomicEvent(name, text(row, "type"), instant(row, "time"), text(row, "reported_period"),
                    text(row, "forecast"), text(row, "prev"), provenance(path, null)));
        }
        return events;
    }

    private DataProvenance provenance(String endpoint, Instant asOf) {
        return new DataProvenance(UnusualWhalesClient.PROVIDER, endpoint, asOf, clock.instant());
    }

    private static Iterable<JsonNode> rows(JsonNode data) {
        return data.isArray() ? data : List.of();
    }

    private static OccSymbol occ(String symbol) {
        if (symbol == null) {
            return null;
        }
        try {
            return OccSymbol.parse(symbol);
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    /** Daily values are true as of the close; 4 p.m. New York is an upper bound. */
    private static Instant endOfDay(LocalDate tradingDate) {
        return tradingDate == null ? null
                : tradingDate.atTime(16, 0).atZone(com.aioptionstrading.common.MarketTime.ZONE).toInstant();
    }

    @SafeVarargs
    private static <T> T firstNonNull(T... values) {
        for (T value : values) {
            if (value != null) {
                return value;
            }
        }
        return null;
    }
}
