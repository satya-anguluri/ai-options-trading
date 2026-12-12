package com.aioptionstrading.entry;

import com.aioptionstrading.risk.CapitalGuardian;
import com.aioptionstrading.risk.RiskPolicy;
import com.aioptionstrading.risk.RiskState;
import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

/**
 * A bullish XYZ debit spread costing about $200 a unit, which is also its worst-case loss. The plan
 * buys 4 units, may add 3 and then 2, and may lose at most $2,000 in all.
 */
final class EntryFixtures {

    static final Instant NOW = Instant.parse("2027-01-04T15:00:00Z");
    static final LocalDate FEB = LocalDate.parse("2027-02-19");
    static final AdaptiveEntryEngine ENGINE = new AdaptiveEntryEngine(EntryPolicy.defaults(),
            new CapitalGuardian(RiskPolicy.defaults()));

    private EntryFixtures() {
    }

    static EntryPlan plan() {
        return plan(List.of(3, 2), new BigDecimal("1000"));
    }

    static EntryPlan plan(List<Integer> additions, BigDecimal reservedCash) {
        return new EntryPlan("pos-xyz", "XYZ", "Tech", "megacap", "bull-call-spread@1", new BigDecimal("2000"),
                reservedCash, 4, additions, List.of(AdditionKind.values()), 10, Duration.ofHours(1),
                new BigDecimal("0.10"), new BigDecimal("0.10"), new BigDecimal("0.25"),
                List.of(Invalidation.below("95", "XYZ below $95"),
                        Invalidation.by(Instant.parse("2027-02-01T21:00:00Z"), "No move by February 1")),
                NOW);
    }

    static EntryQuote quote(String price, Instant at) {
        return quote(price, price, FEB, at);
    }

    static EntryQuote quote(String price, String maxLoss, LocalDate expiration, Instant at) {
        BigDecimal p = new BigDecimal(price);
        return new EntryQuote(p, new BigDecimal(maxLoss), p, new BigDecimal("30"), BigDecimal.ONE,
                new BigDecimal("150"), true, true, expiration, at);
    }

    static EntryEvidence evidence(Instant now) {
        return evidence(now, EntryEvidence.Thesis.VALID, EntryEvidence.Trend.WITH, "102", now.minusSeconds(600));
    }

    static EntryEvidence evidence(Instant now, EntryEvidence.Thesis thesis, EntryEvidence.Trend trend,
            String underlying, Instant thesisCheckedAt) {
        return new EntryEvidence(now, thesis, thesisCheckedAt, trend, false, true, false, new BigDecimal(underlying),
                now.minusSeconds(60));
    }

    /** $100,000 equity, all cash, read 30 seconds before {@code at}. */
    static RiskState flat(Instant at) {
        return state(at, "100000");
    }

    static RiskState state(Instant at, String equity) {
        BigDecimal e = new BigDecimal(equity);
        return new RiskState(at.minusSeconds(30), e, e, BigDecimal.ZERO, e, BigDecimal.ZERO, BigDecimal.ZERO, e,
                List.of(), true);
    }

    /** Four units bought at $200 at {@code NOW}. */
    static EntryState started() {
        return EntryState.initial(4, quote("200", NOW), NOW);
    }
}
