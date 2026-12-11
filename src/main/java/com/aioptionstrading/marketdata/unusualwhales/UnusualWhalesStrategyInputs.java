package com.aioptionstrading.marketdata.unusualwhales;

import com.aioptionstrading.marketdata.FlowAlert;
import com.aioptionstrading.marketdata.ImpliedVolatilityPoint;
import com.aioptionstrading.marketdata.UnderlyingQuote;
import java.time.Clock;
import java.time.Duration;
import java.util.List;

/**
 * Reads what strategy evaluation needs for one underlying from Unusual Whales: price, chain, IV
 * term structure and recent flow. Read-only; it never places or changes an order.
 */
public class UnusualWhalesStrategyInputs {

    private final UnusualWhalesMarketData marketData;
    private final WhalesSignalPolicy policy;
    private final Clock clock;

    public UnusualWhalesStrategyInputs(UnusualWhalesMarketData marketData, WhalesSignalPolicy policy, Clock clock) {
        this.marketData = marketData;
        this.policy = policy;
        this.clock = clock;
    }

    /**
     * About 4 to 4 + {@code maxChainPages} requests: price, chain pages, IV and flow.
     *
     * @param maxChainPages  the most pages of 500 contracts to read
     * @param flowLookback   how far back flow alerts count toward direction
     */
    public Inputs load(String ticker, int maxChainPages, Duration flowLookback) {
        String symbol = UnusualWhalesClient.ticker(ticker);
        UnderlyingQuote quote = marketData.quote(symbol);
        UnusualWhalesMarketData.OptionChain chain = marketData.optionChain(symbol, null, maxChainPages);
        List<ImpliedVolatilityPoint> iv = marketData.impliedVolatility(symbol);
        List<FlowAlert> flow = marketData.flowAlerts(List.of(symbol), clock.instant().minus(flowLookback),
                UnusualWhalesMarketData.MAX_FLOW_ALERTS);
        return new Inputs(UnusualWhalesChainMapper.toChainSnapshot(quote, chain),
                WhalesSignals.read(symbol, iv, flow, policy));
    }

    /** A ticker's chain and what Unusual Whales data says about it. */
    public record Inputs(UnusualWhalesChainMapper.Mapped chain, WhalesSignals signals) {
    }
}
