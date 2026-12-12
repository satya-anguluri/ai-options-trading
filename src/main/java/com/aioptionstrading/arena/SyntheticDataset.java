package com.aioptionstrading.arena;

import com.aioptionstrading.market.OptionRight;
import com.aioptionstrading.strategy.pricing.BlackScholes;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.time.temporal.TemporalAdjusters;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.TreeSet;

/**
 * Generated history for testing the arena's machinery and for demos. Prices follow a seeded random
 * walk, options are priced with Black-Scholes and quoted with a spread, and the flow read is made
 * only from returns already seen, so it carries no future information. Always marked synthetic.
 */
public final class SyntheticDataset {

    private SyntheticDataset() {
    }

    /**
     * @param delistAfter if positive, the last ticker leaves the universe after this many days, to
     *     exercise point-in-time membership
     */
    public static HistoricalDataset generate(long seed, List<String> tickers, LocalDate start, int tradingDays,
            int delistAfter) {
        Random rnd = new Random(seed);
        Map<String, Double> price = new LinkedHashMap<>();
        Map<String, Double> drift = new HashMap<>();
        Map<String, List<Double>> closes = new HashMap<>();
        for (String t : tickers) {
            price.put(t, 50.0 + rnd.nextInt(400));
            drift.put(t, (rnd.nextDouble() - 0.5) * 0.002);
            closes.put(t, new ArrayList<>());
        }
        double vol = 0.25;
        List<MarketDay> days = new ArrayList<>();
        LocalDate date = start;
        for (int d = 0; d < tradingDays; d++) {
            while (date.getDayOfWeek() == DayOfWeek.SATURDAY || date.getDayOfWeek() == DayOfWeek.SUNDAY) {
                date = date.plusDays(1);
            }
            Set<String> universe = new TreeSet<>();
            Map<String, Bar> bars = new LinkedHashMap<>();
            List<Instrument> instruments = new ArrayList<>();
            Map<String, Quote> quotes = new LinkedHashMap<>();
            List<Signal> signals = new ArrayList<>();
            for (int k = 0; k < tickers.size(); k++) {
                String t = tickers.get(k);
                if (delistAfter > 0 && k == tickers.size() - 1 && d >= delistAfter) {
                    continue;
                }
                universe.add(t);
                double open = price.get(t);
                double ret = drift.get(t) + vol / Math.sqrt(252) * rnd.nextGaussian();
                double close = Math.max(1, open * Math.exp(ret));
                double hi = Math.max(open, close) * (1 + Math.abs(rnd.nextGaussian()) * 0.003);
                double lo = Math.min(open, close) * (1 - Math.abs(rnd.nextGaussian()) * 0.003);
                bars.put(t, new Bar(date, r2(open), r2(hi), r2(lo), r2(close)));
                price.put(t, close);
                List<Double> history = closes.get(t);
                history.add(close);

                for (int m = 1; m <= 2; m++) {
                    LocalDate expiry = date.plusMonths(m).with(TemporalAdjusters.dayOfWeekInMonth(3, DayOfWeek.FRIDAY));
                    double years = ChronoUnit.DAYS.between(date, expiry) / 365.0;
                    double step = close < 100 ? 1 : 5;
                    double atm = Math.round(close / step) * step;
                    for (int s = -2; s <= 2; s++) {
                        double strike = atm + s * step;
                        for (OptionRight right : OptionRight.values()) {
                            String key = t + " " + expiry + " " + (right == OptionRight.CALL ? "C" : "P") + " " + strike;
                            instruments.add(new Instrument(key, t, right, expiry, strike, 100));
                            double fair = BlackScholes.price(right, close, strike, years, 0.04, 0, vol);
                            double half = Math.max(0.025, fair * 0.03);
                            quotes.put(key, new Quote(key, r2(Math.max(0, fair - half)), r2(fair + half)));
                        }
                    }
                }
                if (history.size() >= 4) {
                    double past = history.get(history.size() - 4);
                    double momentum = close / past - 1;
                    double noisy = momentum + rnd.nextGaussian() * 0.01;
                    int dir = noisy > 0.01 ? 1 : noisy < -0.01 ? -1 : 0;
                    signals.add(new Signal("whales", t, dir, Math.min(1, Math.abs(noisy) * 20)));
                }
            }
            days.add(new MarketDay(date, universe, bars, instruments, quotes, signals));
            date = date.plusDays(1);
        }
        return new HistoricalDataset("synthetic-" + seed, "1", true, true, days);
    }

    private static double r2(double v) {
        return Math.round(v * 100) / 100.0;
    }
}
