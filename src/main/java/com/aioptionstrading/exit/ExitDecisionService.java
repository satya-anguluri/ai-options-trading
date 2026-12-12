package com.aioptionstrading.exit;

import com.aioptionstrading.account.AccountService;
import com.aioptionstrading.common.NotFoundException;
import java.time.Clock;
import java.util.List;
import java.util.Optional;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Records what the exit engine proposes and remembers its state per position, so that after a
 * restart the same exit is never proposed twice and trailing protection carries on from the best
 * gain already seen.
 *
 * <p>Use: read {@link #state} and {@link #openExit} for the position, pass the open exit's presence
 * as {@link ExitContext#workingExitOrder()}, evaluate, then {@link #record} the decision. Orders
 * are sent for recorded exits only, and their outcome moves the record on.
 */
@Service
public class ExitDecisionService {

    private final ExitDecisionRepository decisions;
    private final ExitPositionStateRepository states;
    private final AccountService accounts;
    private final Clock clock;

    public ExitDecisionService(ExitDecisionRepository decisions, ExitPositionStateRepository states,
            AccountService accounts, Clock clock) {
        this.decisions = decisions;
        this.states = states;
        this.accounts = accounts;
        this.clock = clock;
    }

    @Transactional(readOnly = true)
    public Optional<ExitState> state(long accountId, String positionKey) {
        return states.findById(new ExitPositionState.Key(accountId, positionKey)).map(ExitPositionState::toState);
    }

    @Transactional(readOnly = true)
    public Optional<ExitDecisionRecord> openExit(long accountId, String positionKey) {
        return decisions.findByOpenPositionKey(ExitDecisionRecord.openKey(accountId, positionKey));
    }

    @Transactional(readOnly = true)
    public List<ExitDecisionRecord> history(long accountId, String positionKey) {
        accounts.require(accountId);
        return decisions.findByAccountIdAndPositionKeyOrderByIdAsc(accountId, positionKey);
    }

    /**
     * Saves the engine's state and, for a decision that trades, records it as the position's open
     * exit. Returns the recorded exit, or the one already open for the position, which is not
     * replaced; empty for a hold or deferral.
     */
    @Transactional
    public Optional<ExitDecisionRecord> record(long accountId, ExitDecision decision) {
        accounts.lock(accountId);
        ExitPositionState.Key key = new ExitPositionState.Key(accountId, decision.positionId());
        states.findById(key).ifPresentOrElse(s -> s.update(decision.nextState(), clock.instant()),
                () -> states.save(new ExitPositionState(key, decision.nextState(), clock.instant())));
        if (!decision.action().trades()) {
            return Optional.empty();
        }
        Optional<ExitDecisionRecord> open = openExit(accountId, decision.positionId());
        if (open.isPresent()) {
            return open;
        }
        // The attempt number keeps a retry on the same quote, after a cancel, distinct from the first try.
        int attempt = decisions.findByAccountIdAndPositionKeyOrderByIdAsc(accountId, decision.positionId()).size() + 1;
        return Optional.of(decisions.save(new ExitDecisionRecord(accountId, decision, attempt)));
    }

    @Transactional
    public ExitDecisionRecord submitted(long accountId, long exitId, String clientOrderId) {
        return move(accountId, exitId, ExitDecisionRecord.Status.SUBMITTED, clientOrderId, null);
    }

    @Transactional
    public ExitDecisionRecord filled(long accountId, long exitId) {
        return move(accountId, exitId, ExitDecisionRecord.Status.FILLED, null, null);
    }

    @Transactional
    public ExitDecisionRecord canceled(long accountId, long exitId, String why) {
        return move(accountId, exitId, ExitDecisionRecord.Status.CANCELED, null, why);
    }

    @Transactional
    public ExitDecisionRecord rejected(long accountId, long exitId, String why) {
        return move(accountId, exitId, ExitDecisionRecord.Status.REJECTED, null, why);
    }

    /** Forgets a closed position's state. Its decisions stay as the record. */
    @Transactional
    public void closed(long accountId, String positionKey) {
        states.deleteById(new ExitPositionState.Key(accountId, positionKey));
    }

    private ExitDecisionRecord move(long accountId, long exitId, ExitDecisionRecord.Status to, String clientOrderId,
            String note) {
        ExitDecisionRecord record = decisions.findByIdAndAccountId(exitId, accountId)
                .orElseThrow(() -> new NotFoundException("Exit " + exitId + " not found for account " + accountId));
        record.move(to, clientOrderId, note, clock.instant());
        return record;
    }
}
