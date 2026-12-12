package com.aioptionstrading.arena;

import java.util.List;

/** A contestant's decision rules. It sees only the {@link PointInTimeView} for the day. */
public interface ArenaStrategy {

    /** Instruments it wants to hold after today's close, best first. */
    List<Proposal> propose(PointInTimeView view);

    /** Whether the idea behind a held instrument no longer holds today; used by adaptive exits. */
    boolean thesisInvalid(PointInTimeView view, String instrumentKey);
}
