package com.aioptionstrading.recovery;

import java.math.BigDecimal;
import java.util.List;

/**
 * Where a position stands on getting its initial outlay back.
 *
 * @param initialOutlay what opening the position cost, including costs
 * @param realizedProceeds net proceeds of every sale so far, after costs
 * @param recovered the part of the outlay those proceeds cover, at most the whole outlay
 * @param outlayRecovered true only when the outlay is fully covered and every sale filled in balance
 * @param remainingBasis outlay not yet recovered; negative once proceeds exceed it
 * @param remainingUnits whole units still held
 * @param residualMaxLoss worst-case loss of what is still held, or {@code null} when unbounded or when
 *     the legs are out of proportion
 * @param residualValue what closing the rest now would bring, or {@code null} when the legs are out of
 *     proportion
 * @param problems anything that stops recovery being claimed, such as a sale whose legs filled out of
 *     proportion
 */
public record RecoveryStatus(
        BigDecimal initialOutlay,
        BigDecimal realizedProceeds,
        BigDecimal recovered,
        boolean outlayRecovered,
        BigDecimal remainingBasis,
        int remainingUnits,
        BigDecimal residualMaxLoss,
        BigDecimal residualValue,
        List<String> problems) {

    public RecoveryStatus {
        problems = List.copyOf(problems);
    }
}
