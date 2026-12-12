package com.aioptionstrading.paper.app;

import com.aioptionstrading.paper.PaperSessionCalendar;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.Month;
import java.time.temporal.TemporalAdjusters;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

/**
 * The New York Stock Exchange's regular full holidays and 1 p.m. early closes, worked out from the
 * exchange's published rules. One-off closures, such as a national day of mourning, are not known
 * in advance; add them with {@code extraHolidays}.
 */
public final class NyseHolidays {

    static final LocalTime EARLY_CLOSE = LocalTime.of(13, 0);

    private NyseHolidays() {
    }

    /** A session calendar covering the given years plus any extra closed days. */
    public static PaperSessionCalendar calendar(int fromYear, int toYear, Set<LocalDate> extraHolidays) {
        Set<LocalDate> holidays = new HashSet<>(extraHolidays);
        Map<LocalDate, LocalTime> early = new HashMap<>();
        for (int year = fromYear; year <= toYear; year++) {
            holidays.addAll(holidays(year));
            early.putAll(earlyCloses(year));
        }
        early.keySet().removeAll(holidays);
        return new PaperSessionCalendar(holidays, early);
    }

    static Set<LocalDate> holidays(int year) {
        Set<LocalDate> days = new HashSet<>();
        // New Year's Day on a Saturday is not moved back into the previous year.
        LocalDate newYear = LocalDate.of(year, 1, 1);
        if (newYear.getDayOfWeek() != DayOfWeek.SATURDAY) {
            days.add(observed(newYear));
        }
        days.add(nth(year, Month.JANUARY, DayOfWeek.MONDAY, 3));
        days.add(nth(year, Month.FEBRUARY, DayOfWeek.MONDAY, 3));
        days.add(easter(year).minusDays(2));
        days.add(LocalDate.of(year, Month.MAY, 1).with(TemporalAdjusters.lastInMonth(DayOfWeek.MONDAY)));
        if (year >= 2022) {
            days.add(observed(LocalDate.of(year, Month.JUNE, 19)));
        }
        days.add(observed(LocalDate.of(year, Month.JULY, 4)));
        days.add(nth(year, Month.SEPTEMBER, DayOfWeek.MONDAY, 1));
        days.add(nth(year, Month.NOVEMBER, DayOfWeek.THURSDAY, 4));
        days.add(observed(LocalDate.of(year, Month.DECEMBER, 25)));
        return days;
    }

    static Map<LocalDate, LocalTime> earlyCloses(int year) {
        Map<LocalDate, LocalTime> days = new HashMap<>();
        LocalDate july3 = LocalDate.of(year, Month.JULY, 3);
        if (isWeekday(july3) && july3.getDayOfWeek() != DayOfWeek.FRIDAY) {
            days.put(july3, EARLY_CLOSE);
        }
        days.put(nth(year, Month.NOVEMBER, DayOfWeek.THURSDAY, 4).plusDays(1), EARLY_CLOSE);
        LocalDate christmasEve = LocalDate.of(year, Month.DECEMBER, 24);
        if (isWeekday(christmasEve)) {
            days.put(christmasEve, EARLY_CLOSE);
        }
        return days;
    }

    /** Saturday holidays move to Friday and Sunday holidays to Monday. */
    private static LocalDate observed(LocalDate day) {
        return switch (day.getDayOfWeek()) {
            case SATURDAY -> day.minusDays(1);
            case SUNDAY -> day.plusDays(1);
            default -> day;
        };
    }

    private static LocalDate nth(int year, Month month, DayOfWeek dow, int n) {
        return LocalDate.of(year, month, 1).with(TemporalAdjusters.dayOfWeekInMonth(n, dow));
    }

    private static boolean isWeekday(LocalDate day) {
        return day.getDayOfWeek() != DayOfWeek.SATURDAY && day.getDayOfWeek() != DayOfWeek.SUNDAY;
    }

    /** Western Easter Sunday (anonymous Gregorian algorithm). */
    static LocalDate easter(int year) {
        int a = year % 19;
        int b = year / 100;
        int c = year % 100;
        int d = b / 4;
        int e = b % 4;
        int f = (b + 8) / 25;
        int g = (b - f + 1) / 3;
        int h = (19 * a + b - d - g + 15) % 30;
        int i = c / 4;
        int k = c % 4;
        int l = (32 + 2 * e + 2 * i - h - k) % 7;
        int m = (a + 11 * h + 22 * l) / 451;
        int month = (h + l - 7 * m + 114) / 31;
        int day = ((h + l - 7 * m + 114) % 31) + 1;
        return LocalDate.of(year, month, day);
    }
}
