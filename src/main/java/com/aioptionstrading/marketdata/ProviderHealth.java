package com.aioptionstrading.marketdata;

import java.time.Clock;
import java.time.Instant;

/**
 * Tracks one provider's request outcomes so callers and the health endpoint can see when its data
 * is degraded. Thread-safe.
 */
public class ProviderHealth {

    /** Consecutive failed requests after which the provider counts as down rather than degraded. */
    public static final int DOWN_AFTER_FAILURES = 3;

    private final String provider;
    private final boolean enabled;
    private final Clock clock;

    private int consecutiveFailures;
    private boolean anyOutcome;
    private Instant lastSuccessAt;
    private Instant lastFailureAt;
    private String lastFailureReason;
    private boolean streamExpected;
    private boolean streamConnected;

    public ProviderHealth(String provider, boolean enabled, Clock clock) {
        this.provider = provider;
        this.enabled = enabled;
        this.clock = clock;
    }

    public synchronized void recordSuccess() {
        anyOutcome = true;
        consecutiveFailures = 0;
        lastSuccessAt = clock.instant();
    }

    /** @param reason a short description safe to show on the health endpoint; never a credential */
    public synchronized void recordFailure(String reason) {
        anyOutcome = true;
        consecutiveFailures++;
        lastFailureAt = clock.instant();
        lastFailureReason = reason;
    }

    public synchronized void streamConnected() {
        streamExpected = true;
        streamConnected = true;
    }

    public synchronized void streamDisconnected(String reason) {
        streamExpected = true;
        streamConnected = false;
        lastFailureAt = clock.instant();
        lastFailureReason = reason;
    }

    public synchronized void streamStopped() {
        streamExpected = false;
        streamConnected = false;
    }

    public synchronized Snapshot snapshot() {
        return new Snapshot(provider, status(), consecutiveFailures, lastSuccessAt, lastFailureAt,
                lastFailureReason, streamExpected && streamConnected, streamExpected);
    }

    public ProviderStatus status() {
        synchronized (this) {
            if (!enabled) {
                return ProviderStatus.DISABLED;
            }
            if (consecutiveFailures >= DOWN_AFTER_FAILURES) {
                return ProviderStatus.DOWN;
            }
            if (consecutiveFailures > 0 || (streamExpected && !streamConnected)) {
                return ProviderStatus.DEGRADED;
            }
            return anyOutcome || streamConnected ? ProviderStatus.UP : ProviderStatus.UNKNOWN;
        }
    }

    /** A point-in-time view of the provider's health. */
    public record Snapshot(
            String provider,
            ProviderStatus status,
            int consecutiveFailures,
            Instant lastSuccessAt,
            Instant lastFailureAt,
            String lastFailureReason,
            boolean streamConnected,
            boolean streamExpected) {
    }
}
