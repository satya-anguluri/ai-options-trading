package com.aioptionstrading.paper;

import com.aioptionstrading.broker.MarketClock;
import com.aioptionstrading.broker.TradingDay;
import com.aioptionstrading.common.MarketTime;
import java.time.DayOfWeek;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * Regular sessions for the simulated broker: 9:30 a.m. to 4 p.m. New York time on weekdays, except
 * the holidays and early closes it is given. It holds no built-in holiday list on purpose: a real paper
 * broker reports the exchange calendar itself, and a simulation is given the days it should use.
 */
public final class PaperSessionCalendar {

    public static final LocalTime OPEN = LocalTime.of(9, 30);
    public static final LocalTime CLOSE = LocalTime.of(16, 0);

    private final Set<LocalDate> holidays;
    private final Map<LocalDate, LocalTime> earlyCloses;

    public PaperSessionCalendar(Set<LocalDate> holidays, Map<LocalDate, LocalTime> earlyCloses) {
        this.holidays = Set.copyOf(holidays);
        this.earlyCloses = Map.copyOf(earlyCloses);
    }

    public static PaperSessionCalendar weekdays() {
        return new PaperSessionCalendar(Set.of(), Map.of());
    }

    public Optional<TradingDay> tradingDay(LocalDate date) {
        DayOfWeek dow = date.getDayOfWeek();
        if (dow == DayOfWeek.SATURDAY || dow == DayOfWeek.SUNDAY || holidays.contains(date)) {
            return Optional.empty();
        }
        ZonedDateTime open = date.atTime(OPEN).atZone(MarketTime.ZONE);
        ZonedDateTime close = date.atTime(earlyCloses.getOrDefault(date, CLOSE)).atZone(MarketTime.ZONE);
        return Optional.of(new TradingDay(date, open, close, nextTradingDate(date)));
    }

    public List<TradingDay> between(LocalDate from, LocalDate to) {
        List<TradingDay> days = new ArrayList<>();
        for (LocalDate d = from; !d.isAfter(to); d = d.plusDays(1)) {
            tradingDay(d).ifPresent(days::add);
        }
        return days;
    }

    public boolean isOpen(Instant at) {
        LocalDate date = at.atZone(MarketTime.ZONE).toLocalDate();
        return tradingDay(date).map(d -> !at.isBefore(d.open().toInstant()) && at.isBefore(d.close().toInstant()))
                .orElse(false);
    }

    /** The close of the session on {@code date}, or empty when it is not a trading day. */
    public Optional<Instant> closeOf(LocalDate date) {
        return tradingDay(date).map(d -> d.close().toInstant());
    }

    public MarketClock clock(Instant at) {
        boolean open = isOpen(at);
        LocalDate date = at.atZone(MarketTime.ZONE).toLocalDate();
        Instant nextOpen = null;
        for (LocalDate d = date; nextOpen == null && d.isBefore(date.plusDays(15)); d = d.plusDays(1)) {
            Optional<TradingDay> day = tradingDay(d);
            if (day.isPresent() && day.get().open().toInstant().isAfter(at)) {
                nextOpen = day.get().open().toInstant();
            }
        }
        Instant nextClose = null;
        for (LocalDate d = date; nextClose == null && d.isBefore(date.plusDays(15)); d = d.plusDays(1)) {
            Optional<TradingDay> day = tradingDay(d);
            if (day.isPresent() && day.get().close().toInstant().isAfter(at)) {
                nextClose = day.get().close().toInstant();
            }
        }
        return new MarketClock(at, open, nextOpen, nextClose);
    }

    private LocalDate nextTradingDate(LocalDate date) {
        LocalDate d = date.plusDays(1);
        while (d.getDayOfWeek() == DayOfWeek.SATURDAY || d.getDayOfWeek() == DayOfWeek.SUNDAY || holidays.contains(d)) {
            d = d.plusDays(1);
        }
        return d;
    }
}
