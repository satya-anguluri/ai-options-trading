package com.aioptionstrading.paper.app;

import com.aioptionstrading.paper.PaperTradingEngine;
import com.aioptionstrading.paper.PaperTradingJob;
import com.aioptionstrading.paper.PerformanceLedger;
import com.aioptionstrading.paper.TickReport;
import com.aioptionstrading.risk.KillSwitchService;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Predicate;
import java.time.LocalDate;

/**
 * Runs the paper portfolios and keeps their recent runs for the status endpoint. One run at a time,
 * so a scheduled run and one an admin starts never overlap.
 */
public class PaperTradingService {

    static final int KEPT_RUNS = 30;

    /** One paper portfolio as the application runs it. */
    public record Portfolio(PaperTradingEngine engine, long accountId) {
    }

    /** A portfolio's record and recent runs. */
    public record Status(String portfolio, long accountId, String killSwitch, PerformanceLedger.Summary summary,
            List<TickReport> recentRuns) {
    }

    private final PaperTradingJob job;
    private final List<Portfolio> portfolios;
    private final StrategyCandidateSource ideas;
    private final KillSwitchService killSwitch;
    private final Predicate<LocalDate> tradingDay;
    private final Map<String, Deque<TickReport>> runs = new HashMap<>();
    private Instant lastRun;

    public PaperTradingService(PaperTradingJob job, List<Portfolio> portfolios, StrategyCandidateSource ideas,
            KillSwitchService killSwitch, Predicate<LocalDate> tradingDay) {
        this.job = Objects.requireNonNull(job, "job");
        this.portfolios = List.copyOf(portfolios);
        this.ideas = Objects.requireNonNull(ideas, "ideas");
        this.killSwitch = Objects.requireNonNull(killSwitch, "killSwitch");
        this.tradingDay = Objects.requireNonNull(tradingDay, "tradingDay");
    }

    /** Runs every portfolio once. Safe to repeat: the engine never sends the same order twice. */
    public synchronized List<TickReport> runOnce() {
        List<TickReport> reports = job.runOnce();
        for (TickReport r : reports) {
            Deque<TickReport> kept = runs.computeIfAbsent(r.portfolio(), k -> new ArrayDeque<>());
            kept.addFirst(r);
            while (kept.size() > KEPT_RUNS) {
                kept.removeLast();
            }
        }
        lastRun = reports.isEmpty() ? lastRun : reports.get(0).at();
        return reports;
    }

    public synchronized List<Status> status() {
        List<Status> out = new ArrayList<>();
        for (Portfolio p : portfolios) {
            String id = p.engine().portfolio().id();
            out.add(new Status(id, p.accountId(), killSwitch.current(p.accountId()).name(),
                    p.engine().ledger().summary(tradingDay),
                    List.copyOf(runs.getOrDefault(id, new ArrayDeque<>()))));
        }
        return out;
    }

    public synchronized Instant lastRun() {
        return lastRun;
    }

    public List<StrategyCandidateSource.Look> ideas() {
        return ideas.looks();
    }
}
