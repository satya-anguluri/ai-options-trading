package com.aioptionstrading.marketdata.unusualwhales;

import com.aioptionstrading.common.MarketTime;
import java.time.Clock;
import java.time.YearMonth;

/**
 * Counts REST requests per calendar month (New York time) so the platform stops before it uses up
 * the plan's monthly allowance, instead of finding out from the provider mid-session.
 *
 * <p>The count lives in memory, so a restart starts from zero; set the budget a little under the
 * plan's limit to leave room for that.
 */
public class RequestBudget {

    private final Integer monthlyLimit;
    private final Clock clock;
    private YearMonth month;
    private int used;

    /** @param monthlyLimit the most requests per month, or {@code null} for no limit */
    public RequestBudget(Integer monthlyLimit, Clock clock) {
        this.monthlyLimit = monthlyLimit;
        this.clock = clock;
    }

    /** Uses one request from this month's budget, or returns false when none are left. */
    public synchronized boolean tryAcquire() {
        rollMonth();
        if (monthlyLimit != null && used >= monthlyLimit) {
            return false;
        }
        used++;
        return true;
    }

    public synchronized int usedThisMonth() {
        rollMonth();
        return used;
    }

    /** Requests left this month, or {@code null} when there is no limit. */
    public synchronized Integer remainingThisMonth() {
        rollMonth();
        return monthlyLimit == null ? null : Math.max(0, monthlyLimit - used);
    }

    private void rollMonth() {
        YearMonth now = YearMonth.from(clock.instant().atZone(MarketTime.ZONE));
        if (!now.equals(month)) {
            month = now;
            used = 0;
        }
    }
}
