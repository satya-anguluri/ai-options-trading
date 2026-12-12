package com.aioptionstrading.marketdata.unusualwhales;

import static com.aioptionstrading.marketdata.unusualwhales.UwJson.date;
import static com.aioptionstrading.marketdata.unusualwhales.UwJson.decimal;
import static com.aioptionstrading.marketdata.unusualwhales.UwJson.flag;
import static com.aioptionstrading.marketdata.unusualwhales.UwJson.instant;
import static com.aioptionstrading.marketdata.unusualwhales.UwJson.strings;
import static com.aioptionstrading.marketdata.unusualwhales.UwJson.text;
import static com.aioptionstrading.marketdata.unusualwhales.UwJson.whole;

import com.aioptionstrading.market.OccSymbol;
import com.aioptionstrading.market.OptionRight;
import com.aioptionstrading.marketdata.CompanyFinancials;
import com.aioptionstrading.marketdata.CompanyFinancials.BalanceSheet;
import com.aioptionstrading.marketdata.CompanyFinancials.CashFlowStatement;
import com.aioptionstrading.marketdata.CompanyFinancials.IncomeStatement;
import com.aioptionstrading.marketdata.CompanyFinancials.Period;
import com.aioptionstrading.marketdata.CompanyFinancials.ReportedEarnings;
import com.aioptionstrading.marketdata.DataProvenance;
import com.aioptionstrading.marketdata.EarningsReport;
import com.aioptionstrading.marketdata.EconomicEvent;
import com.aioptionstrading.marketdata.FlowAlert;
import com.aioptionstrading.marketdata.GreekExposure;
import com.aioptionstrading.marketdata.ImpliedVolatilityPoint;
import com.aioptionstrading.marketdata.MarketTidePoint;
import com.aioptionstrading.marketdata.NewsHeadline;
import com.aioptionstrading.marketdata.OptionContractSnapshot;
import com.aioptionstrading.marketdata.SessionClose;
import com.aioptionstrading.marketdata.StrikeExposure;
import com.aioptionstrading.marketdata.UnderlyingQuote;
import com.fasterxml.jackson.databind.JsonNode;
import java.time.Clock;
import java.time.Instant;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;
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
    /** The provider's page size cap for exposures by strike. */
    static final int EXPOSURE_PAGE_SIZE = 500;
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
     * The regular-session close for one trading date, from the daily candle whose session is
     * {@code r}. Returns {@code null} when the provider has no regular-session candle for that date,
     * for example on a holiday or before the session has closed.
     */
    public SessionClose regularSessionClose(String ticker, LocalDate tradingDate) {
        String symbol = UnusualWhalesClient.ticker(ticker);
        String path = "/api/stock/" + symbol + "/ohlc/1d";
        Map<String, Object> query = new LinkedHashMap<>();
        query.put("end_date", tradingDate.toString());
        query.put("timeframe", "5D");
        for (JsonNode row : rows(client.getData(path, query))) {
            if (tradingDate.equals(date(row, "date")) && "r".equals(text(row, "market_time"))) {
                return new SessionClose(symbol, tradingDate, decimal(row, "close"),
                        provenance(path, endOfDay(tradingDate)));
            }
        }
        return null;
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
                    null, null, whole(row, "volume"), whole(row, "open_interest"), whole(row, "prev_oi"),
                    decimal(row, "total_premium"), provenance(path, instant(row, "last_tape_time")), null));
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

    /**
     * The same chain as {@link #optionChain} for one expiry, with each contract's charm and vanna
     * joined in from the per-strike Greeks endpoint. Rows are matched by option symbol where the
     * provider sends one, and otherwise by strike and side. Contracts with no match keep null
     * charm and vanna. Joined values carry their own provenance, dated by the Greeks row's market
     * date, because they are calculated separately from the contract's quote.
     */
    public OptionChain optionChainWithCharmAndVanna(String ticker, LocalDate expiry, int maxPages) {
        Objects.requireNonNull(expiry, "charm and vanna are read one expiry at a time");
        OptionChain chain = optionChain(ticker, expiry, maxPages);
        SecondOrderGreeks greeks = charmAndVanna(chain.ticker(), expiry);
        List<OptionContractSnapshot> joined = new ArrayList<>(chain.contracts().size());
        int unmatched = 0;
        for (OptionContractSnapshot contract : chain.contracts()) {
            CharmVanna match = greeks.bySymbol().get(contract.symbol());
            if (match == null) {
                match = greeks.byStrike().get(new StrikeSide(contract.symbol().right(),
                        contract.symbol().strike().stripTrailingZeros()));
            }
            if (match == null) {
                unmatched++;
                joined.add(contract);
            } else {
                joined.add(contract.withCharmAndVanna(match.charm(), match.vanna(), match.provenance()));
            }
        }
        if (unmatched > 0) {
            log.info("{} of {} {} contracts expiring {} had no charm or vanna", unmatched, joined.size(),
                    chain.ticker(), expiry);
        }
        return new OptionChain(chain.ticker(), List.copyOf(joined), chain.complete(), chain.skippedRows());
    }

    private record CharmVanna(BigDecimal charm, BigDecimal vanna, DataProvenance provenance) {
    }

    private record StrikeSide(OptionRight right, BigDecimal strike) {
    }

    private record SecondOrderGreeks(Map<OccSymbol, CharmVanna> bySymbol, Map<StrikeSide, CharmVanna> byStrike) {
    }

    /** Charm and vanna for one expiry, keyed by option symbol and, for rows without one, by strike and side. */
    private SecondOrderGreeks charmAndVanna(String symbol, LocalDate expiry) {
        String path = "/api/stock/" + symbol + "/greeks";
        Map<OccSymbol, CharmVanna> bySymbol = new HashMap<>();
        Map<StrikeSide, CharmVanna> byStrike = new HashMap<>();
        for (JsonNode row : rows(client.getData(path, Map.of("expiry", expiry.toString())))) {
            LocalDate rowExpiry = date(row, "expiry");
            if (rowExpiry != null && !rowExpiry.equals(expiry)) {
                continue;
            }
            DataProvenance source = provenance(path, endOfDay(date(row, "date")));
            BigDecimal strike = decimal(row, "strike");
            for (OptionRight right : OptionRight.values()) {
                String side = right == OptionRight.CALL ? "call" : "put";
                CharmVanna values = new CharmVanna(decimal(row, side + "_charm"), decimal(row, side + "_vanna"),
                        source);
                String sent = text(row, side + "_option_symbol");
                OccSymbol contract = occ(sent);
                if (contract != null) {
                    if (expiry.equals(contract.expiration())) {
                        bySymbol.put(contract, values);
                    }
                } else if (sent == null && strike != null && strike.signum() > 0) {
                    byStrike.put(new StrikeSide(right, strike.stripTrailingZeros()), values);
                }
            }
        }
        return new SecondOrderGreeks(bySymbol, byStrike);
    }

    /**
     * Market makers' gamma, delta, charm and vanna exposure at every strike of a ticker, in
     * ascending strike order. Reads pages of 500 until an empty page, as the provider asks, so a
     * wide chain is complete only when {@code complete} is true.
     *
     * @param tradingDate the market date, or null for the latest
     * @param maxPages    the most pages to read
     */
    public ExposureProfile greekExposureByStrike(String ticker, LocalDate tradingDate, int maxPages) {
        String symbol = UnusualWhalesClient.ticker(ticker);
        String path = "/api/stock/" + symbol + "/spot-exposures/strike";
        Map<String, Object> query = new LinkedHashMap<>();
        if (tradingDate != null) {
            query.put("date", tradingDate.toString());
        }
        UnusualWhalesClient.Paged paged = client.getAllPages(path, query, EXPOSURE_PAGE_SIZE, maxPages,
                UnusualWhalesClient.PageEnd.EMPTY_PAGE);
        List<StrikeExposure> strikes = new ArrayList<>();
        int unreadable = 0;
        for (JsonNode row : paged.items()) {
            BigDecimal strike = decimal(row, "strike");
            if (strike == null) {
                unreadable++;
                continue;
            }
            strikes.add(new StrikeExposure(symbol, strike, decimal(row, "price"), exposure(row, "gamma"),
                    exposure(row, "delta"), exposure(row, "charm"), exposure(row, "vanna"),
                    provenance(path, instant(row, "time"))));
        }
        if (unreadable > 0) {
            log.warn("Skipped {} exposure rows from {} without a strike", unreadable, path);
        }
        strikes.sort(Comparator.comparing(StrikeExposure::strike));
        return new ExposureProfile(symbol, tradingDate, List.copyOf(strikes), paged.complete(), unreadable);
    }

    /**
     * Greek exposure by strike for one ticker and date. {@code complete} is false when paging stopped
     * at the page cap, which leaves the totals short.
     *
     * @param tradingDate the date asked for, or null when the provider's latest was used
     */
    public record ExposureProfile(String ticker, LocalDate tradingDate, List<StrikeExposure> strikes,
            boolean complete, int skippedRows) {

        /** Net gamma exposure by open interest across the strikes that report both sides. */
        public BigDecimal totalGammaByOpenInterest() {
            return total(strike -> strike.gamma().byOpenInterest());
        }

        /** Net gamma exposure by volume across the strikes that report both sides. */
        public BigDecimal totalGammaByVolume() {
            return total(strike -> strike.gamma().byVolume());
        }

        private BigDecimal total(Function<StrikeExposure, BigDecimal> value) {
            BigDecimal sum = null;
            for (StrikeExposure strike : strikes) {
                BigDecimal part = value.apply(strike);
                if (part != null) {
                    sum = sum == null ? part : sum.add(part);
                }
            }
            return sum;
        }
    }

    private static GreekExposure exposure(JsonNode row, String greek) {
        return new GreekExposure(decimal(row, "call_" + greek + "_oi"), decimal(row, "put_" + greek + "_oi"),
                decimal(row, "call_" + greek + "_vol"), decimal(row, "put_" + greek + "_vol"),
                decimal(row, "call_" + greek + "_ask"), decimal(row, "call_" + greek + "_bid"),
                decimal(row, "put_" + greek + "_ask"), decimal(row, "put_" + greek + "_bid"));
    }

    /** A company's income statements, balance sheets, cash flows and earnings, newest first. */
    public CompanyFinancials financials(String ticker) {
        String symbol = UnusualWhalesClient.ticker(ticker);
        String path = "/api/stock/" + symbol + "/financials";
        JsonNode data = client.getData(path, Map.of());
        List<IncomeStatement> income = statements(data, "income_statements", row -> new IncomeStatement(
                date(row, "fiscal_date_ending"), Period.of(text(row, "report_type")), text(row, "reported_currency"),
                decimal(row, "total_revenue"), decimal(row, "gross_profit"), decimal(row, "operating_income"),
                decimal(row, "net_income"), decimal(row, "ebitda")), IncomeStatement::fiscalPeriodEnd);
        List<BalanceSheet> balance = statements(data, "balance_sheets", row -> new BalanceSheet(
                date(row, "fiscal_date_ending"), Period.of(text(row, "report_type")), text(row, "reported_currency"),
                decimal(row, "total_assets"), decimal(row, "total_liabilities"),
                decimal(row, "total_shareholder_equity"), decimal(row, "cash_and_cash_equivalents"),
                decimal(row, "long_term_debt"), decimal(row, "common_stock_shares_outstanding")),
                BalanceSheet::fiscalPeriodEnd);
        List<CashFlowStatement> cash = statements(data, "cash_flows", row -> new CashFlowStatement(
                date(row, "fiscal_date_ending"), Period.of(text(row, "report_type")), text(row, "reported_currency"),
                decimal(row, "operating_cashflow"), decimal(row, "capital_expenditures"),
                decimal(row, "dividend_payout")), CashFlowStatement::fiscalPeriodEnd);
        List<ReportedEarnings> earnings = statements(data, "earnings", row -> new ReportedEarnings(
                date(row, "fiscal_date_ending"), Period.of(text(row, "report_type")), date(row, "report_date"),
                decimal(row, "reported_eps"), decimal(row, "estimated_eps"), decimal(row, "surprise"),
                decimal(row, "surprise_percentage")), ReportedEarnings::fiscalPeriodEnd);
        return new CompanyFinancials(symbol, income, balance, cash, earnings, provenance(path, null));
    }

    /** Rows of one statement list that carry a period end, newest first. */
    private static <T> List<T> statements(JsonNode data, String field, Function<JsonNode, T> read,
            Function<T, LocalDate> periodEnd) {
        List<T> out = new ArrayList<>();
        JsonNode list = data == null ? null : data.get(field);
        if (list != null && list.isArray()) {
            for (JsonNode row : list) {
                T statement = read.apply(row);
                if (periodEnd.apply(statement) != null) {
                    out.add(statement);
                }
            }
        }
        out.sort(Comparator.comparing(periodEnd).reversed());
        return List.copyOf(out);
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
        return flowAlert(row, streamed, at -> provenance(source, at));
    }

    /** The same, dated by {@code provenance} from the alert's own time. */
    static FlowAlert flowAlert(JsonNode row, boolean streamed,
            java.util.function.Function<Instant, DataProvenance> provenance) {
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
                flag(row, "has_sweep"), provenance.apply(at));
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

    static OccSymbol occ(String symbol) {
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
    static Instant endOfDay(LocalDate tradingDate) {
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
