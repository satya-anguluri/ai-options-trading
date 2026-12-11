package com.aioptionstrading.strategy.evaluation;

import com.aioptionstrading.strategy.LegSide;
import java.math.BigDecimal;
import java.util.Objects;

/**
 * One leg of a strategy for analysis. An option leg references its quote; a stock leg has no
 * option and counts shares. {@code ratio} is contracts (options) or shares (stock) per one unit of
 * the strategy. {@code entryPrice} is the assumed price per share or per option (the mid for new
 * candidates; trading costs are modeled separately by {@link CostModel}).
 */
public record Leg(OptionQuote option, LegSide side, int ratio, BigDecimal entryPrice) {

    public Leg {
        Objects.requireNonNull(side, "side");
        Objects.requireNonNull(entryPrice, "entryPrice");
        if (ratio <= 0) {
            throw new IllegalArgumentException("Leg ratio must be positive");
        }
        if (entryPrice.signum() < 0) {
            throw new IllegalArgumentException("Entry price cannot be negative");
        }
    }

    public static Leg option(OptionQuote option, LegSide side, int contracts) {
        return new Leg(Objects.requireNonNull(option, "option"), side, contracts, option.mid());
    }

    public static Leg stock(LegSide side, int shares, BigDecimal price) {
        return new Leg(null, side, shares, price);
    }

    public boolean isStock() {
        return option == null;
    }

    /** Units of underlying exposure per contract or share. */
    public int multiplier() {
        return isStock() ? 1 : option.multiplier();
    }

    /** Signed quantity times multiplier: positive for long exposure, negative for short. */
    public long signedUnits() {
        return (long) side.sign() * ratio * multiplier();
    }

    /** Premium paid (positive) or received (negative) to open this leg, per strategy unit. */
    public BigDecimal openingCashOutlay() {
        return entryPrice.multiply(BigDecimal.valueOf(signedUnits()));
    }

    @Override
    public String toString() {
        return side + " " + ratio + " " + (isStock() ? "shares" : option.symbol().canonical().trim()) + " @ "
                + entryPrice.toPlainString();
    }
}
