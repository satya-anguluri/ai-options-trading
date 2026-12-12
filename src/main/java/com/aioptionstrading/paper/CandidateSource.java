package com.aioptionstrading.paper;

import java.time.Instant;
import java.util.List;

/**
 * Where trade ideas come from: the market intelligence engine, a Strategy Arena variant, or a replay.
 * The engine asks for candidates only during the session, and calls {@link #research} on every tick so
 * that research carries on when the market is closed.
 */
public interface CandidateSource {

    List<Candidate> candidates(PaperPortfolioConfig portfolio, Instant now);

    default void research(Instant now) {
    }
}
