package com.aioptionstrading.governance;

/**
 * Where decisions go for governance review. The Capstead adapter implements this once Capstead's
 * real API is verified; until then {@link StubGovernanceGateway} stands in and says it is a stub.
 */
public interface GovernanceGateway {

    String name();

    /** Never throws for gateway trouble; reports it as {@code UNAVAILABLE}. */
    GovernanceVerdict review(GovernanceRequest request);
}
