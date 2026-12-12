package com.aioptionstrading.arena;

/** A day's closing bid and ask for an instrument, per share. */
public record Quote(String key, double bid, double ask) {

    public Quote {
        if (bid < 0 || ask < bid) {
            throw new IllegalArgumentException("Bad quote for " + key);
        }
    }

    public double mid() {
        return (bid + ask) / 2;
    }
}
