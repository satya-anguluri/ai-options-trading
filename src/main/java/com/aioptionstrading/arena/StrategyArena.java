package com.aioptionstrading.arena;

import com.aioptionstrading.arena.contestants.Combined;
import com.aioptionstrading.arena.contestants.TechnicalRules;
import com.aioptionstrading.arena.contestants.WhalesFlow;
import com.aioptionstrading.decision.EvidenceType;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.function.Supplier;

/**
 * Runs every contestant under the same data, costs and capital, compares every entry style with
 * every exit style, and judges each contestant on a walk-forward test: styles are chosen on a
 * training window and scored only on the unseen window after it.
 */
public final class StrategyArena {

    public static final String ENGINE_VERSION = "arena-v1";

    public ArenaReport run(HistoricalDataset data, ArenaConfig config, Instant now) {
        Simulator sim = new Simulator(config.assumptions());
        List<MarketDay> days = data.days();
        boolean hasWhales = days.stream().anyMatch(d -> d.signals().stream()
                .anyMatch(s -> s.source().equals(WhalesFlow.SOURCE)));
        List<String> labels = new ArrayList<>();
        labels.add("Simulated results (BACKTEST). Not paper or live performance, and not a promise of returns.");
        if (data.synthetic()) {
            labels.add("Synthetic data: these figures test the machinery, not any strategy's real edge.");
        }
        if (!data.pointInTimeUniverse()) {
            labels.add("The dataset's universe is not point in time, so results may carry survivorship bias.");
        }
        labels.add("Fills: decided after a close, filled at the next day's ask or bid with "
                + pct(config.assumptions().slippage()) + " slippage and $" + config.assumptions().feePerContract()
                + " a contract; $" + config.assumptions().monthlyOperatingCost() + " a month operating costs.");
        List<String> gaps = new ArrayList<>();
        List<ArenaReport.Contestant> contestants = new ArrayList<>();
        for (ArenaPortfolio p : config.portfolios()) {
            String unsupported = unsupportedReason(p, hasWhales);
            if (unsupported != null) {
                gaps.add(p + ": " + unsupported);
                contestants.add(new ArenaReport.Contestant(p, false, unsupported, List.of()));
                continue;
            }
            Supplier<ArenaStrategy> strategy = factory(p);
            List<ArenaReport.ScenarioResult> results = new ArrayList<>();
            for (Simulator.Scenario s : config.scenarios()) {
                results.add(scenario(sim, days, strategy, s, config));
            }
            contestants.add(new ArenaReport.Contestant(p, true, null, results));
        }
        LocalDate from = days.isEmpty() ? null : days.get(0).date();
        LocalDate to = days.isEmpty() ? null : days.get(days.size() - 1).date();
        return new ArenaReport(runKey(data, config), ENGINE_VERSION, EvidenceType.BACKTEST, data.id(), data.version(),
                data.fingerprint(), from, to, now, config, labels, gaps, contestants);
    }

    public static String runKey(HistoricalDataset data, ArenaConfig config) {
        try {
            byte[] h = MessageDigest.getInstance("SHA-256").digest(
                    (ENGINE_VERSION + "|" + data.fingerprint() + "|" + config).getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(h);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    private ArenaReport.ScenarioResult scenario(Simulator sim, List<MarketDay> days, Supplier<ArenaStrategy> strategy,
            Simulator.Scenario s, ArenaConfig config) {
        List<ArenaReport.ComboResult> whole = new ArrayList<>();
        for (EntryStyle e : EntryStyle.values()) {
            for (ExitStyle x : ExitStyle.values()) {
                Simulator.Combo combo = new Simulator.Combo(e, x);
                Simulator.Result r = sim.run(days, strategy.get(), s, d -> combo);
                whole.add(new ArenaReport.ComboResult(e, x, Metrics.of(r, s.capital())));
            }
        }
        List<ArenaReport.Window> windows = new ArrayList<>();
        for (int start = 0; start + config.trainDays() + config.testDays() <= days.size(); start += config.testDays()) {
            List<MarketDay> train = days.subList(start, start + config.trainDays());
            Simulator.Combo best = null;
            double bestScore = Double.NEGATIVE_INFINITY;
            for (EntryStyle e : EntryStyle.values()) {
                for (ExitStyle x : ExitStyle.values()) {
                    Simulator.Combo combo = new Simulator.Combo(e, x);
                    Metrics m = Metrics.of(sim.run(train, strategy.get(), s, d -> combo), s.capital());
                    if (m.trades() >= config.minTrainTrades() && m.expectancyAfterCosts() > bestScore) {
                        best = combo;
                        bestScore = m.expectancyAfterCosts();
                    }
                }
            }
            int testStart = start + config.trainDays();
            windows.add(new ArenaReport.Window(train.get(0).date(), train.get(train.size() - 1).date(),
                    days.get(testStart).date(), days.get(testStart + config.testDays() - 1).date(), best,
                    best == null ? null : bestScore));
        }
        if (windows.isEmpty()) {
            return new ArenaReport.ScenarioResult(s, whole, windows, null, List.of(),
                    new PromotionCriteria.Decision(config.promotion().version(), false,
                            List.of("Not enough history for one training and one test window")));
        }
        // Replay only through the last test window, so nothing after it (fills, closes, costs) is
        // scored, and fund the account from the first test day, so training history only warms up
        // indicators and the test starts with the scenario's full capital.
        LocalDate firstTest = windows.get(0).testFrom();
        LocalDate lastTest = windows.get(windows.size() - 1).testTo();
        List<MarketDay> replay = days.subList(0, days.indexOf(dayOn(days, lastTest)) + 1);
        Simulator.Result oos = sim.run(replay, strategy.get(), s, date -> windows.stream()
                .filter(w -> !date.isBefore(w.testFrom()) && !date.isAfter(w.testTo()))
                .findFirst().map(ArenaReport.Window::chosen).orElse(null), firstTest);
        // Score only the test period: equity from the first test day on. Every operating cost was
        // charged in that period, by calendar day.
        int idx = oos.dates().indexOf(firstTest);
        Simulator.Result testOnly = new Simulator.Result(oos.trades(), oos.dates().subList(idx, oos.dates().size()),
                oos.equity().subList(idx, oos.equity().size()), oos.operatingCosts(), oos.fees(), oos.tradedPremium(),
                oos.unfilled(), oos.writtenOff());
        Metrics m = Metrics.of(testOnly, s.capital());
        return new ArenaReport.ScenarioResult(s, whole, windows, m, oos.trades(), config.promotion().judge(m));
    }

    private static MarketDay dayOn(List<MarketDay> days, LocalDate date) {
        return days.stream().filter(d -> d.date().equals(date)).findFirst().orElseThrow();
    }

    private static String unsupportedReason(ArenaPortfolio p, boolean hasWhales) {
        return switch (p) {
            case A_TECHNICAL -> null;
            case C_WHALES, E_COMBINED -> hasWhales ? null
                    : "The dataset has no Unusual Whales reads as published each day, so flow cannot be replayed "
                            + "without look-ahead";
            case B_OPTION_OMEGA -> "Option Omega backtests run on its own engine (INT-003) and do not give per-day "
                    + "signals that can be replayed here; compare its reports separately";
            case D_AI_ADAPTIVE -> "No stored AI research for these past dates; asking a model about the past now "
                    + "would leak what it learned later";
        };
    }

    private static Supplier<ArenaStrategy> factory(ArenaPortfolio p) {
        return switch (p) {
            case A_TECHNICAL -> TechnicalRules::new;
            case C_WHALES -> WhalesFlow::new;
            case E_COMBINED -> Combined::new;
            default -> throw new IllegalStateException("Unsupported " + p);
        };
    }

    private static String pct(double v) {
        return Math.round(v * 1000) / 10.0 + "%";
    }
}
