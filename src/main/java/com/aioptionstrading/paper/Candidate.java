package com.aioptionstrading.paper;

import com.aioptionstrading.market.OccSymbol;
import java.math.BigDecimal;
import java.util.Objects;

/**
 * An idea to buy one option contract, as the candidate source hands it to the engine. The engine
 * decides the size and whether to act; the source only says what and why.
 *
 * @param id     stable and unique per idea, such as {@code 20261214-SPY-C600}; it becomes part of each
 *               order's client id, which is what makes entries idempotent across restarts
 * @param stages how many separate orders to build the position in; 1 enters all at once
 */
public record Candidate(String id, String underlying, String sector, String correlationGroup, OccSymbol contract,
        int stages, BigDecimal deltaPerShare, BigDecimal vegaPerShare, boolean liquidityAcceptable, String rationale) {

    public Candidate {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(underlying, "underlying");
        Objects.requireNonNull(contract, "contract");
        deltaPerShare = deltaPerShare == null ? BigDecimal.ZERO : deltaPerShare;
        vegaPerShare = vegaPerShare == null ? BigDecimal.ZERO : vegaPerShare;
        if (stages < 1 || stages > 5) {
            throw new IllegalArgumentException("A candidate is entered in 1 to 5 stages");
        }
    }

    public static Candidate single(String id, OccSymbol contract, String rationale) {
        return new Candidate(id, contract.root(), null, null, contract, 1, null, null, true, rationale);
    }

    public Candidate staged(int stages) {
        return new Candidate(id, underlying, sector, correlationGroup, contract, stages, deltaPerShare, vegaPerShare,
                liquidityAcceptable, rationale);
    }
}
