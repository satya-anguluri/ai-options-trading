package com.aioptionstrading.risk;

import java.time.Clock;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

/**
 * Runs the portfolio monitor for an account and halts new risk on a hard breach. It never resumes
 * trading and never closes positions: resuming goes through recovery by a person, and reducing a
 * soft breach is left to the exit engine or the operator.
 */
@Service
public class ContinuousRiskService {

    public static final String ACTOR = "risk-monitor";
    private static final Logger log = LoggerFactory.getLogger(ContinuousRiskService.class);

    private final KillSwitchService killSwitch;
    private final Clock clock;

    public ContinuousRiskService(KillSwitchService killSwitch, Clock clock) {
        this.killSwitch = killSwitch;
        this.clock = clock;
    }

    /** The assessment, and whether this run halted the account. */
    public record Result(RiskAssessment assessment, boolean halted, KillSwitchState killSwitch) {
    }

    public Result monitor(long accountId, RiskState state, MarginUsage margin, RiskPolicy policy,
            FinancingPolicy financing) {
        RiskAssessment assessment = new PortfolioRiskMonitor(policy, financing).assess(state, margin, clock.instant());
        KillSwitchState current = killSwitch.current(accountId);
        if (assessment.hard().isEmpty() || current == KillSwitchState.HALTED) {
            return new Result(assessment, false, current);
        }
        String reason = "Automatic halt: " + assessment.hard().stream().map(RiskBreach::detail)
                .collect(Collectors.joining("; "));
        if (reason.length() > 500) {
            reason = reason.substring(0, 497) + "...";
        }
        killSwitch.halt(accountId, reason, ACTOR);
        log.warn("Account {} halted by the risk monitor: {}", accountId, reason);
        return new Result(assessment, true, KillSwitchState.HALTED);
    }
}
