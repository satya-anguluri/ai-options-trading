package com.aioptionstrading.intelligence;

import com.aioptionstrading.intelligence.discovery.RankedUniverse;
import com.aioptionstrading.intelligence.discovery.UniverseCandidate;
import com.aioptionstrading.intelligence.discovery.UniverseRanker;
import com.aioptionstrading.marketdata.DataProvenance;
import com.aioptionstrading.marketdata.EarningsReport;
import com.aioptionstrading.marketdata.EconomicEvent;
import com.aioptionstrading.marketdata.FlowAlert;
import com.aioptionstrading.marketdata.ImpliedVolatilityPoint;
import com.aioptionstrading.marketdata.MarketTidePoint;
import com.aioptionstrading.marketdata.NewsHeadline;
import com.aioptionstrading.marketdata.OptionContractSnapshot;
import com.aioptionstrading.marketdata.UnderlyingQuote;
import com.aioptionstrading.marketdata.unusualwhales.UnusualWhalesMarketData;
import com.aioptionstrading.marketdata.unusualwhales.WhalesSignalPolicy;
import com.aioptionstrading.marketdata.unusualwhales.WhalesSignals;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Gathers a snapshot from Unusual Whales. The candidate pool is the configured seed list plus every
 * ticker with recent flow alerts, so the universe follows what is active instead of a fixed list.
 * Each pool ticker costs two requests (price and one page of the chain); each ranked ticker costs
 * three more (IV, news, earnings), so the pool size bounds the request budget used per report.
 */
public final class UnusualWhalesIntelligenceSource {

    private static final Logger log = LoggerFactory.getLogger(UnusualWhalesIntelligenceSource.class);
    private static final String PROVIDER = "unusual_whales";

    /** @param etfs seed tickers that are ETFs, so they are labelled as such */
    public record Settings(List<String> seeds, Set<String> etfs, int poolSize, Duration flowLookback, int newsPerTicker) {
        public Settings {
            seeds = seeds.stream().map(s -> s.trim().toUpperCase()).filter(s -> !s.isEmpty()).distinct().toList();
            etfs = etfs.stream().map(s -> s.trim().toUpperCase()).collect(Collectors.toUnmodifiableSet());
            if (poolSize < 1 || newsPerTicker < 0) {
                throw new IllegalArgumentException("poolSize must be positive and newsPerTicker non-negative");
            }
        }
    }

    public record Collected(IntelligenceSnapshot snapshot, RankedUniverse universe, Map<String, TickerInputs> inputs) {
    }

    private final UnusualWhalesMarketData data;
    private final UniverseRanker ranker;
    private final WhalesSignalPolicy signals;
    private final Settings settings;
    private final Clock clock;

    public UnusualWhalesIntelligenceSource(UnusualWhalesMarketData data, UniverseRanker ranker,
            WhalesSignalPolicy signals, Settings settings, Clock clock) {
        this.data = data;
        this.ranker = ranker;
        this.signals = signals;
        this.settings = settings;
        this.clock = clock;
    }

    public Collected collect(IntelligencePhase phase, LocalDate tradingDate) {
        Instant started = clock.instant();
        List<EvidenceItem> items = new ArrayList<>();
        List<FlowAlert> flow = safe("flow alerts", () -> data.flowAlerts(List.of(),
                started.minus(settings.flowLookback()), 200), List.of());

        Map<String, Long> alertsByTicker = flow.stream().filter(a -> a.ticker() != null)
                .collect(Collectors.groupingBy(a -> a.ticker().toUpperCase(), TreeMap::new, Collectors.counting()));
        Set<String> pool = new LinkedHashSet<>(settings.seeds());
        alertsByTicker.entrySet().stream()
                .sorted(Map.Entry.<String, Long>comparingByValue().reversed().thenComparing(Map.Entry.comparingByKey()))
                .forEach(e -> pool.add(e.getKey()));

        List<UniverseCandidate> candidates = new ArrayList<>();
        Map<String, UnderlyingQuote> quotes = new LinkedHashMap<>();
        for (String ticker : pool.stream().limit(settings.poolSize()).toList()) {
            UnderlyingQuote quote = safe("quote " + ticker, () -> data.quote(ticker), null);
            if (quote == null) {
                continue;
            }
            quotes.put(ticker, quote);
            UnusualWhalesMarketData.OptionChain chain = safe("chain " + ticker, () -> data.optionChain(ticker, null, 1),
                    null);
            candidates.add(candidate(ticker, quote, chain, alertsByTicker.getOrDefault(ticker, 0L).intValue()));
        }
        RankedUniverse universe = ranker.rank(candidates, started);

        Map<String, TickerInputs> inputs = new LinkedHashMap<>();
        for (String ticker : universe.tickers()) {
            UnderlyingQuote quote = quotes.get(ticker);
            items.add(new EvidenceItem(ticker + ":quote", EvidenceItem.Category.QUOTE, ticker,
                    "Last " + plain(quote.last()) + ", previous close " + plain(quote.previousClose()) + ", volume "
                            + quote.totalVolume() + ", session " + quote.session(),
                    quote.provenance()));
            List<ImpliedVolatilityPoint> iv = safe("IV " + ticker, () -> data.impliedVolatility(ticker), List.of());
            for (ImpliedVolatilityPoint p : iv) {
                items.add(new EvidenceItem(ticker + ":iv:" + p.days(), EvidenceItem.Category.IV, ticker,
                        p.days() + "-day IV " + plain(p.impliedVolatility()) + ", implied move " + plain(p.impliedMove())
                                + ", percentile " + plain(p.percentile()),
                        p.provenance()));
            }
            List<FlowAlert> tickerFlow = flow.stream().filter(a -> ticker.equalsIgnoreCase(a.ticker())).toList();
            for (FlowAlert a : tickerFlow) {
                items.add(new EvidenceItem(ticker + ":flow:" + shortHash(a.key()), EvidenceItem.Category.FLOW, ticker,
                        (a.contract() == null ? "contract unknown" : a.contract().toString()) + ", rule " + a.rule()
                                + ", premium " + plain(a.premium()) + " (ask " + plain(a.askSidePremium()) + ", bid "
                                + plain(a.bidSidePremium()) + ")" + (a.sweep() ? ", sweep" : ""),
                        a.provenance()));
            }
            if (settings.newsPerTicker() > 0) {
                for (NewsHeadline n : safe("news " + ticker, () -> data.news(ticker, settings.newsPerTicker()),
                        List.<NewsHeadline>of())) {
                    items.add(new EvidenceItem(ticker + ":news:" + shortHash(n.headline() + n.provenance().asOf()),
                            EvidenceItem.Category.NEWS, ticker,
                            n.headline() + " (" + n.source() + (n.major() ? ", major" : "") + ")", n.provenance()));
                }
            }
            for (EarningsReport e : safe("earnings " + ticker, () -> data.earnings(ticker), List.<EarningsReport>of())) {
                if (e.reportDate() != null && !e.reportDate().isBefore(tradingDate.minusDays(7))
                        && !e.reportDate().isAfter(tradingDate.plusDays(30))) {
                    items.add(new EvidenceItem(ticker + ":earnings:" + e.reportDate(), EvidenceItem.Category.EARNINGS,
                            ticker, "Earnings " + e.reportDate() + " " + e.timing() + (e.dateConfirmed() ? ", confirmed"
                                    : ", estimated") + ", expected move " + plain(e.expectedMovePct()),
                            e.provenance()));
                }
            }
            WhalesSignals read = WhalesSignals.read(ticker, iv, tickerFlow, signals);
            inputs.put(ticker, new TickerInputs(ticker, read.regime(), read.evidence(), quote.last()));
        }
        for (EconomicEvent e : safe("economic calendar", data::economicCalendar, List.<EconomicEvent>of())) {
            if (e.startsAt() != null && !e.startsAt().isBefore(started.minus(Duration.ofDays(1)))
                    && e.startsAt().isBefore(started.plus(Duration.ofDays(7)))) {
                items.add(new EvidenceItem("event:" + shortHash(e.name() + e.startsAt()),
                        EvidenceItem.Category.ECONOMIC_EVENT, null,
                        e.name() + " at " + e.startsAt() + ", forecast " + e.forecast() + ", previous " + e.previous(),
                        e.provenance()));
            }
        }
        List<MarketTidePoint> tide = safe("market tide", () -> data.marketTide(tradingDate), List.<MarketTidePoint>of());
        tide.stream().max(Comparator.comparing(t -> t.provenance().ageAt(started).negated()))
                .ifPresent(t -> items.add(new EvidenceItem("market:tide", EvidenceItem.Category.MARKET_TIDE, null,
                        "Net call premium " + plain(t.netCallPremium()) + ", net put premium " + plain(t.netPutPremium()),
                        t.provenance())));

        Instant taken = clock.instant();
        List<EvidenceItem> known = items.stream().filter(i -> !i.provenance().receivedAt().isAfter(taken)).toList();
        return new Collected(new IntelligenceSnapshot(phase, tradingDate, taken, known), universe, inputs);
    }

    private UniverseCandidate candidate(String ticker, UnderlyingQuote quote, UnusualWhalesMarketData.OptionChain chain,
            int alerts) {
        Long volume = null;
        Long oi = null;
        BigDecimal spread = null;
        if (chain != null && !chain.contracts().isEmpty()) {
            long v = 0;
            long o = 0;
            List<BigDecimal> spreads = new ArrayList<>();
            for (OptionContractSnapshot c : chain.contracts()) {
                v += c.volume() == null ? 0 : c.volume();
                o += c.openInterest() == null ? 0 : c.openInterest();
                if (nearTheMoney(c, quote.last()) && c.bid() != null && c.ask() != null && c.bid().signum() > 0
                        && c.ask().compareTo(c.bid()) >= 0) {
                    BigDecimal mid = c.bid().add(c.ask()).divide(BigDecimal.TWO, 6, RoundingMode.HALF_UP);
                    spreads.add(c.ask().subtract(c.bid()).divide(mid, 6, RoundingMode.HALF_UP));
                }
            }
            volume = v;
            oi = o;
            if (!spreads.isEmpty()) {
                spreads.sort(Comparator.naturalOrder());
                spread = spreads.get(spreads.size() / 2);
            }
        }
        UniverseCandidate.Kind kind = settings.etfs().contains(ticker) ? UniverseCandidate.Kind.ETF
                : UniverseCandidate.Kind.STOCK;
        DataProvenance provenance = quote.provenance();
        return new UniverseCandidate(ticker, kind, quote.totalVolume(), volume, oi, spread, alerts, provenance);
    }

    private static boolean nearTheMoney(OptionContractSnapshot c, BigDecimal last) {
        if (c.delta() != null) {
            double d = Math.abs(c.delta().doubleValue());
            return d >= 0.3 && d <= 0.7;
        }
        if (last == null || last.signum() <= 0 || c.symbol() == null) {
            return false;
        }
        BigDecimal distance = c.symbol().strike().subtract(last).abs().divide(last, 6, RoundingMode.HALF_UP);
        return distance.compareTo(new BigDecimal("0.05")) <= 0;
    }

    private static <T> T safe(String what, java.util.function.Supplier<T> call, T fallback) {
        try {
            T value = call.get();
            return value == null ? fallback : value;
        } catch (RuntimeException e) {
            log.warn("Could not read {} for intelligence: {}", what, e.getClass().getSimpleName());
            return fallback;
        }
    }

    private static String plain(BigDecimal v) {
        return v == null ? "unknown" : v.stripTrailingZeros().toPlainString();
    }

    private static String shortHash(String s) {
        try {
            byte[] h = MessageDigest.getInstance("SHA-256").digest(String.valueOf(s).getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(h, 0, 6);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
