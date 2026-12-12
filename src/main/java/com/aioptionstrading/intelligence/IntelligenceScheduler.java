package com.aioptionstrading.intelligence;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;

/**
 * Runs the day's reports on weekdays, New York time. Market holidays are not skipped yet; a run on
 * a holiday only produces a report with stale prices, which are then not executable.
 */
public class IntelligenceScheduler {

    private static final Logger log = LoggerFactory.getLogger(IntelligenceScheduler.class);
    private final IntelligenceService service;

    public IntelligenceScheduler(IntelligenceService service) {
        this.service = service;
    }

    @Scheduled(cron = "0 30 8 * * MON-FRI", zone = "America/New_York")
    public void preMarket() {
        run(IntelligencePhase.PRE_MARKET);
    }

    @Scheduled(cron = "0 0/30 10-15 * * MON-FRI", zone = "America/New_York")
    public void intraday() {
        run(IntelligencePhase.INTRADAY);
    }

    @Scheduled(cron = "0 30 16 * * MON-FRI", zone = "America/New_York")
    public void postMarket() {
        run(IntelligencePhase.POST_MARKET);
    }

    private void run(IntelligencePhase phase) {
        try {
            IntelligenceReport r = service.run(phase);
            log.info("{} report: {} tickers, {} executable", phase, r.briefs().size(), r.executable().size());
        } catch (RuntimeException e) {
            log.error("{} report failed: {}", phase, e.getClass().getSimpleName());
        }
    }
}
