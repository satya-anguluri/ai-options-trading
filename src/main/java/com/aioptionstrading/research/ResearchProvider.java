package com.aioptionstrading.research;

/** A source of backtests and research, such as Option Omega or an in-house engine. */
public interface ResearchProvider {

    String name();

    /** Checks what the provider offers now. Never throws; problems go in the result. */
    ResearchCapabilities discover();

    /**
     * Runs a request the capabilities say is supported. Never throws for provider trouble; it comes
     * back as {@code UNAVAILABLE} or {@code FAILED}.
     */
    ResearchOutcome run(BacktestRequest request, String requestReference);
}
