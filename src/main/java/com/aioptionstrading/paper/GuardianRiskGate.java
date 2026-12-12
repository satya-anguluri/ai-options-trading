package com.aioptionstrading.paper;

import com.aioptionstrading.risk.CapitalGuardian;
import com.aioptionstrading.risk.KillSwitchState;
import com.aioptionstrading.risk.RiskState;
import com.aioptionstrading.risk.RiskVerdict;
import com.aioptionstrading.risk.TradeProposal;
import java.time.Clock;
import java.util.Objects;
import java.util.function.Supplier;

/** Checks with the Capital Guardian directly, for replays and tests that keep no database. */
public final class GuardianRiskGate implements RiskGate {

    private final CapitalGuardian guardian;
    private final Supplier<KillSwitchState> killSwitch;
    private final Clock clock;

    public GuardianRiskGate(CapitalGuardian guardian, Supplier<KillSwitchState> killSwitch, Clock clock) {
        this.guardian = Objects.requireNonNull(guardian, "guardian");
        this.killSwitch = Objects.requireNonNull(killSwitch, "killSwitch");
        this.clock = Objects.requireNonNull(clock, "clock");
    }

    @Override
    public RiskVerdict check(TradeProposal proposal, RiskState state) {
        return guardian.check(proposal, state, killSwitch.get(), clock.instant());
    }
}
