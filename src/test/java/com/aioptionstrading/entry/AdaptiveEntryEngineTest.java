package com.aioptionstrading.entry;

import static com.aioptionstrading.entry.EntryFixtures.ENGINE;
import static com.aioptionstrading.entry.EntryFixtures.FEB;
import static com.aioptionstrading.entry.EntryFixtures.NOW;
import static com.aioptionstrading.entry.EntryFixtures.evidence;
import static com.aioptionstrading.entry.EntryFixtures.flat;
import static com.aioptionstrading.entry.EntryFixtures.plan;
import static com.aioptionstrading.entry.EntryFixtures.quote;
import static com.aioptionstrading.entry.EntryFixtures.started;
import static com.aioptionstrading.entry.EntryFixtures.state;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.aioptionstrading.decision.DecisionType;
import com.aioptionstrading.entry.EntryEvidence.Thesis;
import com.aioptionstrading.entry.EntryEvidence.Trend;
import com.aioptionstrading.risk.KillSwitchState;
import com.aioptionstrading.risk.RiskVerdict;
import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.Test;

class AdaptiveEntryEngineTest {

    private static final Instant LATER = NOW.plus(Duration.ofHours(2));

    private static EntryDecision first(EntryEvidence e, EntryQuote q) {
        return ENGINE.initial(plan(), e, q, flat(e.now()), KillSwitchState.ACTIVE);
    }

    private static EntryDecision next(EntryState s, EntryEvidence e, EntryQuote q) {
        return ENGINE.next(plan(), s, e, q, flat(e.now()), KillSwitchState.ACTIVE);
    }

    @Test
    void entersThePlannedSizeWhenEverythingSupportsIt() {
        EntryDecision d = first(evidence(NOW), quote("200", NOW));

        assertThat(d.action()).isEqualTo(EntryAction.ENTER);
        assertThat(d.units()).isEqualTo(4);
        assertThat(d.decisionType()).isEqualTo(DecisionType.ENTER);
        assertThat(d.verdict().status()).isEqualTo(RiskVerdict.Status.APPROVED);
        assertThat(d.strategyVersion()).isEqualTo("bull-call-spread@1");
        assertThat(d.policyVersion()).isEqualTo("entry-v1");
    }

    @Test
    void noTradeWhenTheEvidenceDoesNotSupportAnEntry() {
        EntryEvidence weak = new EntryEvidence(NOW, Thesis.WEAKENED, NOW.minusSeconds(60), Trend.AGAINST, true, false,
                false, new BigDecimal("102"), NOW.minusSeconds(60));

        EntryDecision d = first(weak, quote("200", NOW));

        assertThat(d.action()).isEqualTo(EntryAction.NO_TRADE);
        assertThat(d.units()).isZero();
        assertThat(d.reasons()).contains("The thesis is weakened", "The trend is against the trade",
                "There is adverse news", "Implied volatility makes buying now poor value");
    }

    @Test
    void noTradeOnStaleQuotesOrEvidence() {
        EntryDecision staleQuote = first(evidence(NOW), quote("200", NOW.minus(Duration.ofMinutes(5))));
        EntryDecision staleThesis = first(evidence(NOW, Thesis.VALID, Trend.WITH, "102", NOW.minus(Duration.ofHours(6))),
                quote("200", NOW));

        assertThat(staleQuote.action()).isEqualTo(EntryAction.NO_TRADE);
        assertThat(staleThesis.action()).isEqualTo(EntryAction.NO_TRADE);
        assertThat(staleThesis.reasons()).anyMatch(r -> r.contains("thesis was not checked within"));
    }

    @Test
    void noTradeWhenThePlanNoLongerFitsItsBudgetAtTodaysPrices() {
        EntryDecision d = first(evidence(NOW), quote("250", NOW));

        assertThat(d.action()).isEqualTo(EntryAction.NO_TRADE);
        assertThat(d.reasons()).anyMatch(r -> r.contains("The plan's 9 units could lose $2250.00, more than the"
                + " $2000.00 budget"));
    }

    @Test
    void noTradeTooCloseToExpirationOrAlreadyInvalidated() {
        EntryDecision near = first(evidence(NOW), quote("200", "200", LocalDate.parse("2027-01-11"), NOW));
        EntryDecision invalid = first(evidence(NOW, Thesis.VALID, Trend.WITH, "94", NOW.minusSeconds(60)),
                quote("200", NOW));

        assertThat(near.reasons()).anyMatch(r -> r.contains("7 days to expiration is below the plan's 10"));
        assertThat(invalid.reasons()).contains("Invalidated: XYZ below $95");
    }

    @Test
    void noTradeWhenTheGuardianWouldCutTheInitialSize() {
        // 2% of $20,000 is $400, room for 2 of the planned 4 units.
        EntryDecision d = ENGINE.initial(plan(), evidence(NOW), quote("200", NOW), state(NOW, "20000"),
                KillSwitchState.ACTIVE);

        assertThat(d.action()).isEqualTo(EntryAction.NO_TRADE);
        assertThat(d.reasons().get(0)).isEqualTo("The Capital Guardian allows 2 of the planned 4 units; the plan"
                + " must be made smaller");
        assertThat(d.verdict().status()).isEqualTo(RiskVerdict.Status.RESIZED);
    }

    @Test
    void aStagedAdditionComesAfterTheMinimumTime() {
        assertThat(next(started(), evidence(NOW.plusSeconds(600)), quote("205", NOW.plusSeconds(600))).action())
                .isEqualTo(EntryAction.HOLD);

        EntryDecision d = next(started(), evidence(LATER), quote("205", LATER));

        assertThat(d.action()).isEqualTo(EntryAction.ADD);
        assertThat(d.kind()).isEqualTo(AdditionKind.STAGED);
        assertThat(d.units()).isEqualTo(3);
        assertThat(d.decisionType()).isEqualTo(DecisionType.ADD);
        assertThat(d.reasons().get(0)).isEqualTo("A staged addition: addition 1 of 2, price 2.5% from the last entry");
    }

    @Test
    void averagingUpNeedsTheTrendWithTheTrade() {
        EntryDecision withTrend = next(started(), evidence(LATER), quote("230", LATER));
        EntryDecision neutral = next(started(), evidence(LATER, Thesis.VALID, Trend.NEUTRAL, "106", LATER.minusSeconds(60)),
                quote("230", LATER));

        assertThat(withTrend.kind()).isEqualTo(AdditionKind.AVERAGE_UP);
        assertThat(neutral.action()).isEqualTo(EntryAction.HOLD);
        assertThat(neutral.reasons()).containsExactly("No averaging up now", "The trend is not with the trade");
    }

    @Test
    void aLowerPriceAloneNeverBuysMore() {
        EntryDecision priceOnly = next(started(), evidence(LATER, Thesis.VALID, Trend.NEUTRAL, "99", NOW.minusSeconds(60)),
                quote("170", LATER));
        assertThat(priceOnly.action()).isEqualTo(EntryAction.HOLD);
        assertThat(priceOnly.reasons()).anyMatch(r -> r.contains("a lower price alone is not a reason to buy"));

        EntryDecision rechecked = next(started(),
                evidence(LATER, Thesis.VALID, Trend.NEUTRAL, "99", LATER.minusSeconds(120)), quote("170", LATER));
        assertThat(rechecked.action()).isEqualTo(EntryAction.ADD);
        assertThat(rechecked.kind()).isEqualTo(AdditionKind.AVERAGE_DOWN);
        assertThat(rechecked.units()).isEqualTo(3);
    }

    @Test
    void neverAveragesDownIntoAWeakenedThesisAFallingTrendOrABigLoss() {
        Instant checked = LATER.minusSeconds(120);
        EntryDecision weakened = next(started(), evidence(LATER, Thesis.WEAKENED, Trend.NEUTRAL, "99", checked),
                quote("170", LATER));
        EntryDecision falling = next(started(), evidence(LATER, Thesis.VALID, Trend.AGAINST, "99", checked),
                quote("170", LATER));
        EntryDecision deep = next(started(), evidence(LATER, Thesis.VALID, Trend.NEUTRAL, "97", checked),
                quote("140", LATER));

        assertThat(List.of(weakened, falling, deep)).allMatch(d -> d.action() == EntryAction.HOLD);
        assertThat(deep.reasons()).anyMatch(r -> r.contains("down 30%, beyond the plan's 25% limit"));
    }

    @Test
    void anInvalidationClosesThePosition() {
        EntryDecision price = next(started(), evidence(LATER, Thesis.VALID, Trend.NEUTRAL, "94", LATER), quote("150", LATER));
        EntryDecision thesis = next(started(), evidence(LATER, Thesis.INVALIDATED, Trend.NEUTRAL, "100", LATER),
                quote("190", LATER));
        Instant deadline = Instant.parse("2027-02-01T21:00:00Z");
        EntryDecision time = next(started(), evidence(deadline), quote("200", deadline));

        assertThat(price.action()).isEqualTo(EntryAction.EXIT);
        assertThat(price.units()).isEqualTo(4);
        assertThat(price.reasons()).containsExactly("Invalidated: XYZ below $95");
        assertThat(thesis.action()).isEqualTo(EntryAction.EXIT);
        assertThat(time.reasons()).containsExactly("Invalidated: No move by February 1");
    }

    @Test
    void holdsOnceEveryPlannedAdditionIsMade() {
        EntryState full = started().add(3, quote("205", LATER), LATER).add(2, quote("210", LATER.plusSeconds(7200)),
                LATER.plusSeconds(7200));
        Instant t = LATER.plus(Duration.ofHours(5));

        EntryDecision d = next(full, evidence(t), quote("212", t));

        assertThat(d.action()).isEqualTo(EntryAction.HOLD);
        assertThat(d.reasons()).containsExactly("All 2 planned additions are made");
    }

    @Test
    void noAdditionNearExpirationOrIntoEarnings() {
        EntryDecision near = next(started(), evidence(LATER), quote("205", "205", LocalDate.parse("2027-01-11"), LATER));
        EntryEvidence earnings = new EntryEvidence(LATER, Thesis.VALID, LATER.minusSeconds(60), Trend.WITH, false, true,
                true, new BigDecimal("102"), LATER.minusSeconds(60));
        EntryDecision beforeEarnings = next(started(), earnings, quote("205", LATER));

        assertThat(near.reasons()).anyMatch(r -> r.contains("7 days to expiration is below the plan's 10"));
        assertThat(beforeEarnings.reasons()).containsExactly("No addition with earnings before expiration");
    }

    @Test
    void noAdditionOnStaleEvidence() {
        EntryEvidence stale = new EntryEvidence(LATER, Thesis.VALID, LATER.minusSeconds(60), Trend.WITH, false, true,
                false, new BigDecimal("102"), LATER.minus(Duration.ofHours(1)));

        EntryDecision d = next(started(), stale, quote("205", LATER));

        assertThat(d.action()).isEqualTo(EntryAction.HOLD);
        assertThat(d.reasons().get(0)).isEqualTo("No addition on stale evidence");
    }

    @Test
    void additionsAreCutToTheWholePositionsBudgetAndReservedCash() {
        // Eight units already risk $1,600 of the $2,000 budget: the planned 3 becomes 2.
        EntryState eight = new EntryState(8, new BigDecimal("1600"), new BigDecimal("1600"), BigDecimal.ZERO, 0,
                new BigDecimal("200"), NOW);
        EntryDecision budget = next(eight, evidence(LATER), quote("205", LATER));
        assertThat(budget.units()).isEqualTo(1);
        assertThat(budget.reasons()).anyMatch(r -> r.contains("Cut to 1 units to stay within the position's $2000.00 budget"));

        EntryDecision cash = ENGINE.next(plan(List.of(3, 2), new BigDecimal("400")), started(), evidence(LATER),
                quote("205", LATER), flat(LATER), KillSwitchState.ACTIVE);
        assertThat(cash.units()).isEqualTo(1);
        assertThat(cash.reasons()).anyMatch(r -> r.contains("the $400.00 reserved for additions"));
    }

    @Test
    void everyAdditionNeedsAFreshGuardianApproval() {
        EntryDecision halted = ENGINE.next(plan(), started(), evidence(LATER), quote("205", LATER), flat(LATER),
                KillSwitchState.HALTED);
        EntryDecision unknown = ENGINE.next(plan(), started(), evidence(LATER), quote("205", LATER), null,
                KillSwitchState.ACTIVE);

        assertThat(halted.action()).isEqualTo(EntryAction.HOLD);
        assertThat(halted.reasons()).contains("The Capital Guardian rejected the addition",
                "Trading is halted: only exits and reductions are allowed");
        assertThat(unknown.reasons()).contains("Risk state is unknown");
    }

    @Test
    void plansRefuseMartingaleSizingAndNeedAnInvalidation() {
        EntryPlan p = plan();
        assertThatThrownBy(() -> new EntryPlan(p.positionId(), p.underlying(), p.sector(), p.correlationGroup(),
                p.strategyVersion(), p.positionBudget(), p.reservedCash(), 2, List.of(2, 4), p.allowed(),
                p.minDaysToExpiry(), p.minTimeBetweenEntries(), p.stepUp(), p.stepDown(), p.maxAverageDownLoss(),
                p.invalidations(), p.createdAt())).hasMessageContaining("no Martingale sizing");
        assertThatThrownBy(() -> new EntryPlan(p.positionId(), p.underlying(), p.sector(), p.correlationGroup(),
                p.strategyVersion(), p.positionBudget(), p.reservedCash(), 2, List.of(3), p.allowed(),
                p.minDaysToExpiry(), p.minTimeBetweenEntries(), p.stepUp(), p.stepDown(), p.maxAverageDownLoss(),
                p.invalidations(), p.createdAt())).hasMessageContaining("larger than the 2 before it");
        assertThatThrownBy(() -> new EntryPlan(p.positionId(), p.underlying(), p.sector(), p.correlationGroup(),
                p.strategyVersion(), p.positionBudget(), p.reservedCash(), 2, List.of(), p.allowed(),
                p.minDaysToExpiry(), p.minTimeBetweenEntries(), p.stepUp(), p.stepDown(), p.maxAverageDownLoss(),
                List.of(), p.createdAt())).hasMessageContaining("invalidation");
    }

    @Test
    void thePlanCanForbidAKindOfAddition() {
        EntryPlan p = plan();
        EntryPlan stagedOnly = new EntryPlan(p.positionId(), p.underlying(), p.sector(), p.correlationGroup(),
                p.strategyVersion(), p.positionBudget(), p.reservedCash(), p.initialUnits(), p.additions(),
                List.of(AdditionKind.STAGED), p.minDaysToExpiry(), p.minTimeBetweenEntries(), p.stepUp(), p.stepDown(),
                p.maxAverageDownLoss(), p.invalidations(), p.createdAt());

        EntryDecision d = ENGINE.next(stagedOnly, started(),
                evidence(LATER, Thesis.VALID, Trend.NEUTRAL, "99", LATER.minusSeconds(60)), quote("170", LATER),
                flat(LATER), KillSwitchState.ACTIVE);

        assertThat(d.reasons()).containsExactly("The plan does not allow averaging down");
    }

    @Test
    void theSameInputsAlwaysGiveTheSameDecision() {
        assertThat(next(started(), evidence(LATER), quote("205", LATER)))
                .isEqualTo(next(started(), evidence(LATER), quote("205", LATER)));
        assertThat(FEB).isAfter(LocalDate.ofInstant(NOW, java.time.ZoneOffset.UTC));
    }
}
