package com.aioptionstrading.risk;

import com.aioptionstrading.account.AccountService;
import java.time.Clock;
import java.util.List;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Halts and recovers trading per account. Halting is always allowed from any running state.
 * Recovery is deliberate and two-step: HALTED to RECOVERY (reduced size) and only then, by a
 * separate call, back to ACTIVE. An account with no events is ACTIVE.
 *
 * <p>Every change locks the account row before it reads the current state and keeps the lock
 * until its event is written, so a resume can never overwrite a halt that committed in between.
 */
@Service
public class KillSwitchService {

    private final KillSwitchEventRepository events;
    private final AccountService accounts;
    private final Clock clock;

    public KillSwitchService(KillSwitchEventRepository events, AccountService accounts, Clock clock) {
        this.events = events;
        this.accounts = accounts;
        this.clock = clock;
    }

    @Transactional(readOnly = true)
    public KillSwitchState current(long accountId) {
        accounts.require(accountId);
        return latest(accountId);
    }

    @Transactional(readOnly = true)
    public List<KillSwitchEvent> history(long accountId) {
        accounts.require(accountId);
        return events.findByAccountIdOrderByIdDesc(accountId);
    }

    @Transactional
    public KillSwitchEvent halt(long accountId, String reason, String by) {
        accounts.lock(accountId);
        KillSwitchState now = latest(accountId);
        if (now == KillSwitchState.HALTED) {
            return events.findFirstByAccountIdOrderByIdDesc(accountId).orElseThrow();
        }
        return change(accountId, now, KillSwitchState.HALTED, reason, by);
    }

    @Transactional
    public KillSwitchEvent beginRecovery(long accountId, String reason, String by) {
        accounts.lock(accountId);
        return change(accountId, latest(accountId), KillSwitchState.RECOVERY, reason, by);
    }

    @Transactional
    public KillSwitchEvent resume(long accountId, String reason, String by) {
        accounts.lock(accountId);
        return change(accountId, latest(accountId), KillSwitchState.ACTIVE, reason, by);
    }

    private KillSwitchState latest(long accountId) {
        return events.findFirstByAccountIdOrderByIdDesc(accountId).map(KillSwitchEvent::getState)
                .orElse(KillSwitchState.ACTIVE);
    }

    private KillSwitchEvent change(long accountId, KillSwitchState from, KillSwitchState to, String reason, String by) {
        if (!from.canTransitionTo(to)) {
            throw new IllegalKillSwitchTransitionException("Kill switch cannot go from " + from + " to " + to);
        }
        if (reason == null || reason.isBlank() || by == null || by.isBlank()) {
            throw new IllegalArgumentException("A kill switch change needs a reason and who made it");
        }
        return events.save(new KillSwitchEvent(accountId, to, reason, by, clock.instant()));
    }
}
