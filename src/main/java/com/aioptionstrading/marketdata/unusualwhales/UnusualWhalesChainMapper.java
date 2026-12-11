package com.aioptionstrading.marketdata.unusualwhales;

import com.aioptionstrading.common.MarketTime;
import com.aioptionstrading.marketdata.OptionContractSnapshot;
import com.aioptionstrading.marketdata.UnderlyingQuote;
import com.aioptionstrading.strategy.evaluation.ChainSnapshot;
import com.aioptionstrading.strategy.evaluation.OptionQuote;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

/**
 * Turns an Unusual Whales quote and option chain into the {@link ChainSnapshot} that candidate
 * generation reads. Only contracts with a usable two-sided quote on one root are kept; the rest
 * are counted so a thin chain is visible rather than silently small.
 *
 * <p>One root at a time, because roots on the same underlying can settle differently: SPX
 * monthlies settle on the morning's opening prints, SPXW on the afternoon close. Candidate
 * generation pairs legs by expiry and strike alone and the payoff model assumes one settlement
 * price per date, so mixing them could understate a spread's maximum loss.
 */
public final class UnusualWhalesChainMapper {

    /** Standard equity and index options cover 100 shares. */
    static final int MULTIPLIER = 100;

    private UnusualWhalesChainMapper() {
    }

    /** The chain on the ticker's own root, such as SPX for SPX. */
    public static Mapped toChainSnapshot(UnderlyingQuote quote, UnusualWhalesMarketData.OptionChain chain) {
        return toChainSnapshot(quote, chain, quote.ticker());
    }

    /**
     * @param quote the underlying's price state; its last price must be known
     * @param chain the ticker's contracts
     * @param root  the one root to keep: the ticker, or its weekly root such as SPXW for SPX
     * @throws IllegalArgumentException when the quote has no last price, since nothing can be
     *                                  modeled, or the root is neither of those
     */
    public static Mapped toChainSnapshot(UnderlyingQuote quote, UnusualWhalesMarketData.OptionChain chain,
            String root) {
        if (quote.last() == null || quote.last().signum() <= 0) {
            throw new IllegalArgumentException("No usable price for " + quote.ticker());
        }
        if (root == null || !standardRoot(quote.ticker(), root)) {
            throw new IllegalArgumentException(root + " is not a standard root for " + quote.ticker());
        }
        Instant asOf = quote.provenance().asOf();
        boolean priceTimeKnown = asOf != null;
        if (!priceTimeKnown) {
            asOf = quote.provenance().receivedAt();
        }
        List<OptionQuote> options = new ArrayList<>();
        int noQuote = 0;
        int otherRoot = 0;
        for (OptionContractSnapshot contract : chain.contracts()) {
            if (!root.equals(contract.symbol().root())) {
                otherRoot++;
                continue;
            }
            if (!twoSided(contract.bid(), contract.ask())) {
                noQuote++;
                continue;
            }
            options.add(new OptionQuote(contract.symbol(), contract.bid(), contract.ask(),
                    contract.impliedVolatility(), contract.delta(), contract.gamma(), contract.theta(),
                    contract.vega(), orZero(contract.volume()), orZero(contract.openInterest()), MULTIPLIER));
        }
        ChainSnapshot snapshot = new ChainSnapshot(quote.ticker(), quote.last(), asOf,
                asOf.atZone(MarketTime.ZONE).toLocalDate(), options);
        return new Mapped(snapshot, priceTimeKnown, noQuote, otherRoot, chain.skippedRows(), chain.complete());
    }

    /**
     * A mapped chain and what was left out of it.
     *
     * @param priceTimeKnown  false when the provider gave no time for the price, so {@code asOf} is
     *                        when it was received instead
     * @param withoutQuote    contracts dropped for a missing, zero, negative or crossed bid and ask
     * @param otherRoot       contracts on any other root: the other settlement family, or an adjusted
     *                        root whose deliverable may not be 100 shares
     * @param unreadable      provider rows whose symbol could not be read
     * @param chainComplete   false when paging stopped before the whole chain was read
     */
    public record Mapped(ChainSnapshot chain, boolean priceTimeKnown, int withoutQuote, int otherRoot,
            int unreadable, boolean chainComplete) {
    }

    /** The ticker itself, or its weekly root (SPXW for SPX), each a 100-share standard root. */
    static boolean standardRoot(String ticker, String root) {
        return root.equals(ticker) || root.equals(ticker + "W");
    }

    /** A zero bid means no buyer, so its mid overstates what the contract could be sold for. */
    private static boolean twoSided(BigDecimal bid, BigDecimal ask) {
        return bid != null && ask != null && bid.signum() > 0 && ask.signum() > 0 && ask.compareTo(bid) >= 0;
    }

    private static long orZero(Long value) {
        return value == null ? 0 : value;
    }
}
