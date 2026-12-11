package com.aioptionstrading.strategy.evaluation;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;

/**
 * Compares evaluated candidates and rejects any that may not be traded now, recording why.
 *
 * <p>A candidate is rejected when it is not execution-eligible in the registry, has unbounded or
 * uncovered loss, fails liquidity, needs more cash than is available, would push net delta past
 * the limit, conflicts with the market direction, or has no positive modeled value after costs.
 * The rest are scored by modeled return on capital after costs, scaled by regime fit, liquidity
 * and historical evidence.
 */
public final class StrategyRanker {

    private final StrategyRegistry registry;

    public StrategyRanker(StrategyRegistry registry) {
        this.registry = Objects.requireNonNull(registry, "registry");
    }

    public RankingResult rank(List<StrategyEvaluation> evaluations, MarketRegime regime, PortfolioContext portfolio) {
        List<RankingResult.Ranked> ranked = new ArrayList<>();
        List<RankingResult.Rejected> rejected = new ArrayList<>();
        for (StrategyEvaluation e : evaluations) {
            List<String> reasons = new ArrayList<>();
            StrategyDefinition definition = registry.definition(e.type());
            if (!definition.executionEligible()) {
                reasons.add("Not eligible for execution under registry " + registry.version() + ": " + definition.note());
            }
            if (e.payoff().unboundedLoss() || e.type().uncoveredShortOrUnboundedLoss()) {
                reasons.add("Loss is unbounded or a short option is uncovered");
            }
            if (e.liquidity().status() == LiquidityAssessment.Status.FAIL) {
                reasons.add("Fails liquidity: " + String.join("; ", e.liquidity().issues()));
            }
            BigDecimal cash = cashRequired(e);
            if (cash != null && cash.compareTo(portfolio.availableCash()) > 0) {
                reasons.add("Needs " + cash.toPlainString() + " cash, " + portfolio.availableCash().toPlainString()
                        + " available");
            }
            if (portfolio.maxAbsNetDelta() != null) {
                BigDecimal after = portfolio.netDelta().add(incrementalDelta(e));
                boolean worse = after.abs().compareTo(portfolio.netDelta().abs()) > 0;
                if (worse && after.abs().compareTo(portfolio.maxAbsNetDelta()) > 0) {
                    reasons.add("Net delta would be " + after.toPlainString() + ", limit "
                            + portfolio.maxAbsNetDelta().toPlainString());
                }
            }
            double fit = regime.fit(e.type());
            if (fit == 0.0) {
                reasons.add("Conflicts with the " + regime.direction().name().toLowerCase() + " market direction");
            }
            if (e.modeledValue().expectedPnlAfterCosts().signum() <= 0) {
                reasons.add("No positive modeled value after costs ("
                        + e.modeledValue().expectedPnlAfterCosts().toPlainString() + ")");
            }
            if (reasons.isEmpty()) {
                ranked.add(new RankingResult.Ranked(e, cash, fit, score(e, cash, fit, portfolio)));
            } else {
                rejected.add(new RankingResult.Rejected(e, reasons));
            }
        }
        ranked.sort(Comparator.comparingDouble(RankingResult.Ranked::score).reversed());
        return new RankingResult(ranked, rejected, registry.version());
    }

    /** New cash needed, entry costs included: capital required, less the value of shares the account already holds. */
    static BigDecimal cashRequired(StrategyEvaluation e) {
        BigDecimal capital = e.capitalRequired();
        if (capital == null) {
            return null;
        }
        if (e.candidate().usesHeldShares()) {
            BigDecimal shares = e.candidate().legs().stream().filter(Leg::isStock)
                    .map(Leg::openingCashOutlay).reduce(BigDecimal.ZERO, BigDecimal::add);
            BigDecimal entryCost = e.modeledValue().roundTripCost().divide(BigDecimal.valueOf(2), 4,
                    RoundingMode.HALF_EVEN);
            capital = e.payoff().netDebit().subtract(shares).max(BigDecimal.ZERO).add(entryCost);
        }
        return capital.setScale(4, RoundingMode.HALF_EVEN);
    }

    /** Delta the trade adds: for a strategy on held shares, the shares are already in the portfolio's delta. */
    public static BigDecimal incrementalDelta(StrategyEvaluation e) {
        BigDecimal delta = e.greeks().delta();
        if (e.candidate().usesHeldShares()) {
            long shares = e.candidate().legs().stream().filter(Leg::isStock).mapToLong(Leg::signedUnits).sum();
            delta = delta.subtract(BigDecimal.valueOf(shares));
        }
        return delta;
    }

    private static double score(StrategyEvaluation e, BigDecimal cash, double fit, PortfolioContext portfolio) {
        BigDecimal capital = e.capitalRequired();
        double base = capital == null ? 1.0 : Math.max(1.0, capital.doubleValue());
        double returnOnCapital = e.modeledValue().expectedPnlAfterCosts().doubleValue() / base;
        double evidence = 0.5 + 0.5 * portfolio.evidenceFor(e.type());
        return returnOnCapital * fit * e.liquidity().score() * evidence;
    }
}
