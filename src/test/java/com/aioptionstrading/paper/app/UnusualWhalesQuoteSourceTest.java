package com.aioptionstrading.paper.app;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.aioptionstrading.market.OccSymbol;
import com.aioptionstrading.market.OptionRight;
import com.aioptionstrading.marketdata.DataProvenance;
import com.aioptionstrading.marketdata.OptionContractSnapshot;
import com.aioptionstrading.marketdata.SessionClose;
import com.aioptionstrading.marketdata.UnderlyingQuote;
import com.aioptionstrading.marketdata.unusualwhales.UnusualWhalesException;
import com.aioptionstrading.marketdata.unusualwhales.UnusualWhalesMarketData;
import com.aioptionstrading.paper.PaperQuote;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import org.junit.jupiter.api.Test;

class UnusualWhalesQuoteSourceTest {

    private static final Instant NOW = Instant.parse("2026-12-14T16:00:00Z");
    private static final LocalDate EXPIRY = LocalDate.of(2027, 3, 19);
    private static final OccSymbol CALL = new OccSymbol("SPY", EXPIRY, OptionRight.CALL, new BigDecimal("600"));
    private static final OccSymbol PUT = new OccSymbol("SPY", EXPIRY, OptionRight.PUT, new BigDecimal("560"));

    private final UnusualWhalesMarketData data = mock(UnusualWhalesMarketData.class);
    private final Clock clock = Clock.fixed(NOW, ZoneOffset.UTC);
    private final UnusualWhalesQuoteSource quotes = new UnusualWhalesQuoteSource(data, Duration.ofMinutes(1),
            Duration.ofMinutes(15), NyseHolidays.calendar(2026, 2027, java.util.Set.of()), clock);

    private static DataProvenance at(Instant t) {
        return new DataProvenance("unusual-whales", "test", t, NOW);
    }

    private static OptionContractSnapshot contract(OccSymbol s, String bid, String ask) {
        return contract(s, bid, ask, NOW.minusSeconds(30));
    }

    private static OptionContractSnapshot contract(OccSymbol s, String bid, String ask, Instant lastTrade) {
        return new OptionContractSnapshot(s, bid == null ? null : new BigDecimal(bid),
                ask == null ? null : new BigDecimal(ask), null, null, null, null, null, null, null, null, null,
                null, null, null, null, lastTrade == null ? null : at(lastTrade), null);
    }

    @Test
    void oneChainReadServesEveryContractInTheExpiryUntilItAges() {
        when(data.optionChain("SPY", EXPIRY, 2)).thenReturn(new UnusualWhalesMarketData.OptionChain("SPY",
                List.of(contract(CALL, "4.10", "4.20"), contract(PUT, "3.00", "3.10")), true, 0));

        PaperQuote call = quotes.option(CALL, NOW).orElseThrow();
        assertThat(call.bid()).isEqualByComparingTo("4.10");
        assertThat(call.ask()).isEqualByComparingTo("4.20");
        assertThat(call.asOf()).isEqualTo(NOW.minusSeconds(30));
        assertThat(quotes.option(PUT, NOW)).isPresent();
        verify(data, times(1)).optionChain("SPY", EXPIRY, 2);
    }

    @Test
    void aContractWithoutBothSidesOrMissingFromTheChainHasNoQuote() {
        OccSymbol other = new OccSymbol("SPY", EXPIRY, OptionRight.CALL, new BigDecimal("700"));
        when(data.optionChain("SPY", EXPIRY, 2)).thenReturn(new UnusualWhalesMarketData.OptionChain("SPY",
                List.of(contract(CALL, null, "4.20")), true, 0));
        assertThat(quotes.option(CALL, NOW)).isEmpty();
        assertThat(quotes.option(other, NOW)).isEmpty();
    }

    @Test
    void aProviderErrorIsNoQuoteRatherThanAFailedRun() {
        when(data.optionChain(anyString(), any(), anyInt())).thenThrow(new UnusualWhalesException("chain", 503, "down"));
        assertThat(quotes.option(CALL, NOW)).isEmpty();
        when(data.quote("SPY")).thenThrow(new UnusualWhalesException("quote", 503, "down"));
        assertThat(quotes.underlying("SPY", NOW)).isEmpty();
    }

    @Test
    void aRecentMomentUsesTheLatestPriceAndAnEarlierOneThatDaysClose() {
        when(data.quote("SPY")).thenReturn(new UnderlyingQuote("SPY", new BigDecimal("601.25"), null, null, null,
                null, null, "regular", at(NOW)));
        when(data.regularSessionClose("SPY", LocalDate.of(2026, 12, 11))).thenReturn(
                new SessionClose("SPY", LocalDate.of(2026, 12, 11), new BigDecimal("598.40"), at(NOW)));

        assertThat(quotes.underlying("SPY", NOW.minusSeconds(60))).contains(new BigDecimal("601.25"));
        // Friday's 4 p.m. close in New York, settled on Monday.
        assertThat(quotes.underlying("SPY", Instant.parse("2026-12-11T21:00:00Z"))).contains(new BigDecimal("598.40"));
        verify(data, times(1)).quote("SPY");
        verify(data, never()).regularSessionClose("SPY", LocalDate.of(2026, 12, 14));
    }

    @Test
    void aContractThatHasNotTradedTodayHasNoQuoteEvenFromAFreshChain() {
        when(data.optionChain("SPY", EXPIRY, 2)).thenReturn(new UnusualWhalesMarketData.OptionChain("SPY",
                List.of(contract(CALL, "4.10", "4.20", Instant.parse("2026-12-11T20:59:00Z")),
                        contract(PUT, "3.00", "3.10", null)), true, 0));
        assertThat(quotes.option(CALL, NOW)).isEmpty();
        assertThat(quotes.option(PUT, NOW)).isEmpty();
    }

    @Test
    void aLatestPriceFromOutsideTheSessionOrTooOldIsNoPrice() {
        when(data.quote("SPY")).thenReturn(new UnderlyingQuote("SPY", new BigDecimal("601.25"), null, null, null,
                null, null, "postmarket", at(Instant.parse("2026-12-11T21:30:00Z"))));
        assertThat(quotes.underlying("SPY", NOW)).isEmpty();
        when(data.quote("SPY")).thenReturn(new UnderlyingQuote("SPY", new BigDecimal("601.25"), null, null, null,
                null, null, "regular", at(NOW.minus(Duration.ofMinutes(20)))));
        assertThat(quotes.underlying("SPY", NOW)).isEmpty();
    }

    @Test
    void anExpirationSettledMinutesAfterTheCloseUsesTheCloseAndWaitsForIt() {
        Instant close = Instant.parse("2026-12-14T21:00:00Z");
        UnusualWhalesQuoteSource afterClose = new UnusualWhalesQuoteSource(data, Duration.ofMinutes(1),
                Duration.ofMinutes(15), NyseHolidays.calendar(2026, 2027, java.util.Set.of()),
                Clock.fixed(close.plus(Duration.ofMinutes(5)), ZoneOffset.UTC));
        when(data.quote("SPY")).thenReturn(new UnderlyingQuote("SPY", new BigDecimal("600.20"), null, null, null,
                null, null, "postmarket", at(close.plus(Duration.ofMinutes(4)))));
        when(data.regularSessionClose("SPY", LocalDate.of(2026, 12, 14))).thenReturn(null);

        assertThat(afterClose.underlying("SPY", close)).isEmpty();

        when(data.regularSessionClose("SPY", LocalDate.of(2026, 12, 14))).thenReturn(
                new SessionClose("SPY", LocalDate.of(2026, 12, 14), new BigDecimal("599.95"), at(close)));
        assertThat(afterClose.underlying("SPY", close)).contains(new BigDecimal("599.95"));
        verify(data, never()).quote("SPY");
    }
}
