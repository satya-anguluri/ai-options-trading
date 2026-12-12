package com.aioptionstrading.governance;

import java.util.List;

/**
 * An explicit stand-in for Capstead. It does not pretend to review anything: in {@code UNAVAILABLE}
 * mode (the default) it reports that no governance system is connected, and in {@code APPROVE_ALL}
 * mode, for paper testing only, it approves and says it is a stub.
 */
public final class StubGovernanceGateway implements GovernanceGateway {

    public static final String NAME = "capstead-stub";

    public enum Mode { UNAVAILABLE, APPROVE_ALL }

    private final Mode mode;

    public StubGovernanceGateway(Mode mode) {
        this.mode = mode;
    }

    @Override
    public String name() {
        return NAME;
    }

    public Mode mode() {
        return mode;
    }

    @Override
    public GovernanceVerdict review(GovernanceRequest request) {
        return mode == Mode.APPROVE_ALL
                ? new GovernanceVerdict(GovernanceVerdict.Status.APPROVED, NAME, null,
                        List.of("Approved by the governance stub; no real review took place"))
                : new GovernanceVerdict(GovernanceVerdict.Status.UNAVAILABLE, NAME, null,
                        List.of("No governance system is connected: Capstead's API has not been verified"));
    }
}
