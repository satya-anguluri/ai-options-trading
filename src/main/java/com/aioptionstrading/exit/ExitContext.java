package com.aioptionstrading.exit;

import com.aioptionstrading.risk.KillSwitchState;
import com.aioptionstrading.risk.RiskState;
import java.time.Instant;
import java.util.Objects;

/**
 * Evidence about a position at one moment, beyond its prices.
 *
 * @param evidenceAsOf time of the oldest of the thesis, trend and news inputs
 * @param workingExitOrder true when an exit for this position is already proposed or working
 * @param edge backtest or paper evidence on holding at this stage, or {@code null}
 * @param candidate a roll or transformation to consider, or {@code null}
 * @param riskState current account risk, needed to approve a roll or transformation
 */
public record ExitContext(
        Instant now,
        Thesis thesis,
        Trend trend,
        boolean adverseNews,
        Instant evidenceAsOf,
        boolean workingExitOrder,
        HistoricalEdge edge,
        RollCandidate candidate,
        RiskState riskState,
        KillSwitchState killSwitch) {

    public enum Thesis { VALID, WEAKENED, INVALIDATED, UNKNOWN }

    /** The underlying's trend relative to the position's direction. */
    public enum Trend { WITH, NEUTRAL, AGAINST }

    public ContextBuilder toBuilder() {
        return new ContextBuilder(this);
    }

    public ExitContext {
        Objects.requireNonNull(now, "now");
        thesis = thesis == null ? Thesis.UNKNOWN : thesis;
        trend = trend == null ? Trend.NEUTRAL : trend;
        killSwitch = killSwitch == null ? KillSwitchState.ACTIVE : killSwitch;
    }

    /** Builder for tests and callers that fill the context in steps. */
    public static final class ContextBuilder {
        private Instant now;
        private Thesis thesis;
        private Trend trend;
        private boolean adverseNews;
        private Instant evidenceAsOf;
        private boolean workingExitOrder;
        private HistoricalEdge edge;
        private RollCandidate candidate;
        private RiskState riskState;
        private KillSwitchState killSwitch;

        public ContextBuilder(Instant now) {
            this.now = now;
        }

        private ContextBuilder(ExitContext c) {
            now = c.now;
            thesis = c.thesis;
            trend = c.trend;
            adverseNews = c.adverseNews;
            evidenceAsOf = c.evidenceAsOf;
            workingExitOrder = c.workingExitOrder;
            edge = c.edge;
            candidate = c.candidate;
            riskState = c.riskState;
            killSwitch = c.killSwitch;
        }

        public ContextBuilder thesis(Thesis value) { thesis = value; return this; }
        public ContextBuilder trend(Trend value) { trend = value; return this; }
        public ContextBuilder adverseNews(boolean value) { adverseNews = value; return this; }
        public ContextBuilder evidenceAsOf(Instant value) { evidenceAsOf = value; return this; }
        public ContextBuilder workingExitOrder(boolean value) { workingExitOrder = value; return this; }
        public ContextBuilder edge(HistoricalEdge value) { edge = value; return this; }
        public ContextBuilder candidate(RollCandidate value) { candidate = value; return this; }
        public ContextBuilder riskState(RiskState value) { riskState = value; return this; }
        public ContextBuilder killSwitch(KillSwitchState value) { killSwitch = value; return this; }
        public ContextBuilder now(Instant value) { now = value; return this; }

        public ExitContext build() {
            return new ExitContext(now, thesis, trend, adverseNews, evidenceAsOf, workingExitOrder, edge, candidate,
                    riskState, killSwitch);
        }
    }
}
