package com.aioptionstrading.arena;

/**
 * A strategy's wish to hold an instrument after today's close.
 *
 * @param confidence 0 to 1, used by adaptive entries
 * @param reason a short, plain reason recorded with the trade
 */
public record Proposal(String instrumentKey, double confidence, String reason) {

    public Proposal {
        if (confidence < 0 || confidence > 1) {
            throw new IllegalArgumentException("confidence must be 0 to 1");
        }
    }
}
