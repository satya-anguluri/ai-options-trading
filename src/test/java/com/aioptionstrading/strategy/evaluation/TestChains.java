package com.aioptionstrading.strategy.evaluation;

import com.aioptionstrading.market.OccSymbol;
import com.aioptionstrading.market.OptionRight;
import com.aioptionstrading.strategy.LegSide;
import com.aioptionstrading.strategy.pricing.BlackScholes;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

/** Synthetic, internally consistent option chains priced with Black-Scholes. */
public final class TestChains {

    public static final LocalDate TRADE_DATE = LocalDate.of(2027, 1, 4);
    public static final PricingAssumptions PRICING = PricingAssumptions.of(TRADE_DATE);

    private TestChains() {
    }

    public static OptionQuote quote(LocalDate expiry, OptionRight right, double strike, double spot, double vol) {
        double years = (expiry.toEpochDay() - TRADE_DATE.toEpochDay()) / 365.0;
        BlackScholes.Greeks g = BlackScholes.greeks(right, spot, strike, years, 0.04, 0.0, vol);
        double half = Math.max(0.01, g.price() * 0.01);
        BigDecimal bid = money(Math.max(0, g.price() - half));
        BigDecimal ask = money(g.price() + half);
        return new OptionQuote(new OccSymbol("XYZ", expiry, right, BigDecimal.valueOf(strike)), bid, ask,
                BigDecimal.valueOf(vol), bd(g.delta()), bd(g.gamma()), bd(g.thetaPerDay()), bd(g.vegaPerPoint()),
                800, 2_000, 100);
    }

    public static ChainSnapshot chain(double spot, double vol, int... daysToExpiry) {
        List<OptionQuote> quotes = new ArrayList<>();
        for (int days : daysToExpiry) {
            LocalDate expiry = TRADE_DATE.plusDays(days);
            for (double k = 50; k <= 160; k += 5) {
                quotes.add(quote(expiry, OptionRight.CALL, k, spot, vol));
                quotes.add(quote(expiry, OptionRight.PUT, k, spot, vol));
            }
        }
        return new ChainSnapshot("XYZ", BigDecimal.valueOf(spot), Instant.parse("2027-01-04T15:00:00Z"), TRADE_DATE,
                quotes);
    }

    public static ChainSnapshot standard() {
        return chain(100, 0.25, 45, 75, 120, 400);
    }

    public static OptionQuote get(ChainSnapshot chain, int days, OptionRight right, int strike) {
        return chain.find(TRADE_DATE.plusDays(days), right, BigDecimal.valueOf(strike)).orElseThrow();
    }

    public static Leg buy(OptionQuote q) {
        return Leg.option(q, LegSide.BUY, 1);
    }

    public static Leg sell(OptionQuote q) {
        return Leg.option(q, LegSide.SELL, 1);
    }

    /** A leg at an exact entry price, for hand-checkable payoffs. */
    public static Leg at(OptionQuote q, LegSide side, int contracts, String price) {
        return new Leg(q, side, contracts, new BigDecimal(price));
    }

    public static BigDecimal money(double v) {
        return BigDecimal.valueOf(v).setScale(2, RoundingMode.HALF_EVEN);
    }

    private static BigDecimal bd(double v) {
        return BigDecimal.valueOf(v).setScale(6, RoundingMode.HALF_EVEN);
    }
}
