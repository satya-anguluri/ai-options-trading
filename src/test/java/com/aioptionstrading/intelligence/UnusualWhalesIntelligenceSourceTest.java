package com.aioptionstrading.intelligence;

import static com.aioptionstrading.intelligence.Fixtures.NOW;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.aioptionstrading.intelligence.discovery.DiscoveryPolicy;
import com.aioptionstrading.intelligence.discovery.UniverseRanker;
import com.aioptionstrading.market.OccSymbol;
import com.aioptionstrading.market.OptionRight;
import com.aioptionstrading.marketdata.DataProvenance;
import com.aioptionstrading.marketdata.FlowAlert;
import com.aioptionstrading.marketdata.ImpliedVolatilityPoint;
import com.aioptionstrading.marketdata.NewsHeadline;
import com.aioptionstrading.marketdata.OptionContractSnapshot;
import com.aioptionstrading.marketdata.SessionClose;
import com.aioptionstrading.marketdata.UnderlyingQuote;
import com.aioptionstrading.marketdata.unusualwhales.UnusualWhalesException;
import com.aioptionstrading.marketdata.unusualwhales.UnusualWhalesMarketData;
import com.aioptionstrading.marketdata.unusualwhales.WhalesSignalPolicy;
import com.aioptionstrading.strategy.evaluation.MarketRegime;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;

class UnusualWhalesIntelligenceSourceTest {

    private static final LocalDate DAY = LocalDate.of(2026, 12, 11);
    private static final DataProvenance P = new DataProvenance("unusual_whales", "/t", NOW.minusSeconds(30),
            NOW.minusSeconds(5));

    private final UnusualWhalesMarketData data = mock(UnusualWhalesMarketData.class);

    private UnusualWhalesIntelligenceSource source(List<String> seeds) {
        return new UnusualWhalesIntelligenceSource(data, new UniverseRanker(DiscoveryPolicy.defaults()),
                WhalesSignalPolicy.defaults(),
                new UnusualWhalesIntelligenceSource.Settings(seeds, Set.of("SPY"), 10, Duration.ofHours(24), 0),
                Clock.fixed(NOW, ZoneOffset.UTC));
    }

    private static UnderlyingQuote quote(String t, String last) {
        return new UnderlyingQuote(t, new BigDecimal(last), null, null, null, new BigDecimal(last), 20_000_000L,
                "regular", P);
    }

    private static UnusualWhalesMarketData.OptionChain chain(String t, String strike) {
        OptionContractSnapshot c = new OptionContractSnapshot(
                new OccSymbol(t, DAY.plusDays(7), OptionRight.CALL, new BigDecimal(strike)),
                new BigDecimal("1.00"), new BigDecimal("1.04"), null, null, new BigDecimal("0.5"), null, null, null, null,
                null, null, 500_000L, 3_000_000L, null, null, P, null);
        return new UnusualWhalesMarketData.OptionChain(t, List.of(c), true, 0);
    }

    @Test
    void addsActiveFlowTickersToTheSeedsAndBuildsASnapshot() {
        FlowAlert alert = new FlowAlert("k1", "NVDA", new OccSymbol("NVDA", DAY.plusDays(7), OptionRight.CALL,
                new BigDecimal("150")), "RepeatedHits", new BigDecimal("900000"), new BigDecimal("800000"),
                new BigDecimal("100000"), 500L, 1000L, 2000L, new BigDecimal("148"), true, P);
        when(data.flowAlerts(eq(List.of()), any(), anyInt())).thenReturn(List.of(alert));
        when(data.quote("SPY")).thenReturn(quote("SPY", "600"));
        when(data.quote("NVDA")).thenReturn(quote("NVDA", "150"));
        when(data.optionChain(eq("SPY"), isNull(), eq(1))).thenReturn(chain("SPY", "600"));
        when(data.optionChain(eq("NVDA"), isNull(), eq(1))).thenReturn(chain("NVDA", "150"));
        when(data.impliedVolatility(anyString())).thenAnswer(inv -> List.of(new ImpliedVolatilityPoint(
                inv.getArgument(0), DAY, 30, new BigDecimal("0.2"), new BigDecimal("0.05"), new BigDecimal("40"), P)));
        when(data.earnings(anyString())).thenThrow(new UnusualWhalesException("/t", 503, "down"));

        UnusualWhalesIntelligenceSource.Collected c = source(List.of("SPY")).collect(IntelligencePhase.INTRADAY, DAY);

        assertThat(c.universe().tickers()).containsExactlyInAnyOrder("SPY", "NVDA");
        assertThat(c.snapshot().items()).extracting(EvidenceItem::id)
                .contains("SPY:quote", "SPY:iv:30", "NVDA:quote", "NVDA:iv:30")
                .anyMatch(id -> id.startsWith("NVDA:flow:"));
        assertThat(c.inputs().get("NVDA").lastPrice()).isEqualByComparingTo("150");
        assertThat(c.snapshot().takenAt()).isEqualTo(NOW);
        verify(data, never()).news(anyString(), anyInt());
    }

    private static ImpliedVolatilityPoint iv(String t, int days, String vol, String percentile, DataProvenance p) {
        return new ImpliedVolatilityPoint(t, DAY, days, vol == null ? null : new BigDecimal(vol),
                new BigDecimal("0.05"), new BigDecimal(percentile), p);
    }

    @Test
    void ivWithoutAVolatilityIsDroppedAndStaleIvNeverSetsTheRegime() {
        DataProvenance stale = new DataProvenance("unusual_whales", "/t", NOW.minus(Duration.ofDays(10)),
                NOW.minusSeconds(5));
        when(data.flowAlerts(any(), any(), anyInt())).thenReturn(List.of());
        when(data.quote("SPY")).thenReturn(quote("SPY", "600"));
        when(data.optionChain(eq("SPY"), isNull(), eq(1))).thenReturn(chain("SPY", "600"));
        // The stale 30-day point is nearest the target and says high IV; the fresh 60-day point says low.
        when(data.impliedVolatility("SPY")).thenReturn(List.of(iv("SPY", 30, "0.5", "95", stale),
                iv("SPY", 60, "0.1", "5", P), iv("SPY", 7, null, "50", P)));

        UnusualWhalesIntelligenceSource.Collected c = source(List.of("SPY")).collect(IntelligencePhase.INTRADAY, DAY);

        assertThat(c.snapshot().items()).extracting(EvidenceItem::id).contains("SPY:iv:30", "SPY:iv:60")
                .doesNotContain("SPY:iv:7");
        assertThat(c.inputs().get("SPY").regime().volatility()).isEqualTo(MarketRegime.Volatility.LOW);
    }

    @Test
    void aRepeatedHeadlineIsKeptOnceInsteadOfFailingTheReport() {
        when(data.flowAlerts(any(), any(), anyInt())).thenReturn(List.of());
        when(data.quote("SPY")).thenReturn(quote("SPY", "600"));
        when(data.optionChain(eq("SPY"), isNull(), eq(1))).thenReturn(chain("SPY", "600"));
        NewsHeadline h = new NewsHeadline("Fed holds", "wire", List.of("SPY"), false, null, P);
        when(data.news("SPY", 3)).thenReturn(List.of(h, h));

        UnusualWhalesIntelligenceSource source = new UnusualWhalesIntelligenceSource(data,
                new UniverseRanker(DiscoveryPolicy.defaults()), WhalesSignalPolicy.defaults(),
                new UnusualWhalesIntelligenceSource.Settings(List.of("SPY"), Set.of(), 10, Duration.ofHours(24), 3),
                Clock.fixed(NOW, ZoneOffset.UTC));
        UnusualWhalesIntelligenceSource.Collected c = source.collect(IntelligencePhase.INTRADAY, DAY);

        assertThat(c.snapshot().items()).filteredOn(i -> i.category() == EvidenceItem.Category.NEWS).hasSize(1);
    }

    @Test
    void theRankingFiguresOfEveryCandidateAreInTheSnapshot() {
        when(data.flowAlerts(any(), any(), anyInt())).thenReturn(List.of());
        when(data.quote("SPY")).thenReturn(quote("SPY", "600"));
        when(data.quote("THIN")).thenReturn(quote("THIN", "20"));
        when(data.optionChain(eq("SPY"), isNull(), eq(1))).thenReturn(chain("SPY", "600"));
        when(data.optionChain(eq("THIN"), isNull(), eq(1))).thenReturn(null);

        UnusualWhalesIntelligenceSource.Collected c = source(List.of("SPY", "THIN"))
                .collect(IntelligencePhase.INTRADAY, DAY);

        assertThat(c.universe().tickers()).containsExactly("SPY");
        assertThat(c.snapshot().items()).filteredOn(i -> i.category() == EvidenceItem.Category.DISCOVERY)
                .extracting(EvidenceItem::id).containsExactly("SPY:discovery", "THIN:discovery");
        assertThat(c.snapshot().items()).filteredOn(i -> i.id().equals("SPY:discovery")).singleElement()
                .satisfies(i -> assertThat(i.summary()).contains("option volume 500000", "open interest 3000000",
                        "median near-the-money spread 0.039216"));
    }

    @Test
    void aPartialChainGivesLowerBoundsNotAFailedFloor() {
        when(data.flowAlerts(any(), any(), anyInt())).thenReturn(List.of());
        when(data.quote("BIG")).thenReturn(quote("BIG", "100"));
        OptionContractSnapshot small = new OptionContractSnapshot(
                new OccSymbol("BIG", DAY.plusDays(7), OptionRight.CALL, new BigDecimal("100")),
                new BigDecimal("1.00"), new BigDecimal("1.04"), null, null, new BigDecimal("0.5"), null, null, null,
                null, null, null, 100L, 100L, null, null, P, null);
        when(data.optionChain(eq("BIG"), isNull(), eq(1))).thenReturn(
                new UnusualWhalesMarketData.OptionChain("BIG", List.of(small), false, 0));

        UnusualWhalesIntelligenceSource.Collected c = source(List.of("BIG")).collect(IntelligencePhase.INTRADAY, DAY);

        assertThat(c.universe().tickers()).containsExactly("BIG");
        assertThat(c.universe().included().get(0).missing()).anyMatch(m -> m.contains("full-chain option totals"));
        assertThat(c.snapshot().items()).filteredOn(i -> i.id().equals("BIG:discovery")).singleElement()
                .satisfies(i -> assertThat(i.summary()).contains("first page of the chain only"));
    }

    @Test
    void postMarketReadsTheRegularCloseForEveryPlannedTickerEvenOnesThatDroppedOut() {
        when(data.flowAlerts(any(), any(), anyInt())).thenReturn(List.of());
        when(data.quote("SPY")).thenReturn(quote("SPY", "600"));
        when(data.optionChain(eq("SPY"), isNull(), eq(1))).thenReturn(chain("SPY", "600"));
        when(data.regularSessionClose("SPY", DAY)).thenReturn(new SessionClose("SPY", DAY, new BigDecimal("598"), P));
        when(data.regularSessionClose("GONE", DAY)).thenReturn(new SessionClose("GONE", DAY, new BigDecimal("41"), P));
        when(data.regularSessionClose("LATE", DAY)).thenReturn(
                new SessionClose("LATE", DAY.minusDays(1), new BigDecimal("9"), P));

        UnusualWhalesIntelligenceSource.Collected c = source(List.of("SPY"))
                .collect(IntelligencePhase.POST_MARKET, DAY, Set.of("GONE", "LATE"));

        assertThat(c.universe().tickers()).containsExactly("SPY");
        assertThat(c.closes()).containsOnlyKeys("SPY", "GONE");
        assertThat(c.snapshot().items()).extracting(EvidenceItem::id).contains("SPY:close", "GONE:close")
                .doesNotContain("LATE:close");
        assertThat(source(List.of("SPY")).collect(IntelligencePhase.INTRADAY, DAY, Set.of("GONE")).closes()).isEmpty();
    }

    @Test
    void aTickerWhosePriceCannotBeReadIsLeftOut() {
        when(data.flowAlerts(any(), any(), anyInt())).thenReturn(List.of());
        when(data.quote("SPY")).thenThrow(new UnusualWhalesException("/t", 503, "down"));
        UnusualWhalesIntelligenceSource.Collected c = source(List.of("SPY")).collect(IntelligencePhase.PRE_MARKET, DAY);
        assertThat(c.universe().included()).isEmpty();
        assertThat(c.snapshot().items()).isEmpty();
        verify(data, never()).regularSessionClose(anyString(), any());
    }
}
