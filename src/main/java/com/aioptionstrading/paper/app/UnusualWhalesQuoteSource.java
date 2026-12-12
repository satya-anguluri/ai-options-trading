package com.aioptionstrading.paper.app;

import com.aioptionstrading.common.MarketTime;
import com.aioptionstrading.market.OccSymbol;
import com.aioptionstrading.marketdata.OptionContractSnapshot;
import com.aioptionstrading.marketdata.SessionClose;
import com.aioptionstrading.marketdata.UnderlyingQuote;
import com.aioptionstrading.marketdata.unusualwhales.UnusualWhalesMarketData;
import com.aioptionstrading.paper.PaperQuote;
import com.aioptionstrading.paper.PaperSessionCalendar;
import com.aioptionstrading.paper.QuoteSource;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.HashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Paper trading prices from Unusual Whales. Option quotes come from the contract's expiry chain,
 * which is read once per {@code chainTtl} and shared by every contract in it, so a tick that holds
 * several contracts in one expiry costs one request. Read-only: it never sends anything to a broker.
 *
 * <p>An option is quoted only when the contract has traded on the trading day asked about. The
 * provider's quote carries no time of its own, so a contract with no trade that day could be showing an
 * old bid and ask, and a paper fill there would not be a fill anyone could have had.
 *
 * <p>An underlying's price for a moment inside the regular session, within {@code liveWindow} of now,
 * is the latest quote, and only if its tape time is inside the regular session and within
 * {@code liveWindow} of that moment. For any other moment, such as an expiration's close settled five minutes later or the next
 * morning, it is that day's regular-session close, and nothing until the provider publishes it, so an
 * after-hours move cannot change the payoff. A provider error reads as no price, and the engine neither
 * fills nor trades on a missing price.
 */
public class UnusualWhalesQuoteSource implements QuoteSource {

    private static final Logger log = LoggerFactory.getLogger(UnusualWhalesQuoteSource.class);
    private static final int CHAIN_PAGES = 2;

    private final UnusualWhalesMarketData data;
    private final Duration chainTtl;
    private final Duration liveWindow;
    private final PaperSessionCalendar calendar;
    private final Clock clock;
    private final Map<String, Cached> chains = new HashMap<>();

    public UnusualWhalesQuoteSource(UnusualWhalesMarketData data, Duration chainTtl, Duration liveWindow,
            PaperSessionCalendar calendar, Clock clock) {
        this.data = Objects.requireNonNull(data, "data");
        this.chainTtl = Objects.requireNonNull(chainTtl, "chainTtl");
        this.liveWindow = Objects.requireNonNull(liveWindow, "liveWindow");
        this.calendar = Objects.requireNonNull(calendar, "calendar");
        this.clock = Objects.requireNonNull(clock, "clock");
    }

    @Override
    public Optional<PaperQuote> option(OccSymbol contract, Instant at) {
        Map<String, OptionContractSnapshot> chain;
        try {
            chain = chain(contract.root(), contract.expiration());
        } catch (RuntimeException e) {
            log.warn("No Unusual Whales chain for {} {}: {}", contract.root(), contract.expiration(), e.getMessage());
            return Optional.empty();
        }
        OptionContractSnapshot s = chain.get(contract.compact());
        if (s == null || s.bid() == null || s.ask() == null || s.ask().signum() <= 0 || s.bid().signum() < 0
                || s.ask().compareTo(s.bid()) < 0) {
            return Optional.empty();
        }
        Instant lastTrade = s.provenance() == null ? null : s.provenance().asOf();
        if (lastTrade == null || !day(lastTrade).equals(day(at))) {
            return Optional.empty();
        }
        return Optional.of(new PaperQuote(s.bid(), s.ask(), lastTrade));
    }

    @Override
    public Optional<BigDecimal> underlying(String root, Instant at) {
        Instant now = clock.instant();
        try {
            if (calendar.isOpen(at) && !at.isBefore(now.minus(liveWindow))) {
                UnderlyingQuote q = data.quote(root);
                Instant tape = q.provenance() == null ? null : q.provenance().asOf();
                if (tape == null || !calendar.isOpen(tape)
                        || Duration.between(tape, at).abs().compareTo(liveWindow) > 0) {
                    return Optional.empty();
                }
                return Optional.ofNullable(q.last()).filter(p -> p.signum() > 0);
            }
            SessionClose close = data.regularSessionClose(root, day(at));
            return Optional.ofNullable(close).map(SessionClose::close).filter(p -> p.signum() > 0);
        } catch (RuntimeException e) {
            log.warn("No Unusual Whales price for {} at {}: {}", root, at, e.getMessage());
            return Optional.empty();
        }
    }

    private synchronized Map<String, OptionContractSnapshot> chain(String root, LocalDate expiry) {
        String key = root + "|" + expiry;
        Instant now = clock.instant();
        Cached cached = chains.get(key);
        if (cached != null && cached.readAt().plus(chainTtl).isAfter(now)) {
            return cached.contracts();
        }
        Map<String, OptionContractSnapshot> contracts = new HashMap<>();
        for (OptionContractSnapshot s : data.optionChain(root, expiry, CHAIN_PAGES).contracts()) {
            contracts.put(s.symbol().compact(), s);
        }
        chains.entrySet().removeIf(e -> e.getValue().readAt().plus(chainTtl).isBefore(now));
        chains.put(key, new Cached(now, contracts));
        return contracts;
    }

    private static LocalDate day(Instant at) {
        return at.atZone(MarketTime.ZONE).toLocalDate();
    }

    private record Cached(Instant readAt, Map<String, OptionContractSnapshot> contracts) {
    }
}
