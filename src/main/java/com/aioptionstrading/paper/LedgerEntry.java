package com.aioptionstrading.paper;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Objects;

/**
 * One timestamped line of a paper portfolio's performance record. Entries are only ever added, and
 * {@code (portfolio, kind, ref)} is unique, so recording the same fill or day twice changes nothing.
 *
 * @param amount the cash effect: negative for a purchase, a commission or a cost; for {@link Kind#EQUITY}
 *               it is the equity at that moment
 */
public record LedgerEntry(String portfolio, Instant at, Kind kind, String ref, String contract, int quantity,
        BigDecimal price, BigDecimal amount, String note) {

    public enum Kind {
        /** An order the engine sent; kept so that its fills can be collected after a restart. */
        ORDER,
        BUY,
        SELL,
        COMMISSION,
        /** Cash from a contract settled or expired at expiration. */
        SETTLEMENT,
        /** A position found at the broker and adopted by an operator, entered at its cost. */
        ADOPTED,
        OPERATING_COST,
        EQUITY
    }

    public LedgerEntry {
        Objects.requireNonNull(portfolio, "portfolio");
        Objects.requireNonNull(at, "at");
        Objects.requireNonNull(kind, "kind");
        Objects.requireNonNull(ref, "ref");
        Objects.requireNonNull(amount, "amount");
    }
}
