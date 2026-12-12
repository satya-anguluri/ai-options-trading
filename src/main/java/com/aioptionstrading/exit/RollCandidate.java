package com.aioptionstrading.exit;

import com.aioptionstrading.decision.DecisionType;
import com.aioptionstrading.market.OccSymbol;
import com.aioptionstrading.risk.TradeProposal;
import com.aioptionstrading.strategy.evaluation.Holding;
import java.math.BigDecimal;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * A replacement for the position: a roll to a later expiration or other strikes, or a change into
 * another strategy. The new position is checked as if opened from scratch: {@code proposal} must be
 * a {@link DecisionType#ROLL} for the whole new position, and {@code target} is everything held
 * in the underlying afterwards, so the steps between can be checked for uncovered legs.
 *
 * @param cash cash available for the steps
 * @param buyPriceLimits highest price per share each buy may pay; the {@code null} key is the price
 *     limit for shares
 */
public record RollCandidate(Kind kind, String description, List<Holding> target, BigDecimal cash,
        Map<OccSymbol, BigDecimal> buyPriceLimits, TradeProposal proposal) {

    public enum Kind { ROLL, TRANSFORM }

    public RollCandidate {
        Objects.requireNonNull(kind, "kind");
        Objects.requireNonNull(description, "description");
        Objects.requireNonNull(cash, "cash");
        Objects.requireNonNull(proposal, "proposal");
        if (proposal.action() != DecisionType.ROLL) {
            throw new IllegalArgumentException("A roll or transformation is checked as a ROLL proposal");
        }
        target = List.copyOf(target);
        // Not Map.copyOf: the null key carries the share price limit, and Map.copyOf rejects it.
        buyPriceLimits = buyPriceLimits == null ? Map.of()
                : Collections.unmodifiableMap(new HashMap<>(buyPriceLimits));
    }
}
