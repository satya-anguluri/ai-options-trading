package com.aioptionstrading.marketdata;

/** Whether a market data provider can currently be relied on. */
public enum ProviderStatus {
    /** The integration is switched off. */
    DISABLED,
    /** Enabled, but no request has completed yet. */
    UNKNOWN,
    /** The last request succeeded. */
    UP,
    /** Recent requests failed or the stream is reconnecting; data may be missing or stale. */
    DEGRADED,
    /** Several requests in a row failed; treat the provider as unavailable. */
    DOWN
}
