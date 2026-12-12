package com.aioptionstrading.arena;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;

/**
 * Everything known at one day's close.
 *
 * @param universe the tickers that were listed and eligible that day, so names that later
 *     disappeared are still tradable before they did
 */
public record MarketDay(LocalDate date, Set<String> universe, Map<String, Bar> bars, List<Instrument> instruments,
        Map<String, Quote> quotes, List<Signal> signals) {

    public MarketDay {
        Objects.requireNonNull(date, "date");
        universe = new TreeSet<>(universe);
        bars = new TreeMap<>(bars);
        instruments = List.copyOf(instruments);
        quotes = new TreeMap<>(quotes);
        signals = List.copyOf(signals);
        for (Bar b : bars.values()) {
            if (!b.date().equals(date)) {
                throw new IllegalArgumentException("A bar dated " + b.date() + " was filed under " + date);
            }
        }
    }
}
