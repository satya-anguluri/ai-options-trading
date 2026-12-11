package com.aioptionstrading.risk;

import com.aioptionstrading.account.AccountService;
import com.aioptionstrading.common.NotFoundException;
import com.aioptionstrading.decision.DecisionRepository;
import java.time.Clock;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * The one entry point for risk checks: it reads the account's kill switch, runs the guardian and
 * records the verdict before returning it, so every check leaves a record. Order submission
 * (INT-012) must call this and send only the approved quantity.
 */
@Service
public class RiskCheckService {

    private final CapitalGuardian guardian;
    private final KillSwitchService killSwitch;
    private final RiskCheckRepository checks;
    private final AccountService accounts;
    private final DecisionRepository decisions;
    private final Clock clock;

    public RiskCheckService(CapitalGuardian guardian, KillSwitchService killSwitch, RiskCheckRepository checks,
            AccountService accounts, DecisionRepository decisions, Clock clock) {
        this.guardian = guardian;
        this.killSwitch = killSwitch;
        this.checks = checks;
        this.accounts = accounts;
        this.decisions = decisions;
        this.clock = clock;
    }

    @Transactional
    public RiskVerdict check(long accountId, Long decisionId, TradeProposal proposal, RiskState state) {
        accounts.require(accountId);
        if (decisionId != null && decisions.findById(decisionId)
                .filter(d -> d.getAccountId().equals(accountId)).isEmpty()) {
            // Same answer whether the decision is missing or another account's, so ids are not probed.
            throw new NotFoundException("Decision " + decisionId + " not found for account " + accountId);
        }
        RiskVerdict verdict = guardian.check(proposal, state, killSwitch.current(accountId), clock.instant());
        checks.save(new RiskCheck(accountId, decisionId, proposal, verdict, state == null ? null : state.asOf()));
        return verdict;
    }
}
