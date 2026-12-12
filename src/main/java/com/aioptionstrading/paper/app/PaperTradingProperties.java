package com.aioptionstrading.paper.app;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.LocalDate;
import java.util.List;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * Paper trading inside the application. Off unless {@code enabled}; it also needs Unusual Whales for
 * prices and ideas, and runs only while the application's trading mode is PAPER.
 *
 * @param enabled             run the $5,000 and $15,000 paper portfolios on a schedule
 * @param cron                when the paper job runs, New York time
 * @param riskPerPosition     the share of a portfolio one new position may cost
 * @param reinvest            size on current equity (gains reinvested) rather than starting cash
 * @param monthlyOperatingCost data, model and hosting costs charged against each portfolio's results
 * @param maxTickers          the most executable tickers from the intelligence report considered per run
 * @param ideaRefresh         how long one ticker's Unusual Whales inputs are reused
 * @param chainTtl            how long one expiry's option quotes are reused
 * @param minAbsDelta         the least delta a cheaper substitute contract may have
 * @param extraHolidays       exchange closures beyond the regular holidays, such as a day of mourning
 */
@ConfigurationProperties("paper-trading")
public record PaperTradingProperties(
        @DefaultValue("false") boolean enabled,
        @DefaultValue("0 */5 9-16 * * MON-FRI") String cron,
        @DefaultValue("0.02") BigDecimal riskPerPosition,
        @DefaultValue("true") boolean reinvest,
        @DefaultValue("125") BigDecimal monthlyOperatingCost,
        @DefaultValue("5") int maxTickers,
        @DefaultValue("PT30M") Duration ideaRefresh,
        @DefaultValue("PT1M") Duration chainTtl,
        @DefaultValue("0.20") BigDecimal minAbsDelta,
        @DefaultValue({}) List<LocalDate> extraHolidays) {
}
