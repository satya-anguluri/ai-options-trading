package com.aioptionstrading.arena;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;

/**
 * What a strategy may see on one day: that day and earlier, nothing later. Strategies get only this
 * view, never the dataset, so they cannot read ahead.
 */
public final class PointInTimeView {

    private final List<MarketDay> days;
    private final int today;

    PointInTimeView(List<MarketDay> days, int today) {
        this.days = days;
        this.today = today;
    }

    public LocalDate date() {
        return days.get(today).date();
    }

    public Set<String> universe() {
        return days.get(today).universe();
    }

    /** Closing bars for the underlying, oldest first, ending today; at most {@code count}. */
    public List<Bar> history(String underlying, int count) {
        List<Bar> out = new ArrayList<>();
        for (int i = today; i >= 0 && out.size() < count; i--) {
            Bar b = days.get(i).bars().get(underlying);
            if (b != null) {
                out.add(0, b);
            }
        }
        return out;
    }

    public Optional<Bar> bar(String underlying) {
        return Optional.ofNullable(days.get(today).bars().get(underlying));
    }

    public List<Instrument> chain(String underlying) {
        return days.get(today).instruments().stream().filter(i -> i.underlying().equals(underlying)).toList();
    }

    public Optional<Quote> quote(String key) {
        return Optional.ofNullable(days.get(today).quotes().get(key));
    }

    public Optional<Signal> signal(String source, String underlying) {
        return days.get(today).signals().stream()
                .filter(s -> s.source().equals(source) && s.underlying().equals(underlying)).findFirst();
    }
}
