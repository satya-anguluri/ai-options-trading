package com.aioptionstrading.marketdata.unusualwhales;

import com.aioptionstrading.marketdata.DataProvenance;
import com.aioptionstrading.marketdata.FlowAlert;
import com.aioptionstrading.marketdata.ImpliedVolatilityPoint;
import com.aioptionstrading.marketdata.UnderlyingQuote;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

/**
 * Reads what strategy evaluation needs for one underlying from Unusual Whales: price, chain, IV
 * term structure and recent flow. Read-only; it never places or changes an order.
 *
 * <p>Freshness is applied before anything reaches the signals: IV points older than
 * {@link InputFreshness#maxIvAge()} and flow alerts outside the lookback, or with no time, are
 * left out. A stale or undated price cannot be left out, so it is reported in
 * {@link Inputs#stale()} and {@link Inputs#fresh()} is false; callers should not rank on such inputs.
 */
public class UnusualWhalesStrategyInputs {

    private final UnusualWhalesMarketData marketData;
    private final WhalesSignalPolicy policy;
    private final InputFreshness freshness;
    private final Clock clock;

    public UnusualWhalesStrategyInputs(UnusualWhalesMarketData marketData, WhalesSignalPolicy policy,
            InputFreshness freshness, Clock clock) {
        this.marketData = marketData;
        this.policy = policy;
        this.freshness = freshness;
        this.clock = clock;
    }

    /**
     * About 4 to 4 + {@code maxChainPages} requests: price, chain pages, IV and flow.
     *
     * @param maxChainPages  the most pages of 500 contracts to read
     * @param flowLookback   how far back flow alerts count toward direction
     */
    public Inputs load(String ticker, int maxChainPages, Duration flowLookback) {
        return load(ticker, null, maxChainPages, flowLookback);
    }

    /**
     * The same, keeping one root's contracts, such as SPXW for SPX's weekly PM-settled options.
     *
     * @param root  the ticker's own root when null
     */
    public Inputs load(String ticker, String root, int maxChainPages, Duration flowLookback) {
        String symbol = UnusualWhalesClient.ticker(ticker);
        String chainRoot = root == null ? symbol : UnusualWhalesClient.ticker(root);
        Instant now = clock.instant();
        Instant flowCutoff = now.minus(flowLookback);
        UnderlyingQuote quote = marketData.quote(symbol);
        UnusualWhalesMarketData.OptionChain chain = marketData.optionChain(symbol, null, maxChainPages);
        List<ImpliedVolatilityPoint> iv = marketData.impliedVolatility(symbol);
        List<FlowAlert> flow = marketData.flowAlerts(List.of(symbol), flowCutoff,
                UnusualWhalesMarketData.MAX_FLOW_ALERTS);

        List<String> stale = new ArrayList<>();
        DataProvenance price = quote.provenance();
        boolean priceFresh = !price.isStaleAt(now, freshness.maxPriceAge());
        if (price.asOf() == null) {
            stale.add("The price for " + symbol + " has no tape time, so its age is unknown");
        } else if (!priceFresh) {
            stale.add("The price for " + symbol + " is " + minutes(price.ageAt(now)) + " minutes old, over the "
                    + minutes(freshness.maxPriceAge()) + " minute limit");
        }

        List<ImpliedVolatilityPoint> freshIv = iv.stream()
                .filter(p -> !p.provenance().isStaleAt(now, freshness.maxIvAge()))
                .toList();
        DataProvenance ivSource = freshIv.isEmpty() ? null : freshIv.get(0).provenance();
        int staleIv = iv.size() - freshIv.size();
        if (staleIv > 0) {
            stale.add(staleIv + " IV points were undated or older than " + freshness.maxIvAge().toDays()
                    + " days and were left out of the signals");
        }

        List<FlowAlert> recentFlow = flow.stream()
                .filter(a -> a.provenance().asOf() != null && !a.provenance().asOf().isBefore(flowCutoff))
                .toList();
        int oldFlow = flow.size() - recentFlow.size();
        if (oldFlow > 0) {
            stale.add(oldFlow + " flow alerts were undated or before the lookback and were left out of the signals");
        }

        return new Inputs(UnusualWhalesChainMapper.toChainSnapshot(quote, chain, chainRoot),
                WhalesSignals.read(symbol, freshIv, recentFlow, policy), price, priceFresh, ivSource,
                recentFlow.size(), now, stale);
    }

    /**
     * A ticker's chain, what Unusual Whales data says about it, and how fresh that data was.
     *
     * @param price       the underlying price's provenance; option quotes were received at the same load
     * @param priceFresh  false when the price is undated or older than the limit; do not rank on it then
     * @param iv          the provenance of the IV term structure used, or null when none was fresh
     * @param flowAlerts  the flow alerts counted toward direction
     * @param checkedAt   when freshness was judged
     * @param stale       why any input is stale or was left out; empty when everything was fresh
     */
    public record Inputs(UnusualWhalesChainMapper.Mapped chain, WhalesSignals signals, DataProvenance price,
            boolean priceFresh, DataProvenance iv, int flowAlerts, Instant checkedAt, List<String> stale) {

        public Inputs {
            stale = List.copyOf(stale);
        }

        /**
         * Whether evaluation can rely on these inputs: the price must be fresh. Left-out IV or flow
         * does not make them unusable, because the signals were read without it and say so.
         */
        public boolean fresh() {
            return priceFresh;
        }
    }

    private static long minutes(Duration duration) {
        return duration.toMinutes();
    }
}
