package com.aioptionstrading.strategy.evaluation;

import com.aioptionstrading.strategy.pricing.BlackScholes;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Turns a {@link Candidate} into a {@link StrategyEvaluation}: payoff, capital, Greeks, liquidity
 * and a cost-adjusted modeled value, with every assumption written down.
 */
public final class StrategyEvaluator {

    private static final int Z_POINTS = 2401;
    private static final double Z_RANGE = 6.0;

    private final StrategyRegistry registry;
    private final PricingAssumptions pricing;
    private final LiquidityPolicy liquidityPolicy;
    private final CostModel costModel;
    private final PayoffCalculator payoffCalculator;

    public StrategyEvaluator(StrategyRegistry registry, PricingAssumptions pricing, LiquidityPolicy liquidityPolicy,
            CostModel costModel) {
        this.registry = Objects.requireNonNull(registry, "registry");
        this.pricing = Objects.requireNonNull(pricing, "pricing");
        this.liquidityPolicy = Objects.requireNonNull(liquidityPolicy, "liquidityPolicy");
        this.costModel = Objects.requireNonNull(costModel, "costModel");
        this.payoffCalculator = new PayoffCalculator(pricing);
    }

    public StrategyEvaluation evaluate(Candidate candidate, BigDecimal underlyingPrice, Outlook outlook) {
        List<Leg> legs = candidate.legs();
        PayoffProfile payoff = payoffCalculator.analyze(legs);
        PositionGreeks greeks = greeks(legs, underlyingPrice);
        LiquidityAssessment liquidity = liquidity(legs);
        ModeledValue value = modeledValue(legs, underlyingPrice, payoff.evaluationDate(), outlook);

        List<String> assumptions = new ArrayList<>();
        assumptions.add("Registry version " + registry.version());
        assumptions.add("Entry at mid prices; slippage of " + costModel.spreadFractionPerSide().toPlainString()
                + " of the spread and " + costModel.commissionPerContract().toPlainString()
                + " per contract on entry and exit");
        assumptions.add("Outcome modeled at " + payoff.evaluationDate() + " with lognormal prices, drift "
                + pct(outlook.annualDrift()) + " and volatility " + pct(outlook.annualVolatility()) + " ("
                + outlook.source() + ")");
        if (payoff.modeled()) {
            assumptions.add("Legs expiring after " + payoff.evaluationDate()
                    + " valued with Black-Scholes at their implied volatility; payoff figures are estimates");
        }
        if (greeks.modeled()) {
            assumptions.add("Some Greeks computed with Black-Scholes because the quote did not include them");
        }
        assumptions.add("Edge is measured after the interest the net debit would earn at the risk-free rate");
        assumptions.add("Risk-free rate " + pct(pricing.riskFreeRate()) + ", dividend yield "
                + pct(pricing.dividendYield()));

        return new StrategyEvaluation(candidate, registry.definition(candidate.type()), payoff,
                capitalRequired(payoff, costModel.entryCost(legs)), greeks, liquidity, value, assumptions);
    }

    /**
     * Cash or collateral needed to open and hold one unit: the larger of the maximum loss and the
     * net debit at mid, plus the commissions and slippage paid on entry. For a credit spread that
     * is the width less the credit; for a cash-secured put the strike value less the premium; for
     * a covered call the share cost less the premium.
     */
    static BigDecimal capitalRequired(PayoffProfile payoff, BigDecimal entryCost) {
        if (payoff.unboundedLoss()) {
            return null;
        }
        BigDecimal debit = payoff.netDebit().max(BigDecimal.ZERO);
        return payoff.maxLoss().max(debit).add(entryCost).setScale(4, RoundingMode.HALF_EVEN);
    }

    PositionGreeks greeks(List<Leg> legs, BigDecimal underlyingPrice) {
        double delta = 0;
        double gamma = 0;
        double theta = 0;
        double vega = 0;
        boolean modeled = false;
        for (Leg leg : legs) {
            double units = leg.signedUnits();
            if (leg.isStock()) {
                delta += units;
                continue;
            }
            OptionQuote o = leg.option();
            if (o.hasGreeks()) {
                delta += units * o.delta().doubleValue();
                gamma += units * o.gamma().doubleValue();
                theta += units * o.theta().doubleValue();
                vega += units * o.vega().doubleValue();
            } else {
                modeled = true;
                double years = Math.max(0, ChronoUnit.DAYS.between(pricing.valuationDate(), o.expiration())) / 365.0;
                BlackScholes.Greeks g = BlackScholes.greeks(o.right(), underlyingPrice.doubleValue(),
                        o.strike().doubleValue(), years, pricing.riskFreeRate(), pricing.dividendYield(),
                        payoffCalculator.volatility(o));
                delta += units * g.delta();
                gamma += units * g.gamma();
                theta += units * g.thetaPerDay();
                vega += units * g.vegaPerPoint();
            }
        }
        return new PositionGreeks(round(delta), round(gamma), round(theta), round(vega), modeled);
    }

    LiquidityAssessment liquidity(List<Leg> legs) {
        List<String> issues = new ArrayList<>();
        double score = 1.0;
        boolean fail = false;
        boolean warn = false;
        for (Leg leg : legs) {
            if (leg.isStock()) {
                continue;
            }
            OptionQuote o = leg.option();
            String name = o.symbol().canonical().trim();
            if (o.bid().signum() == 0) {
                issues.add(name + ": no bid");
                fail = true;
                continue;
            }
            BigDecimal spreadFraction = o.spread().divide(o.mid(), 4, RoundingMode.HALF_EVEN);
            BigDecimal limit = liquidityPolicy.maxSpreadFraction();
            boolean legWarn = false;
            if (spreadFraction.compareTo(limit.multiply(BigDecimal.valueOf(2))) > 0) {
                issues.add(name + ": spread " + spreadFraction.toPlainString() + " of mid, over twice the limit");
                fail = true;
            } else if (spreadFraction.compareTo(limit) > 0) {
                issues.add(name + ": spread " + spreadFraction.toPlainString() + " of mid, over the limit");
                legWarn = true;
            }
            if (o.openInterest() < liquidityPolicy.minOpenInterest() / 2) {
                issues.add(name + ": open interest " + o.openInterest() + ", under half the minimum");
                fail = true;
            } else if (o.openInterest() < liquidityPolicy.minOpenInterest()) {
                issues.add(name + ": open interest " + o.openInterest() + " under " + liquidityPolicy.minOpenInterest());
                legWarn = true;
            }
            if (o.volume() < liquidityPolicy.minVolume()) {
                issues.add(name + ": volume " + o.volume() + " under " + liquidityPolicy.minVolume());
                legWarn = true;
            }
            if (legWarn) {
                warn = true;
                score *= 0.7;
            }
        }
        if (fail) {
            return new LiquidityAssessment(LiquidityAssessment.Status.FAIL, 0.0, issues);
        }
        return new LiquidityAssessment(warn ? LiquidityAssessment.Status.WARN : LiquidityAssessment.Status.PASS,
                score, issues);
    }

    ModeledValue modeledValue(List<Leg> legs, BigDecimal underlyingPrice, LocalDate evaluationDate,
            Outlook outlook) {
        double years = Math.max(1, ChronoUnit.DAYS.between(pricing.valuationDate(), evaluationDate)) / 365.0;
        double s0 = underlyingPrice.doubleValue();
        double sigma = outlook.annualVolatility();
        double drift = (outlook.annualDrift() - 0.5 * sigma * sigma) * years;
        double diffusion = sigma * Math.sqrt(years);
        double dz = 2 * Z_RANGE / (Z_POINTS - 1);
        double weightSum = 0;
        double mean = 0;
        double secondMoment = 0;
        double profitWeight = 0;
        for (int i = 0; i < Z_POINTS; i++) {
            double z = -Z_RANGE + i * dz;
            double w = BlackScholes.normalPdf(z) * ((i == 0 || i == Z_POINTS - 1) ? 0.5 : 1.0);
            double price = s0 * Math.exp(drift + diffusion * z);
            double pnl = payoffCalculator.pnlAt(legs, price, evaluationDate);
            weightSum += w;
            mean += w * pnl;
            secondMoment += w * pnl * pnl;
            if (pnl > 0) {
                profitWeight += w;
            }
        }
        mean /= weightSum;
        double variance = Math.max(0, secondMoment / weightSum - mean * mean);
        BigDecimal expected = round(mean);
        BigDecimal cost = costModel.roundTripCost(legs);
        BigDecimal financing = round(PayoffCalculator.netDebit(legs).doubleValue()
                * (Math.exp(pricing.riskFreeRate() * years) - 1));
        return new ModeledValue(expected, round(Math.sqrt(variance)), profitWeight / weightSum, cost, financing,
                expected.subtract(cost).subtract(financing));
    }

    private static BigDecimal round(double value) {
        return BigDecimal.valueOf(value).setScale(4, RoundingMode.HALF_EVEN);
    }

    private static String pct(double value) {
        return BigDecimal.valueOf(value * 100).setScale(2, RoundingMode.HALF_EVEN).stripTrailingZeros()
                .toPlainString() + "%";
    }
}
