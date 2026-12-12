package com.aioptionstrading.risk;

import java.math.BigDecimal;
import java.util.Objects;

/**
 * One limit the open portfolio is over.
 *
 * @param severity {@code HARD} breaches stop new risk at once; {@code SOFT} ones call for reducing
 *     the named exposure
 * @param scope what is over the limit, such as an underlying, a sector or the whole portfolio
 * @param limit the limit, in the same units as {@code actual}
 */
public record RiskBreach(Kind kind, Severity severity, String scope, BigDecimal limit, BigDecimal actual,
        String detail) {

    public enum Severity { HARD, SOFT }

    public enum Kind {
        STATE_UNKNOWN,
        STATE_STALE,
        DRAWDOWN,
        DAILY_LOSS,
        POSITION_LOSS,
        UNDERLYING_CONCENTRATION,
        SECTOR_CONCENTRATION,
        CORRELATED_CONCENTRATION,
        NET_DELTA,
        NET_VEGA,
        STRESS_LOSS,
        CASH_RESERVE,
        OPEN_POSITIONS,
        UNAUTHORIZED_BORROWING,
        BORROWING,
        FINANCING_RATE,
        MAINTENANCE_CUSHION
    }

    public RiskBreach {
        Objects.requireNonNull(kind, "kind");
        Objects.requireNonNull(severity, "severity");
        Objects.requireNonNull(detail, "detail");
    }
}
