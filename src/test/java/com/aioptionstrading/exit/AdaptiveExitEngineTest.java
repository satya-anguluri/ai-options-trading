package com.aioptionstrading.exit;

import static com.aioptionstrading.exit.ExitFixtures.ENGINE;
import static com.aioptionstrading.exit.ExitFixtures.FEB;
import static com.aioptionstrading.exit.ExitFixtures.LONG_MAR;
import static com.aioptionstrading.exit.ExitFixtures.NOW;
import static com.aioptionstrading.exit.ExitFixtures.SHORT_FEB;
import static com.aioptionstrading.exit.ExitFixtures.SHORT_MAR;
import static com.aioptionstrading.exit.ExitFixtures.flat;
import static com.aioptionstrading.exit.ExitFixtures.neutral;
import static com.aioptionstrading.exit.ExitFixtures.rollToMarch;
import static com.aioptionstrading.exit.ExitFixtures.spread;
import static com.aioptionstrading.exit.ExitFixtures.spreadProposal;
import static com.aioptionstrading.exit.ExitFixtures.supportive;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.aioptionstrading.decision.DecisionType;
import com.aioptionstrading.decision.EvidenceType;
import com.aioptionstrading.exit.ExitContext.Thesis;
import com.aioptionstrading.exit.ExitContext.Trend;
import com.aioptionstrading.risk.KillSwitchState;
import com.aioptionstrading.risk.RiskVerdict;
import com.aioptionstrading.strategy.evaluation.Holding;
import com.aioptionstrading.strategy.evaluation.PositionGreeks;
import java.math.BigDecimal;
import java.time.Duration;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class AdaptiveExitEngineTest {

    private static ExitState best(String gain, int units) {
        return new ExitState(new BigDecimal(gain), units);
    }

    @Test
    void holdsWhenNoRuleApplies() {
        ExitDecision d = ENGINE.evaluate(spread(4, "20"), supportive().build(), null);

        assertThat(d.action()).isEqualTo(ExitAction.HOLD);
        assertThat(d.units()).isZero();
        assertThat(d.trailingStopGain()).isNull();
        assertThat(d.decisionType()).isEqualTo(DecisionType.HOLD);
        assertThat(d.nextState()).isEqualTo(new ExitState(new BigDecimal("20"), 4));
        assertThat(d.policyVersion()).isEqualTo("exit-v1");
    }

    @Test
    void decidesNothingWhileAnExitIsAlreadyWorking() {
        ExitDecision d = ENGINE.evaluate(spread(4, "-150"), supportive().workingExitOrder(true).build(), best("0", 4));

        assertThat(d.action()).isEqualTo(ExitAction.DEFER);
        assertThat(d.reasons()).containsExactly("An exit for this position is already proposed or working");
        assertThat(d.nextState()).isEqualTo(best("0", 4));
    }

    @Test
    void decidesNothingOnStaleOrFutureQuotes() {
        ManagedPosition stale = spread(4, "-150", FEB, List.of(), NOW.minus(Duration.ofMinutes(5)));
        ManagedPosition future = spread(4, "-150", FEB, List.of(), NOW.plusSeconds(5));

        assertThat(ENGINE.evaluate(stale, supportive().build(), null).action()).isEqualTo(ExitAction.DEFER);
        assertThat(ENGINE.evaluate(future, supportive().build(), null).action()).isEqualTo(ExitAction.DEFER);
    }

    @Test
    void anInvalidatedThesisClosesEverything() {
        ExitDecision d = ENGINE.evaluate(spread(4, "40"), supportive().thesis(Thesis.INVALIDATED).build(), null);

        assertThat(d.action()).isEqualTo(ExitAction.THESIS_EXIT);
        assertThat(d.units()).isEqualTo(4);
        assertThat(d.decisionType()).isEqualTo(DecisionType.EXIT);
    }

    @Test
    void closesAtTheStopLoss() {
        ExitDecision d = ENGINE.evaluate(spread(4, "-100"), supportive().build(), null);

        assertThat(d.action()).isEqualTo(ExitAction.LOSS_EXIT);
        assertThat(d.reasons()).anyMatch(r -> r.contains("Loss of 50% of risk reached the 50% stop"));
    }

    @Test
    void aWeakenedThesisTightensTheStop() {
        assertThat(ENGINE.evaluate(spread(4, "-60"), supportive().build(), null).action()).isEqualTo(ExitAction.HOLD);

        ExitDecision d = ENGINE.evaluate(spread(4, "-60"), supportive().thesis(Thesis.WEAKENED).build(), null);
        assertThat(d.action()).isEqualTo(ExitAction.LOSS_EXIT);
        assertThat(d.reasons()).anyMatch(r -> r.contains("30% stop for a weakened thesis"));
    }

    @Test
    void sellsHalfOfAMultiUnitPositionOnceAtThePartialLevel() {
        ExitDecision first = ENGINE.evaluate(spread(5, "100"), supportive().build(), null);
        assertThat(first.action()).isEqualTo(ExitAction.PARTIAL_SALE);
        assertThat(first.units()).isEqualTo(2);
        assertThat(first.decisionType()).isEqualTo(DecisionType.REDUCE);
        assertThat(first.reasons()).anyMatch(r -> r.contains("selling 2 of 5 units and keeping 3"));

        ExitDecision after = ENGINE.evaluate(spread(3, "110"), supportive().build(), first.nextState());
        assertThat(after.action()).isEqualTo(ExitAction.HOLD);
    }

    @Test
    void aCanceledPartialSaleIsOfferedAgain() {
        ExitDecision first = ENGINE.evaluate(spread(4, "100"), supportive().build(), null);
        ExitDecision again = ENGINE.evaluate(spread(4, "105"), supportive().build(), first.nextState());

        assertThat(again.action()).isEqualTo(ExitAction.PARTIAL_SALE);
        assertThat(again.units()).isEqualTo(2);
    }

    @Test
    void aSingleContractIsNeverSplit() {
        assertThat(ENGINE.evaluate(spread(1, "100"), supportive().build(), null).action()).isEqualTo(ExitAction.HOLD);
    }

    @Test
    void takesTheProfitTargetWhenTheTrendIsNeutral() {
        ExitDecision d = ENGINE.evaluate(spread(1, "160"), neutral().build(), null);

        assertThat(d.action()).isEqualTo(ExitAction.PROFIT_EXIT);
        assertThat(d.reasons()).anyMatch(r -> r.contains("53.3% of the maximum profit reached the 50% target"))
                .anyMatch(r -> r.contains("The trend is neutral"));
    }

    @Test
    void letsAWinnerRunUnderTrailingProtectionWhenEverythingSupportsIt() {
        ExitDecision d = ENGINE.evaluate(spread(1, "160"), supportive().build(), null);

        assertThat(d.action()).isEqualTo(ExitAction.HOLD);
        assertThat(d.trailingStopGain()).isEqualByComparingTo("104.00");
        assertThat(d.reasons()).anyMatch(r -> r.contains("letting it run to 80%"));
    }

    @Test
    void takesAlmostAllTheProfitEvenWhenItCouldRun() {
        ExitDecision d = ENGINE.evaluate(spread(1, "240"), supportive().build(), null);

        assertThat(d.action()).isEqualTo(ExitAction.PROFIT_EXIT);
        assertThat(d.reasons()).anyMatch(r -> r.contains("80% of the maximum profit is taken"));
    }

    @Test
    void trailingProtectionClosesAfterTooMuchIsGivenBack() {
        ExitDecision held = ENGINE.evaluate(spread(1, "140"), supportive().build(), best("200", 1));
        assertThat(held.action()).isEqualTo(ExitAction.HOLD);
        assertThat(held.trailingStopGain()).isEqualByComparingTo("130.00");

        ExitDecision d = ENGINE.evaluate(spread(1, "125"), supportive().build(), best("200", 1));
        assertThat(d.action()).isEqualTo(ExitAction.TRAILING_EXIT);
        assertThat(d.reasons()).anyMatch(r -> r.contains("trailing stop of $130.00 from a best of $200.00"));
    }

    @Test
    void trailingProtectionTightensWhenTheTrendTurns() {
        ExitDecision d = ENGINE.evaluate(spread(1, "160"), supportive().trend(Trend.AGAINST).build(), best("200", 1));

        assertThat(d.trailingStopGain()).isEqualByComparingTo("170.00");
        assertThat(d.action()).isEqualTo(ExitAction.TRAILING_EXIT);
    }

    @Test
    void recordedEvidenceAgainstHoldingTakesTheTarget() {
        HistoricalEdge none = new HistoricalEdge(new BigDecimal("-0.02"), 50, EvidenceType.BACKTEST);
        HistoricalEdge thin = new HistoricalEdge(new BigDecimal("-0.02"), 10, EvidenceType.BACKTEST);

        ExitDecision d = ENGINE.evaluate(spread(1, "160"), supportive().edge(none).build(), null);
        assertThat(d.action()).isEqualTo(ExitAction.PROFIT_EXIT);
        assertThat(d.reasons()).anyMatch(r -> r.contains("BACKTEST evidence from 50 trades shows no edge"));

        assertThat(ENGINE.evaluate(spread(1, "160"), supportive().edge(thin).build(), null).action())
                .isEqualTo(ExitAction.HOLD);
    }

    @Test
    void staleEvidenceOnlyAllowsMechanicalExits() {
        ExitContext stale = supportive().evidenceAsOf(NOW.minus(Duration.ofHours(2))).build();

        ExitDecision target = ENGINE.evaluate(spread(1, "160"), stale, null);
        assertThat(target.action()).isEqualTo(ExitAction.PROFIT_EXIT);
        assertThat(target.reasons()).anyMatch(r -> r.contains("only mechanical exits apply"));

        ExitContext staleInvalid = stale.toBuilder().thesis(Thesis.INVALIDATED).build();
        assertThat(ENGINE.evaluate(spread(1, "20"), staleInvalid, null).action()).isEqualTo(ExitAction.HOLD);
        assertThat(ENGINE.evaluate(spread(1, "-100"), staleInvalid, null).action()).isEqualTo(ExitAction.LOSS_EXIT);
    }

    @Test
    void closesNearExpirationWhenNoRollIsOffered() {
        ExitDecision d = ENGINE.evaluate(spread(4, "20", LocalDate.parse("2027-01-08"), List.of(), NOW),
                supportive().build(), null);

        assertThat(d.action()).isEqualTo(ExitAction.EXPIRY_EXIT);
        assertThat(d.reasons()).anyMatch(r -> r.contains("4 days to expiration is within the 5-day floor"));
    }

    @Test
    void closesAShortLegAtRiskOfEarlyAssignment() {
        ManagedPosition lowTimeValue = spread(4, "200", FEB, List.of(new ManagedPosition.ShortLeg(SHORT_FEB,
                new BigDecimal("3.00"), new BigDecimal("0.05"), null)), NOW);
        ManagedPosition dividend = spread(4, "20", FEB, List.of(new ManagedPosition.ShortLeg(SHORT_FEB,
                new BigDecimal("3.00"), new BigDecimal("0.40"), new BigDecimal("0.60"))), NOW);
        ManagedPosition outOfMoney = spread(4, "20", FEB, List.of(new ManagedPosition.ShortLeg(SHORT_FEB,
                BigDecimal.ZERO, new BigDecimal("0.01"), new BigDecimal("0.60"))), NOW);

        ExitDecision d = ENGINE.evaluate(lowTimeValue, supportive().build(), null);
        assertThat(d.action()).isEqualTo(ExitAction.ASSIGNMENT_EXIT);
        assertThat(d.reasons()).anyMatch(r -> r.contains("early assignment is likely"));
        assertThat(ENGINE.evaluate(dividend, supportive().build(), null).action())
                .isEqualTo(ExitAction.ASSIGNMENT_EXIT);
        assertThat(ENGINE.evaluate(outOfMoney, supportive().build(), null).action()).isEqualTo(ExitAction.HOLD);
    }

    @Test
    void rollsNearExpirationWhenTheRollIsSafeAndApproved() {
        ExitDecision d = ENGINE.evaluate(spread(4, "20", LocalDate.parse("2027-01-08"), List.of(), NOW),
                supportive().candidate(rollToMarch(4)).riskState(flat()).build(), null);

        assertThat(d.action()).isEqualTo(ExitAction.ROLL);
        assertThat(d.units()).isEqualTo(4);
        assertThat(d.decisionType()).isEqualTo(DecisionType.ROLL);
        assertThat(d.plan().safe()).isTrue();
        assertThat(d.verdict().status()).isEqualTo(RiskVerdict.Status.APPROVED);
        assertThat(d.reasons()).anyMatch(r -> r.contains("passed the coverage check and the Capital Guardian"));
    }

    @Test
    void anUnsafeRollIsRefusedAndThePositionClosed() {
        RollCandidate nakedShort = new RollCandidate(RollCandidate.Kind.ROLL, "a short March call alone",
                List.of(Holding.contracts(SHORT_MAR, -4)), BigDecimal.ZERO, Map.of(), spreadProposal(4));

        ExitDecision d = ENGINE.evaluate(spread(4, "20", LocalDate.parse("2027-01-08"), List.of(), NOW),
                supportive().candidate(nakedShort).riskState(flat()).build(), null);

        assertThat(d.action()).isEqualTo(ExitAction.EXPIRY_EXIT);
        assertThat(d.reasons()).anyMatch(r -> r.contains("Roll to a short March call alone is not safe"));
    }

    @Test
    void aRollTheGuardianWillNotApproveInFullIsRefused() {
        ManagedPosition expiring = spread(4, "20", LocalDate.parse("2027-01-08"), List.of(), NOW);
        RollCandidate roll = rollToMarch(4);

        ExitDecision unknownRisk = ENGINE.evaluate(expiring, supportive().candidate(roll).build(), null);
        assertThat(unknownRisk.action()).isEqualTo(ExitAction.EXPIRY_EXIT);
        assertThat(unknownRisk.reasons()).anyMatch(r -> r.contains("was not approved in full: Risk state is unknown"));

        ExitDecision halted = ENGINE.evaluate(expiring, supportive().candidate(roll).riskState(flat())
                .killSwitch(KillSwitchState.HALTED).build(), null);
        assertThat(halted.action()).isEqualTo(ExitAction.EXPIRY_EXIT);
        assertThat(halted.reasons()).anyMatch(r -> r.contains("Trading is halted"));
    }

    @Test
    void transformsOnlyWhenTheTradeIsNoLongerFullySupported() {
        RollCandidate toMarch = new RollCandidate(RollCandidate.Kind.TRANSFORM, "the March 100/105 call spread",
                List.of(Holding.contracts(LONG_MAR, 4), Holding.contracts(SHORT_MAR, -4)), new BigDecimal("100000"),
                Map.of(LONG_MAR, new BigDecimal("4.00")), spreadProposal(4));

        ExitDecision supported = ENGINE.evaluate(spread(4, "20"), supportive().candidate(toMarch).riskState(flat())
                .build(), null);
        assertThat(supported.action()).isEqualTo(ExitAction.HOLD);

        ExitDecision turned = ENGINE.evaluate(spread(4, "20"), neutral().candidate(toMarch).riskState(flat()).build(),
                null);
        assertThat(turned.action()).isEqualTo(ExitAction.TRANSFORM);
        assertThat(turned.plan().steps()).isNotEmpty();
    }

    @Test
    void aStaleQuoteNeverSetsTheBestGain() {
        ManagedPosition staleHigh = spread(1, "200", FEB, List.of(), NOW.minus(Duration.ofMinutes(5)));

        ExitDecision deferred = ENGINE.evaluate(staleHigh, supportive().build(), null);
        ExitDecision fresh = ENGINE.evaluate(spread(1, "80"), supportive().build(), deferred.nextState());

        assertThat(deferred.action()).isEqualTo(ExitAction.DEFER);
        assertThat(deferred.nextState().highWaterGain()).isEqualByComparingTo("0");
        // Judged against a $200 best seen only on the stale quote, +$80 would have been a trailing exit.
        assertThat(fresh.action()).isEqualTo(ExitAction.HOLD);
        assertThat(fresh.nextState().highWaterGain()).isEqualByComparingTo("80");
    }

    @Test
    void aWinnerOnlyRunsPastItsTargetUnderAnActiveTrailingStop() {
        // $450 at risk for at most $50: a $30 gain is 60% of the maximum but below the $135 trailing activation.
        ManagedPosition lowReturn = new ManagedPosition("pos-2", "XYZ", "Tech", "megacap", 1, new BigDecimal("450"),
                new BigDecimal("480"), new BigDecimal("50"), new BigDecimal("450"), FEB,
                new PositionGreeks(new BigDecimal("30"), BigDecimal.ONE, new BigDecimal("-2"), BigDecimal.ONE, false),
                List.of(), List.of(), NOW);

        ExitDecision d = ENGINE.evaluate(lowReturn, supportive().build(), null);

        assertThat(d.trailingStopGain()).isNull();
        assertThat(d.action()).isEqualTo(ExitAction.PROFIT_EXIT);
        assertThat(d.reasons()).anyMatch(r -> r.contains("No trailing stop is active yet"));
    }

    @Test
    void staleEvidenceNeverSellsPartOrTransforms() {
        RollCandidate toMarch = new RollCandidate(RollCandidate.Kind.TRANSFORM, "the March 100/105 call spread",
                List.of(Holding.contracts(LONG_MAR, 4), Holding.contracts(SHORT_MAR, -4)), new BigDecimal("100000"),
                Map.of(LONG_MAR, new BigDecimal("4.00")), spreadProposal(4));
        ExitContext stale = supportive().evidenceAsOf(NOW.minus(Duration.ofHours(2))).candidate(toMarch)
                .riskState(flat()).build();

        ExitDecision transform = ENGINE.evaluate(spread(4, "20"), stale, null);
        ExitDecision partial = ENGINE.evaluate(spread(4, "100"), stale, null);

        assertThat(transform.action()).isEqualTo(ExitAction.HOLD);
        assertThat(partial.action()).isEqualTo(ExitAction.HOLD);
        assertThat(ENGINE.evaluate(spread(4, "100"), supportive().build(), null).action())
                .isEqualTo(ExitAction.PARTIAL_SALE);
    }

    @Test
    void aReplacementMustBeForThisUnderlyingAndTheUnitsItHolds() {
        ManagedPosition expiring = spread(4, "20", LocalDate.parse("2027-01-08"), List.of(), NOW);
        RollCandidate oneUnitProposal = new RollCandidate(RollCandidate.Kind.ROLL, "twenty March spreads",
                List.of(Holding.contracts(LONG_MAR, 20), Holding.contracts(SHORT_MAR, -20)), new BigDecimal("100000"),
                Map.of(LONG_MAR, new BigDecimal("4.00")), spreadProposal(1));
        RollCandidate otherUnderlying = new RollCandidate(RollCandidate.Kind.ROLL, "a spread across two names",
                List.of(Holding.contracts(LONG_MAR, 4),
                        Holding.contracts(com.aioptionstrading.market.OccSymbol.parse("ABC270319C00105000"), -4)),
                new BigDecimal("100000"), Map.of(LONG_MAR, new BigDecimal("4.00")), spreadProposal(4));

        ExitDecision units = ENGINE.evaluate(expiring, supportive().candidate(oneUnitProposal).riskState(flat()).build(),
                null);
        ExitDecision mixed = ENGINE.evaluate(expiring, supportive().candidate(otherUnderlying).riskState(flat()).build(),
                null);

        assertThat(units.action()).isEqualTo(ExitAction.EXPIRY_EXIT);
        assertThat(units.reasons()).anyMatch(r -> r.contains("for 1 units but the new position holds 20"));
        assertThat(mixed.action()).isEqualTo(ExitAction.EXPIRY_EXIT);
        assertThat(mixed.reasons()).anyMatch(r -> r.contains("is not in XYZ"));
    }

    @Test
    void aReplacementThatBuysSharesIsChecked() {
        // Into a covered call: buy 400 shares at up to $102, close the spread, sell 4 March 105 calls.
        java.util.Map<com.aioptionstrading.market.OccSymbol, BigDecimal> limits = new java.util.HashMap<>();
        limits.put(null, new BigDecimal("102"));
        RollCandidate coveredCall = new RollCandidate(RollCandidate.Kind.TRANSFORM, "a covered call",
                List.of(Holding.shares(400), Holding.contracts(SHORT_MAR, -4)), new BigDecimal("100000"), limits,
                spreadProposal(4));

        ExitDecision d = ENGINE.evaluate(spread(4, "20"), neutral().candidate(coveredCall).riskState(flat()).build(),
                null);

        assertThat(d.action()).isEqualTo(ExitAction.TRANSFORM);
        assertThat(d.replacement()).isEqualTo(coveredCall);
        assertThat(coveredCall.buyPriceLimits()).containsEntry(null, new BigDecimal("102"));
    }

    @Test
    void theSameInputsAlwaysGiveTheSameDecision() {
        ExitContext c = supportive().candidate(rollToMarch(4)).riskState(flat()).build();
        ExitDecision a = ENGINE.evaluate(spread(4, "100"), c, best("120", 4));
        ExitDecision b = ENGINE.evaluate(spread(4, "100"), c, best("120", 4));

        assertThat(a).isEqualTo(b);
        assertThat(a.key()).isEqualTo(b.key());
    }

    @Test
    void theBestGainOnlyRises() {
        ExitDecision d = ENGINE.evaluate(spread(4, "10"), supportive().build(), best("50", 4));

        assertThat(d.nextState().highWaterGain()).isEqualByComparingTo("50");
    }

    @Test
    void rejectsInconsistentPolicies() {
        ExitPolicy p = ExitPolicy.defaults();
        assertThatThrownBy(() -> new ExitPolicy(p.version(), p.maxQuoteAge(), p.maxEvidenceAge(), p.stopLoss(),
                new BigDecimal("0.60"), p.profitTarget(), p.fullCapture(), p.trailingActivation(),
                p.trailingGiveback(), p.tightGiveback(), p.partialAt(), p.partialFraction(), p.minDaysToExpiry(),
                p.assignmentExtrinsic(), p.minEdgeSample())).hasMessageContaining("weakenedStopLoss");
        assertThatThrownBy(() -> new ExitPolicy(p.version(), p.maxQuoteAge(), p.maxEvidenceAge(), p.stopLoss(),
                p.weakenedStopLoss(), p.profitTarget(), p.fullCapture(), p.trailingActivation(),
                p.trailingGiveback(), p.tightGiveback(), p.partialAt(), BigDecimal.ONE, p.minDaysToExpiry(),
                p.assignmentExtrinsic(), p.minEdgeSample())).hasMessageContaining("partialFraction");
    }

    @Test
    void aCreditPositionNeedsABoundedLoss() {
        assertThatThrownBy(() -> new ManagedPosition("p", "XYZ", null, null, 1, new BigDecimal("-150"),
                new BigDecimal("-50"), new BigDecimal("150"), null, FEB, null, null, null, NOW))
                .hasMessageContaining("bounded worst-case loss");
    }
}
