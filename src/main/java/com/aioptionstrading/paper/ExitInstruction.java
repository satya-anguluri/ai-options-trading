package com.aioptionstrading.paper;

import com.aioptionstrading.market.OccSymbol;
import java.util.Objects;

/**
 * Sell {@code quantity} of a held contract to close.
 *
 * @param code a short tag such as {@code stop}; it goes into the order's client id
 */
public record ExitInstruction(OccSymbol contract, int quantity, String code, String reason) {

    public ExitInstruction {
        Objects.requireNonNull(contract, "contract");
        Objects.requireNonNull(code, "code");
        if (quantity <= 0) {
            throw new IllegalArgumentException("Exit quantity must be positive");
        }
        if (!code.matches("[a-z0-9]{1,10}")) {
            throw new IllegalArgumentException("Exit code must be 1-10 lower-case letters or digits");
        }
    }
}
