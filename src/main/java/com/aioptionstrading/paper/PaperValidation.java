package com.aioptionstrading.paper;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.List;

/** Judges a paper portfolio's record against a {@link ValidationPolicy}. */
public final class PaperValidation {

    private PaperValidation() {
    }

    /** Judges the record counting Monday to Friday as trading days. */
    public static PromotionReport report(PaperPortfolioConfig portfolio, PerformanceLedger ledger,
            ValidationPolicy policy, FillModel fills) {
        return report(portfolio, ledger, policy, fills, PaperSessionCalendar.weekdays());
    }

    /** Judges the record counting only the sessions of {@code calendar} as trading days. */
    public static PromotionReport report(PaperPortfolioConfig portfolio, PerformanceLedger ledger,
            ValidationPolicy policy, FillModel fills, PaperSessionCalendar calendar) {
        PerformanceLedger.Summary s = ledger.summary(day -> calendar.tradingDay(day).isPresent());
        List<String> reasons = new ArrayList<>();
        if (s.tradingDays() < policy.minTradingDays()) {
            reasons.add("Ran " + s.tradingDays() + " trading days; the policy needs " + policy.minTradingDays());
        }
        if (s.closedTrades().size() < policy.minClosedTrades()) {
            reasons.add("Closed " + s.closedTrades().size() + " trades; the policy needs " + policy.minClosedTrades());
        }
        if (s.maxDrawdown().compareTo(policy.maxDrawdown()) > 0) {
            reasons.add("Largest drawdown " + pct(s.maxDrawdown()) + " is over the " + pct(policy.maxDrawdown())
                    + " limit");
        }
        if (policy.requireProfitAfterCosts() && s.netAfterCosts().signum() <= 0) {
            reasons.add("Net result after commissions and operating costs is " + s.netAfterCosts().setScale(2,
                    RoundingMode.HALF_EVEN).toPlainString() + ", not a profit");
        }
        boolean ready = reasons.isEmpty();
        if (ready) {
            reasons.add("Meets " + policy.version() + "; live trading still needs its own authorization");
        }
        return new PromotionReport(portfolio.id(), portfolio.strategyVariant(), policy.version(), s.from(), s.to(),
                s.tradingDays(), s.closedTrades().size(), s.wins(), s.losses(), s.startingCash(), s.equity(),
                s.commissions(), s.operatingCosts(), s.netAfterCosts(), s.maxDrawdown(), ready, reasons,
                fills.disclosures());
    }

    private static String pct(BigDecimal fraction) {
        return fraction.multiply(BigDecimal.valueOf(100)).setScale(1, RoundingMode.HALF_EVEN).toPlainString() + "%";
    }
}
