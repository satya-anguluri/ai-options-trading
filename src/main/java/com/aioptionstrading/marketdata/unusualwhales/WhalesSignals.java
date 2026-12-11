package com.aioptionstrading.marketdata.unusualwhales;

import com.aioptionstrading.market.OptionRight;
import com.aioptionstrading.marketdata.FlowAlert;
import com.aioptionstrading.marketdata.ImpliedVolatilityPoint;
import com.aioptionstrading.strategy.evaluation.MarketRegime;
import com.aioptionstrading.strategy.evaluation.Outlook;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * What Unusual Whales data says about one underlying, in the evaluator's terms: a market regime
 * and, when IV is known, an outlook. Each read records the evidence behind it, and a read with
 * too little data says so (UNCLEAR direction, NORMAL volatility, no outlook) rather than guessing.
 *
 * <p>Direction comes from flow alerts: premium paid at the ask for calls or at the bid for puts
 * counts as bullish, and the reverse as bearish. Volatility comes from the IV percentile at the
 * target horizon. The outlook uses that horizon's IV with zero drift, because flow is evidence
 * of positioning, not a return forecast.
 */
public record WhalesSignals(MarketRegime regime, Outlook outlook, List<String> evidence) {

    public WhalesSignals {
        evidence = List.copyOf(evidence);
    }

    public static WhalesSignals read(String ticker, List<ImpliedVolatilityPoint> iv, List<FlowAlert> flow,
            WhalesSignalPolicy policy) {
        List<String> evidence = new ArrayList<>();
        ImpliedVolatilityPoint point = nearest(iv, policy.targetDays());

        MarketRegime.Volatility volatility = MarketRegime.Volatility.NORMAL;
        Outlook outlook = null;
        if (point == null) {
            evidence.add("No IV term structure for " + ticker + "; volatility read as normal and no outlook");
        } else {
            if (point.percentile() == null) {
                evidence.add("No IV percentile at " + point.days() + " days; volatility read as normal");
            } else {
                double percentile = point.percentile().doubleValue();
                volatility = percentile >= policy.highIvPercentile() ? MarketRegime.Volatility.HIGH
                        : percentile <= policy.lowIvPercentile() ? MarketRegime.Volatility.LOW
                        : MarketRegime.Volatility.NORMAL;
                evidence.add("IV percentile " + plain(point.percentile()) + " at " + point.days() + " days: "
                        + volatility.name().toLowerCase() + " volatility");
            }
            if (point.impliedVolatility() != null && point.impliedVolatility().signum() > 0) {
                outlook = new Outlook(0.0, point.impliedVolatility().doubleValue(),
                        "unusual_whales interpolated IV at " + point.days() + " days, zero drift");
            }
        }

        BigDecimal bullish = BigDecimal.ZERO;
        BigDecimal bearish = BigDecimal.ZERO;
        int counted = 0;
        for (FlowAlert alert : flow) {
            if (alert.contract() == null || !ticker.equals(alert.ticker())) {
                continue;
            }
            BigDecimal ask = orZero(alert.askSidePremium());
            BigDecimal bid = orZero(alert.bidSidePremium());
            if (ask.signum() == 0 && bid.signum() == 0) {
                continue;
            }
            counted++;
            if (alert.contract().right() == OptionRight.CALL) {
                bullish = bullish.add(ask);
                bearish = bearish.add(bid);
            } else {
                bullish = bullish.add(bid);
                bearish = bearish.add(ask);
            }
        }
        BigDecimal directional = bullish.add(bearish);
        MarketRegime.Direction direction;
        if (counted < policy.minFlowAlerts() || directional.compareTo(policy.minFlowPremium()) < 0) {
            direction = MarketRegime.Direction.UNCLEAR;
            evidence.add("Flow too thin to read direction: " + counted + " alerts, $" + plain(directional)
                    + " directional premium");
        } else {
            double share = bullish.divide(directional, 6, RoundingMode.HALF_EVEN).doubleValue();
            direction = share >= policy.bullishShare() ? MarketRegime.Direction.BULLISH
                    : share <= policy.bearishShare() ? MarketRegime.Direction.BEARISH
                    : MarketRegime.Direction.NEUTRAL;
            evidence.add("Flow " + Math.round(share * 100) + "% bullish across " + counted + " alerts and $"
                    + plain(directional) + ": " + direction.name().toLowerCase());
        }
        return new WhalesSignals(new MarketRegime(direction, volatility), outlook, evidence);
    }

    private static ImpliedVolatilityPoint nearest(List<ImpliedVolatilityPoint> points, int days) {
        return points.stream()
                .min(Comparator.comparingInt((ImpliedVolatilityPoint p) -> Math.abs(p.days() - days))
                        .thenComparingInt(ImpliedVolatilityPoint::days))
                .orElse(null);
    }

    private static BigDecimal orZero(BigDecimal value) {
        return value == null ? BigDecimal.ZERO : value;
    }

    private static String plain(BigDecimal value) {
        return value.stripTrailingZeros().toPlainString();
    }
}
