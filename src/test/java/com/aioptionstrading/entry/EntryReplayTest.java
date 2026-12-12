package com.aioptionstrading.entry;

import static com.aioptionstrading.entry.EntryFixtures.ENGINE;
import static com.aioptionstrading.entry.EntryFixtures.NOW;
import static com.aioptionstrading.entry.EntryFixtures.evidence;
import static com.aioptionstrading.entry.EntryFixtures.flat;
import static com.aioptionstrading.entry.EntryFixtures.plan;
import static com.aioptionstrading.entry.EntryFixtures.quote;
import static com.aioptionstrading.entry.EntryFixtures.state;
import static org.assertj.core.api.Assertions.assertThat;

import com.aioptionstrading.entry.EntryEvidence.Thesis;
import com.aioptionstrading.entry.EntryEvidence.Trend;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

/** The same paths through the entry engine and through buying all 9 units at once. */
class EntryReplayTest {

    private final EntryReplay replay = new EntryReplay(ENGINE, at -> flat(at));

    private static Instant hour(int h) {
        return NOW.plus(Duration.ofHours(h));
    }

    private static EntryReplay.Step step(int h, String price, String underlying, Trend trend, Thesis thesis) {
        Instant at = hour(h);
        return new EntryReplay.Step(quote(price, at), evidence(at, thesis, trend, underlying, at.minusSeconds(60)));
    }

    @Test
    void inARisingMarketItBuysLessThanASingleEntryButAtAHigherAverage() {
        List<EntryReplay.Step> path = List.of(step(0, "200", "102", Trend.WITH, Thesis.VALID),
                step(2, "225", "105", Trend.WITH, Thesis.VALID), step(4, "250", "108", Trend.WITH, Thesis.VALID),
                step(6, "280", "111", Trend.WITH, Thesis.VALID));

        EntryReplay.Outcome adaptive = replay.adaptive(plan(), path);
        EntryReplay.Outcome single = replay.single(plan(), path);

        // 4 at $200, averaging up 3 at $225, then only 1 at $250 because the $1,000 reserved for additions
        // runs out: $1,725 for 8 units, worth $2,240.
        assertThat(adaptive.units()).isEqualTo(8);
        assertThat(adaptive.costBasis()).isEqualByComparingTo("1725");
        assertThat(adaptive.averageCost()).isEqualByComparingTo("215.625");
        assertThat(adaptive.gain()).isEqualByComparingTo("515");
        assertThat(single.gain()).isEqualByComparingTo("720");
    }

    @Test
    void whenTheThesisFailsItRisksFarLessThanASingleEntry() {
        List<EntryReplay.Step> path = List.of(step(0, "200", "102", Trend.WITH, Thesis.VALID),
                step(2, "175", "99", Trend.NEUTRAL, Thesis.VALID), step(4, "150", "96", Trend.AGAINST, Thesis.WEAKENED),
                step(6, "120", "94", Trend.AGAINST, Thesis.WEAKENED), step(8, "90", "90", Trend.AGAINST, Thesis.WEAKENED));

        EntryReplay.Outcome adaptive = replay.adaptive(plan(), path);
        EntryReplay.Outcome single = replay.single(plan(), path);

        // A re-checked thesis allows one average down (3 at $175); the weakened thesis allows no more, and the
        // $95 invalidation closes all 7 units at $120: $1,325 paid, $840 back. The single entry rides to $90.
        assertThat(adaptive.units()).isEqualTo(7);
        assertThat(adaptive.exited()).isTrue();
        assertThat(adaptive.trades()).extracting(EntryDecision::action)
                .containsExactly(EntryAction.ENTER, EntryAction.ADD, EntryAction.EXIT);
        assertThat(adaptive.gain()).isEqualByComparingTo("-485");
        assertThat(single.gain()).isEqualByComparingTo("-990");
    }

    @Test
    void noEntryAtAllWhenTheThesisNeverQualifies() {
        List<EntryReplay.Step> path = new ArrayList<>();
        for (int h = 0; h < 4; h++) {
            path.add(step(h, "200", "102", Trend.NEUTRAL, Thesis.WEAKENED));
        }

        EntryReplay.Outcome adaptive = replay.adaptive(plan(), path);

        assertThat(adaptive.units()).isZero();
        assertThat(adaptive.trades()).isEmpty();
    }

    @Test
    void theGuardianSeesWhatTheReplayHasAlreadyBought() {
        // On $50,000 the per-position limit is $1,000. The first 4 units risk $800, so adding 3 at $225 would
        // breach it; judged alone, as before, the addition would have passed.
        EntryReplay small = new EntryReplay(ENGINE, at -> state(at, "50000"));
        List<EntryReplay.Step> path = List.of(step(0, "200", "102", Trend.WITH, Thesis.VALID),
                step(2, "225", "105", Trend.WITH, Thesis.VALID));

        EntryReplay.Outcome adaptive = small.adaptive(plan(), path);

        assertThat(adaptive.units()).isEqualTo(4);
        assertThat(adaptive.trades()).extracting(EntryDecision::action).containsExactly(EntryAction.ENTER);
    }
}
