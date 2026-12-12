package com.aioptionstrading.recovery;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Works out how many whole units of a position to sell to get its initial outlay back while keeping
 * the rest. Selling whole strategy units closes every leg in its ratio, so no leg is left uncovered.
 *
 * <p>The recovery target is reported against the position's age and never changes the proposal: a
 * position behind its target is not sold faster or added to.
 */
public final class RecoveryPlanner {

    private final RecoveryPolicy policy;

    public RecoveryPlanner(RecoveryPolicy policy) {
        this.policy = Objects.requireNonNull(policy, "policy");
    }

    public RecoveryProposal plan(RecoveringPosition p, LocalDate today) {
        RecoveryStatus status = p.status();
        RecoveryProposal.Objective objective = objective(p, status, today);
        List<String> reasons = new ArrayList<>();
        if (!status.problems().isEmpty()) {
            return proposal(RecoveryProposal.Outcome.UNBALANCED, 0, BigDecimal.ZERO, false, p, objective,
                    status.problems());
        }
        if (status.outlayRecovered()) {
            reasons.add("Proceeds of " + money(status.realizedProceeds()) + " already cover the "
                    + money(status.initialOutlay()) + " outlay");
            return proposal(RecoveryProposal.Outcome.ALREADY_RECOVERED, 0, BigDecimal.ZERO, true, p, objective, reasons);
        }
        int sellable = status.remainingUnits() - policy.minUnitsRetained();
        if (sellable <= 0) {
            reasons.add(status.remainingUnits() == 1 ? "A single unit cannot be split: selling it is an exit"
                    : status.remainingUnits() + " units leave none to sell while keeping " + policy.minUnitsRetained());
            return proposal(RecoveryProposal.Outcome.NOT_FEASIBLE, 0, BigDecimal.ZERO, false, p, objective, reasons);
        }
        BigDecimal perUnit = p.closeValuePerUnit();
        if (perUnit.signum() <= 0) {
            reasons.add("Selling a unit now would bring nothing after costs");
            return proposal(RecoveryProposal.Outcome.NOT_FEASIBLE, 0, BigDecimal.ZERO, false, p, objective, reasons);
        }
        BigDecimal needed = status.remainingBasis();
        BigDecimal unitsNeeded = needed.divide(perUnit, 0, RoundingMode.CEILING);
        if (unitsNeeded.compareTo(BigDecimal.valueOf(sellable)) <= 0) {
            int units = unitsNeeded.intValueExact();
            BigDecimal proceeds = perUnit.multiply(BigDecimal.valueOf(units));
            reasons.add("Selling " + units + " of " + status.remainingUnits() + " units at " + money(perUnit)
                    + " each brings " + money(proceeds) + ", covering the " + money(needed) + " still out");
            return proposal(RecoveryProposal.Outcome.SELL_TO_RECOVER, units, proceeds, true, p, objective, reasons);
        }
        BigDecimal most = perUnit.multiply(BigDecimal.valueOf(sellable));
        reasons.add("Even selling " + sellable + " units brings only " + money(most) + " of the " + money(needed)
                + " still out");
        if (!policy.allowPartialProgress()) {
            reasons.add("The policy sells nothing until recovery is reachable");
            return proposal(RecoveryProposal.Outcome.NOT_FEASIBLE, 0, BigDecimal.ZERO, false, p, objective, reasons);
        }
        reasons.add("Selling them as progress; recovery is not reached");
        return proposal(RecoveryProposal.Outcome.PARTIAL_PROGRESS, sellable, most, false, p, objective, reasons);
    }

    private RecoveryProposal.Objective objective(RecoveringPosition p, RecoveryStatus s, LocalDate today) {
        if (s.outlayRecovered()) {
            return RecoveryProposal.Objective.MET;
        }
        return ChronoUnit.DAYS.between(p.openedOn(), today) > policy.targetDays()
                ? RecoveryProposal.Objective.BEHIND : RecoveryProposal.Objective.ON_TRACK;
    }

    private RecoveryProposal proposal(RecoveryProposal.Outcome outcome, int units, BigDecimal proceeds, boolean recovers,
            RecoveringPosition p, RecoveryProposal.Objective objective, List<String> reasons) {
        int kept = p.remainingUnits() - units;
        BigDecimal residual = p.maxLossPerUnit() == null || p.unbalanced() ? null
                : p.maxLossPerUnit().multiply(BigDecimal.valueOf(kept));
        return new RecoveryProposal(outcome, units, proceeds, recovers, kept, residual, objective, reasons,
                policy.version());
    }

    private static String money(BigDecimal value) {
        return "$" + value.setScale(2, RoundingMode.HALF_EVEN).toPlainString();
    }
}
