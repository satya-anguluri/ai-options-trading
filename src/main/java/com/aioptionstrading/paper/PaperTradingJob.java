package com.aioptionstrading.paper;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Runs every paper portfolio once: cancels resting entries if the kill switch is on, matches resting
 * orders at a simulated venue, then ticks the engine. Portfolios are independent, so one failing does not stop the others. Running the job twice
 * in a row is safe, because the engine never sends the same order twice.
 */
public class PaperTradingJob {

    private static final Logger log = LoggerFactory.getLogger(PaperTradingJob.class);

    /** One portfolio's engine, and its simulated venue when it has one. */
    public record Runner(PaperTradingEngine engine, PaperVenue venue) {
        public Runner {
            Objects.requireNonNull(engine, "engine");
        }
    }

    private final List<Runner> runners;

    public PaperTradingJob(List<Runner> runners) {
        this.runners = List.copyOf(runners);
        long distinct = runners.stream().map(r -> r.engine().portfolio().id()).distinct().count();
        if (distinct != runners.size()) {
            throw new IllegalArgumentException("Each paper portfolio needs its own id");
        }
    }

    public List<TickReport> runOnce() {
        List<TickReport> reports = new ArrayList<>();
        for (Runner runner : runners) {
            String id = runner.engine().portfolio().id();
            try {
                if (runner.venue() != null) {
                    // A halt cancels resting entries before they get a chance to fill.
                    runner.engine().cancelEntriesIfHalted();
                    runner.venue().match();
                }
                reports.add(runner.engine().tick());
            } catch (RuntimeException e) {
                log.error("Paper portfolio {} failed this run", id, e);
                reports.add(new TickReport(id, java.time.Instant.now(), TickReport.Status.OUTAGE, List.of(),
                        List.of("The run failed: " + e.getMessage()), null));
            }
        }
        return reports;
    }
}
