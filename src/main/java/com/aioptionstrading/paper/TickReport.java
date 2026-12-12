package com.aioptionstrading.paper;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

/**
 * What one engine tick did.
 *
 * @param actions orders sent, one line each
 * @param notes   why things were skipped, rejected or held back
 * @param equity  the broker's equity at the tick, or null during an outage
 */
public record TickReport(String portfolio, Instant at, Status status, List<String> actions, List<String> notes,
        BigDecimal equity, List<String> riskRejections) {

    public enum Status {
        /** Market closed: research ran, no orders. */
        RESEARCH_ONLY,
        /** Open market, nothing worth doing. */
        NO_TRADE,
        /** At least one order went to the broker. */
        TRADED,
        /** Broker state did not reconcile, so no new entries; exits still went through the risk check. */
        BLOCKED,
        /** Kill switch halted: exits only. */
        HALTED,
        /** The broker could not be reached; nothing was sent. */
        OUTAGE
    }

    public TickReport {
        actions = List.copyOf(actions);
        notes = List.copyOf(notes);
        riskRejections = List.copyOf(riskRejections);
    }

    /** A tick in which the risk check rejected nothing. */
    public TickReport(String portfolio, Instant at, Status status, List<String> actions, List<String> notes,
            BigDecimal equity) {
        this(portfolio, at, status, actions, notes, equity, List.of());
    }
}
