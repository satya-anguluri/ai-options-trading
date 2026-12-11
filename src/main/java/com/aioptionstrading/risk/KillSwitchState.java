package com.aioptionstrading.risk;

/**
 * ACTIVE allows normal trading. HALTED allows only exits and reductions. RECOVERY allows new risk
 * at reduced size until an operator explicitly returns to ACTIVE; there is no automatic resume.
 */
public enum KillSwitchState {
    ACTIVE,
    HALTED,
    RECOVERY;

    public boolean canTransitionTo(KillSwitchState next) {
        return switch (this) {
            case ACTIVE -> next == HALTED;
            case HALTED -> next == RECOVERY;
            case RECOVERY -> next == ACTIVE || next == HALTED;
        };
    }
}
