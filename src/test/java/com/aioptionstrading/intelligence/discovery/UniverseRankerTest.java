package com.aioptionstrading.intelligence.discovery;

import static org.assertj.core.api.Assertions.assertThat;

import com.aioptionstrading.marketdata.DataProvenance;
import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import org.junit.jupiter.api.Test;

class UniverseRankerTest {

    private static final Instant NOW = Instant.parse("2026-12-11T13:30:00Z");
    private final UniverseRanker ranker = new UniverseRanker(DiscoveryPolicy.defaults());

    private static UniverseCandidate c(String t, Long optVol, Long oi, String spread, Integer alerts) {
        return new UniverseCandidate(t, UniverseCandidate.Kind.STOCK, 5_000_000L, optVol, oi,
                spread == null ? null : new BigDecimal(spread), alerts,
                new DataProvenance("unusual_whales", "/test", NOW.minusSeconds(60), NOW));
    }

    @Test
    void ranksMoreLiquidAndActiveNamesFirst() {
        RankedUniverse u = ranker.rank(List.of(
                c("THIN", 20_000L, 60_000L, "0.08", 0),
                c("DEEP", 900_000L, 5_000_000L, "0.01", 12),
                c("MID", 200_000L, 800_000L, "0.03", 4)), NOW);
        assertThat(u.tickers()).containsExactly("DEEP", "MID", "THIN");
        assertThat(u.included().get(0).score()).isEqualTo(1.0);
    }

    @Test
    void floorsExcludeIlliquidWideOrStaleNamesWithReasons() {
        UniverseCandidate stale = new UniverseCandidate("OLD", UniverseCandidate.Kind.ETF, 5_000_000L, 900_000L,
                5_000_000L, new BigDecimal("0.01"), 1,
                new DataProvenance("unusual_whales", "/test", NOW.minus(Duration.ofDays(10)), NOW));
        RankedUniverse u = ranker.rank(List.of(
                c("OK", 900_000L, 5_000_000L, "0.01", 1),
                c("WIDE", 900_000L, 5_000_000L, "0.25", 1),
                c("LOWOI", 900_000L, 100L, "0.01", 1),
                c("NOOPT", null, null, "0.01", 1),
                stale), NOW);
        assertThat(u.tickers()).containsExactly("OK");
        assertThat(u.excluded()).extracting(RankedUniverse.Excluded::ticker)
                .containsExactlyInAnyOrder("WIDE", "LOWOI", "NOOPT", "OLD");
        assertThat(u.excluded()).allSatisfy(e -> assertThat(e.reasons()).isNotEmpty());
    }

    @Test
    void missingMetricsEarnNoCreditAndAreReported() {
        RankedUniverse u = ranker.rank(List.of(
                c("FULL", 500_000L, 2_000_000L, "0.02", 3),
                c("NOSPREAD", 500_000L, 2_000_000L, null, 3)), NOW);
        assertThat(u.tickers()).containsExactly("FULL", "NOSPREAD");
        assertThat(u.included().get(1).missing()).containsExactly("spread");
    }

    @Test
    void sameInputsInAnyOrderGiveTheSameRanking() {
        List<UniverseCandidate> list = new ArrayList<>(List.of(
                c("A", 500_000L, 2_000_000L, "0.02", 3),
                c("B", 500_000L, 2_000_000L, "0.02", 3),
                c("C", 100_000L, 900_000L, "0.04", 1)));
        RankedUniverse first = ranker.rank(list, NOW);
        Collections.reverse(list);
        assertThat(ranker.rank(list, NOW)).isEqualTo(first);
        assertThat(first.tickers()).containsExactly("A", "B", "C");
    }

    @Test
    void keepsOnlyTheTopResultsAndDeduplicates() {
        UniverseRanker top2 = new UniverseRanker(new DiscoveryPolicy("t", 0, 0, 0, BigDecimal.ONE, Duration.ofDays(1),
                2, 0.25, 0.25, 0.25, 0.25));
        RankedUniverse u = top2.rank(List.of(
                c("A", 3L, 3L, "0.01", 3), c("a", 1L, 1L, "0.5", 0), c("B", 2L, 2L, "0.02", 2), c("C", 1L, 1L, "0.03", 1)),
                NOW);
        assertThat(u.tickers()).containsExactly("A", "B");
        assertThat(u.excluded()).extracting(RankedUniverse.Excluded::ticker).containsExactly("C");
    }

    @Test
    void partialOptionTotalsCanPassAFloorButNeverFailOne() {
        DataProvenance p = new DataProvenance("unusual_whales", "/test", NOW.minusSeconds(60), NOW);
        UniverseCandidate partialLow = new UniverseCandidate("PART", UniverseCandidate.Kind.STOCK, 5_000_000L, 100L,
                100L, new BigDecimal("0.02"), 1, p, true);
        UniverseCandidate completeLow = new UniverseCandidate("FULL", UniverseCandidate.Kind.STOCK, 5_000_000L, 100L,
                100L, new BigDecimal("0.02"), 1, p, false);
        RankedUniverse u = ranker.rank(List.of(partialLow, completeLow), NOW);
        assertThat(u.tickers()).containsExactly("PART");
        assertThat(u.included().get(0).missing()).anyMatch(m -> m.contains("full-chain option totals"));
        assertThat(u.excluded()).singleElement().satisfies(e -> assertThat(e.ticker()).isEqualTo("FULL"));
    }
}
