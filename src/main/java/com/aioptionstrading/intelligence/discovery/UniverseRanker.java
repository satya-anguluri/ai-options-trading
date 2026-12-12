package com.aioptionstrading.intelligence.discovery;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;

/**
 * Ranks candidate tickers by liquidity and activity. Deterministic: the same candidates and policy
 * always give the same order, with ties broken by ticker. Each metric is scored by its percentile
 * among the candidates that passed the floors, so no single huge name swamps the rest.
 */
public final class UniverseRanker {

    private final DiscoveryPolicy policy;

    public UniverseRanker(DiscoveryPolicy policy) {
        this.policy = policy;
    }

    public RankedUniverse rank(List<UniverseCandidate> candidates, Instant now) {
        Map<String, UniverseCandidate> unique = new LinkedHashMap<>();
        List<RankedUniverse.Excluded> excluded = new ArrayList<>();
        for (UniverseCandidate c : candidates) {
            String ticker = c.ticker().trim().toUpperCase();
            if (unique.containsKey(ticker)) {
                continue;
            }
            List<String> reasons = floorFailures(c, now);
            if (reasons.isEmpty()) {
                unique.put(ticker, c);
            } else {
                excluded.add(new RankedUniverse.Excluded(ticker, reasons));
            }
        }
        List<UniverseCandidate> passed = new ArrayList<>(unique.values());
        record Scored(String ticker, UniverseCandidate c, double score, List<String> missing) {
        }
        List<Scored> scored = new ArrayList<>();
        for (UniverseCandidate c : passed) {
            List<String> missing = new ArrayList<>();
            double volume = percentile(passed, c, x -> x.optionVolume() == null ? null : x.optionVolume().doubleValue(),
                    false, "option volume", missing);
            double oi = percentile(passed, c, x -> x.openInterest() == null ? null : x.openInterest().doubleValue(),
                    false, "open interest", missing);
            double spread = percentile(passed, c,
                    x -> x.medianSpreadPct() == null ? null : x.medianSpreadPct().doubleValue(), true, "spread", missing);
            double activity = percentile(passed, c, x -> x.flowAlerts() == null ? null : x.flowAlerts().doubleValue(),
                    false, "flow activity", missing);
            if (c.optionTotalsPartial()) {
                missing.add("full-chain option totals (only part of the chain was read)");
            }
            double score = policy.volumeWeight() * volume + policy.openInterestWeight() * oi
                    + policy.spreadWeight() * spread + policy.activityWeight() * activity;
            scored.add(new Scored(c.ticker().trim().toUpperCase(), c, Math.round(score * 10_000) / 10_000.0, missing));
        }
        scored.sort(Comparator.comparingDouble(Scored::score).reversed().thenComparing(Scored::ticker));
        List<RankedUniverse.Ranked> included = new ArrayList<>();
        for (Scored s : scored) {
            if (included.size() < policy.maxResults()) {
                included.add(new RankedUniverse.Ranked(included.size() + 1, s.ticker(), s.c().kind(), s.score(),
                        s.missing()));
            } else {
                excluded.add(new RankedUniverse.Excluded(s.ticker(),
                        List.of("Ranked below the top " + policy.maxResults())));
            }
        }
        return new RankedUniverse(policy.version(), included, excluded);
    }

    private List<String> floorFailures(UniverseCandidate c, Instant now) {
        List<String> reasons = new ArrayList<>();
        if (c.provenance().isStaleAt(now, policy.maxAge())) {
            reasons.add("Data older than " + policy.maxAge().toHours() + " hours or undated");
        }
        if (c.shareVolume() != null && c.shareVolume() < policy.minShareVolume()) {
            reasons.add("Share volume " + c.shareVolume() + " is below " + policy.minShareVolume());
        }
        if (c.optionVolume() != null && c.optionVolume() < policy.minOptionVolume() && !c.optionTotalsPartial()) {
            reasons.add("Option volume " + c.optionVolume() + " is below " + policy.minOptionVolume());
        }
        if (c.openInterest() != null && c.openInterest() < policy.minOpenInterest() && !c.optionTotalsPartial()) {
            reasons.add("Open interest " + c.openInterest() + " is below " + policy.minOpenInterest());
        }
        if (c.medianSpreadPct() != null && c.medianSpreadPct().compareTo(policy.maxSpreadPct()) > 0) {
            reasons.add("Median spread " + c.medianSpreadPct().toPlainString() + " is wider than "
                    + policy.maxSpreadPct().toPlainString());
        }
        if (c.optionVolume() == null && c.openInterest() == null) {
            reasons.add("No option volume or open interest, so options liquidity cannot be shown");
        }
        return reasons;
    }

    /** 0 to 1: the share of other candidates this one beats; 0 when the metric is missing. */
    private static double percentile(List<UniverseCandidate> all, UniverseCandidate c,
            Function<UniverseCandidate, Double> metric, boolean lowerIsBetter, String name, List<String> missing) {
        Double value = metric.apply(c);
        if (value == null) {
            missing.add(name);
            return 0;
        }
        List<Double> others = all.stream().filter(x -> x != c).map(metric).filter(v -> v != null).toList();
        if (others.isEmpty()) {
            return 1;
        }
        double beaten = 0;
        for (double o : others) {
            int cmp = Double.compare(value, o);
            if (lowerIsBetter) {
                cmp = -cmp;
            }
            beaten += cmp > 0 ? 1 : cmp == 0 ? 0.5 : 0;
        }
        return beaten / others.size();
    }
}
