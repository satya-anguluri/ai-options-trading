package com.aioptionstrading.exit;

import com.aioptionstrading.decision.DecisionType;
import com.aioptionstrading.market.OccSymbol;
import com.aioptionstrading.risk.CapitalGuardian;
import com.aioptionstrading.risk.RiskPolicy;
import com.aioptionstrading.risk.RiskState;
import com.aioptionstrading.risk.TradeProposal;
import com.aioptionstrading.strategy.evaluation.Holding;
import com.aioptionstrading.strategy.evaluation.PositionGreeks;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;

/**
 * A bull call spread on XYZ: long the 100 call, short the 105 call, paid $200 a unit, so it can
 * make $300 and lose $200 per unit. Gains below are per unit.
 */
final class ExitFixtures {

    static final Instant NOW = Instant.parse("2027-01-04T15:00:00Z");
    static final LocalDate FEB = LocalDate.parse("2027-02-19");
    static final OccSymbol LONG_FEB = OccSymbol.parse("XYZ270219C00100000");
    static final OccSymbol SHORT_FEB = OccSymbol.parse("XYZ270219C00105000");
    static final OccSymbol LONG_MAR = OccSymbol.parse("XYZ270319C00100000");
    static final OccSymbol SHORT_MAR = OccSymbol.parse("XYZ270319C00105000");

    static final AdaptiveExitEngine ENGINE = new AdaptiveExitEngine(ExitPolicy.defaults(),
            new CapitalGuardian(RiskPolicy.defaults()));

    private ExitFixtures() {
    }

    static ManagedPosition spread(int units, String gain) {
        return spread(units, gain, FEB, List.of(), NOW);
    }

    static ManagedPosition spread(int units, String gain, LocalDate expiration, List<ManagedPosition.ShortLeg> shortLegs,
            Instant quotedAt) {
        BigDecimal entry = new BigDecimal("200");
        OccSymbol longLeg = expiration.equals(FEB) ? LONG_FEB : OccSymbol.parse("XYZ" + yymmdd(expiration) + "C00100000");
        OccSymbol shortLeg = expiration.equals(FEB) ? SHORT_FEB : OccSymbol.parse("XYZ" + yymmdd(expiration) + "C00105000");
        return new ManagedPosition("pos-1", "XYZ", "Tech", "megacap", units, entry, entry.add(new BigDecimal(gain)),
                new BigDecimal("300"), new BigDecimal("200"), expiration,
                new PositionGreeks(new BigDecimal("30"), BigDecimal.ONE, new BigDecimal("-2"), BigDecimal.ONE, false),
                shortLegs, List.of(Holding.contracts(longLeg, units), Holding.contracts(shortLeg, -units)), quotedAt);
    }

    static String yymmdd(LocalDate d) {
        return String.format("%02d%02d%02d", d.getYear() % 100, d.getMonthValue(), d.getDayOfMonth());
    }

    static ExitContext.ContextBuilder supportive() {
        return new ExitContext.ContextBuilder(NOW).thesis(ExitContext.Thesis.VALID).trend(ExitContext.Trend.WITH)
                .evidenceAsOf(NOW.minusSeconds(60));
    }

    static ExitContext.ContextBuilder neutral() {
        return new ExitContext.ContextBuilder(NOW).thesis(ExitContext.Thesis.VALID).trend(ExitContext.Trend.NEUTRAL)
                .evidenceAsOf(NOW.minusSeconds(60));
    }

    /** $100,000 equity, all cash, nothing open, read 30 seconds ago. */
    static RiskState flat() {
        return new RiskState(NOW.minusSeconds(30), new BigDecimal("100000"), new BigDecimal("100000"), BigDecimal.ZERO,
                new BigDecimal("100000"), BigDecimal.ZERO, BigDecimal.ZERO, new BigDecimal("100000"), List.of(), true);
    }

    /** Roll the same spread out to March. */
    static RollCandidate rollToMarch(int units) {
        return new RollCandidate(RollCandidate.Kind.ROLL, "the March 100/105 call spread",
                List.of(Holding.contracts(LONG_MAR, units), Holding.contracts(SHORT_MAR, -units)),
                new BigDecimal("100000"), Map.of(LONG_MAR, new BigDecimal("4.00")), spreadProposal(units));
    }

    static TradeProposal spreadProposal(int units) {
        return new TradeProposal(DecisionType.ROLL, "XYZ", "Tech", "megacap", units, new BigDecimal("200"),
                new BigDecimal("200"), new BigDecimal("30"), BigDecimal.ONE, new BigDecimal("150"), true, true);
    }
}
