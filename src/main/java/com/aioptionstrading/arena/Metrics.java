package com.aioptionstrading.arena;

import java.util.List;

/**
 * Results of one run, net of fees, slippage and operating costs.
 *
 * @param expectancy average net P&L per trade, before operating costs
 * @param expectancyAfterCosts the same with operating costs spread over the trades
 * @param maxDrawdown worst fall from a peak in equity, as a fraction
 * @param sharpe annualized mean daily return over its standard deviation, zero risk-free rate
 * @param sortino the same over downside deviation
 * @param longestLosingStreak most losing trades in a row
 * @param turnover premium traded over average equity
 * @param smallSample true when there are fewer than 30 trades, too few to judge
 * @param writtenOff positions that could not be sold at the end and were written off at zero
 */
public record Metrics(int trades, double winRate, double netPnl, double expectancy, double expectancyAfterCosts,
        double maxDrawdown, double maxDrawdownDollars, double sharpe, double sortino, int longestLosingStreak,
        double turnover, double fees, double operatingCosts, int unfilledOrders, boolean smallSample, int writtenOff) {

    public Metrics(int trades, double winRate, double netPnl, double expectancy, double expectancyAfterCosts,
            double maxDrawdown, double maxDrawdownDollars, double sharpe, double sortino, int longestLosingStreak,
            double turnover, double fees, double operatingCosts, int unfilledOrders, boolean smallSample) {
        this(trades, winRate, netPnl, expectancy, expectancyAfterCosts, maxDrawdown, maxDrawdownDollars, sharpe,
                sortino, longestLosingStreak, turnover, fees, operatingCosts, unfilledOrders, smallSample, 0);
    }

    public static Metrics of(Simulator.Result r, double startingCapital) {
        List<Trade> t = r.trades();
        int n = t.size();
        double sumPnl = t.stream().mapToDouble(Trade::netPnl).sum();
        long wins = t.stream().filter(x -> x.netPnl() > 0).count();
        int streak = 0;
        int longest = 0;
        for (Trade x : t.stream().sorted(java.util.Comparator.comparing(Trade::closed)).toList()) {
            streak = x.netPnl() < 0 ? streak + 1 : 0;
            longest = Math.max(longest, streak);
        }
        List<Double> eq = r.equity();
        double peak = startingCapital;
        double ddPct = 0;
        double ddUsd = 0;
        double[] returns = new double[eq.size()];
        double prev = startingCapital;
        double sumEq = 0;
        for (int i = 0; i < eq.size(); i++) {
            double e = eq.get(i);
            sumEq += e;
            peak = Math.max(peak, e);
            ddUsd = Math.max(ddUsd, peak - e);
            ddPct = Math.max(ddPct, peak > 0 ? (peak - e) / peak : 0);
            returns[i] = prev > 0 ? e / prev - 1 : 0;
            prev = e;
        }
        double mean = 0;
        for (double x : returns) {
            mean += x;
        }
        mean = returns.length == 0 ? 0 : mean / returns.length;
        double var = 0;
        double down = 0;
        for (double x : returns) {
            var += (x - mean) * (x - mean);
            down += x < 0 ? x * x : 0;
        }
        double sd = returns.length < 2 ? 0 : Math.sqrt(var / (returns.length - 1));
        double dd = returns.length < 2 ? 0 : Math.sqrt(down / (returns.length - 1));
        double avgEq = eq.isEmpty() ? startingCapital : sumEq / eq.size();
        double end = eq.isEmpty() ? startingCapital : eq.get(eq.size() - 1);
        return new Metrics(n, n == 0 ? 0 : round4((double) wins / n), Simulator.round(end - startingCapital),
                n == 0 ? 0 : Simulator.round(sumPnl / n),
                n == 0 ? 0 : Simulator.round((sumPnl - r.operatingCosts()) / n), round4(ddPct), Simulator.round(ddUsd),
                sd == 0 ? 0 : round4(mean / sd * Math.sqrt(252)), dd == 0 ? 0 : round4(mean / dd * Math.sqrt(252)),
                longest, avgEq > 0 ? round4(r.tradedPremium() / avgEq) : 0, Simulator.round(r.fees()),
                Simulator.round(r.operatingCosts()), r.unfilled(), n < 30, r.writtenOff());
    }

    private static double round4(double v) {
        return Math.round(v * 10_000) / 10_000.0;
    }
}
