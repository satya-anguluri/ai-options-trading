package com.aioptionstrading.paper;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.util.Objects;

/** A bid and ask for one option contract at one moment. Prices are per share, not per contract. */
public record PaperQuote(BigDecimal bid, BigDecimal ask, Instant asOf) {

    public PaperQuote {
        Objects.requireNonNull(bid, "bid");
        Objects.requireNonNull(ask, "ask");
        Objects.requireNonNull(asOf, "asOf");
        if (bid.signum() < 0 || ask.signum() <= 0) {
            throw new IllegalArgumentException("A quote needs a bid of zero or more and a positive ask");
        }
        if (ask.compareTo(bid) < 0) {
            throw new IllegalArgumentException("The ask " + ask + " is below the bid " + bid);
        }
    }

    public BigDecimal mid() {
        return bid.add(ask).divide(BigDecimal.valueOf(2), 4, RoundingMode.HALF_EVEN);
    }
}
