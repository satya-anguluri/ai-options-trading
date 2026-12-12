package com.aioptionstrading.paper.app;

import static org.assertj.core.api.Assertions.assertThat;

import com.aioptionstrading.paper.PaperSessionCalendar;
import java.time.LocalDate;
import java.util.Set;
import org.junit.jupiter.api.Test;

class NyseHolidaysTest {

    private static LocalDate d(String s) {
        return LocalDate.parse(s);
    }

    @Test
    void matchesThePublishedHolidaysFor2026And2027() {
        assertThat(NyseHolidays.holidays(2026)).containsExactlyInAnyOrder(d("2026-01-01"), d("2026-01-19"),
                d("2026-02-16"), d("2026-04-03"), d("2026-05-25"), d("2026-06-19"), d("2026-07-03"),
                d("2026-09-07"), d("2026-11-26"), d("2026-12-25"));
        assertThat(NyseHolidays.holidays(2027)).containsExactlyInAnyOrder(d("2027-01-01"), d("2027-01-18"),
                d("2027-02-15"), d("2027-03-26"), d("2027-05-31"), d("2027-06-18"), d("2027-07-05"),
                d("2027-09-06"), d("2027-11-25"), d("2027-12-24"));
    }

    @Test
    void aSaturdayNewYearIsNotMovedIntoTheYearBefore() {
        assertThat(NyseHolidays.holidays(2022)).doesNotContain(d("2021-12-31"));
    }

    @Test
    void earlyClosesSkipDaysThatAreHolidaysOrWeekends() {
        PaperSessionCalendar calendar = NyseHolidays.calendar(2026, 2027, Set.of(d("2027-01-08")));
        assertThat(calendar.tradingDay(d("2026-11-27")).orElseThrow().close().getHour()).isEqualTo(13);
        assertThat(calendar.tradingDay(d("2026-12-24")).orElseThrow().close().getHour()).isEqualTo(13);
        assertThat(calendar.tradingDay(d("2026-07-03"))).isEmpty();
        assertThat(calendar.tradingDay(d("2027-12-24"))).isEmpty();
        assertThat(calendar.tradingDay(d("2027-01-08"))).isEmpty();
        assertThat(calendar.tradingDay(d("2027-01-11")).orElseThrow().close().getHour()).isEqualTo(16);
    }

    @Test
    void easterIsRight() {
        assertThat(NyseHolidays.easter(2024)).isEqualTo(d("2024-03-31"));
        assertThat(NyseHolidays.easter(2025)).isEqualTo(d("2025-04-20"));
        assertThat(NyseHolidays.easter(2028)).isEqualTo(d("2028-04-16"));
    }
}
