package com.aioptionstrading.recovery;

import java.math.BigDecimal;
import java.math.MathContext;
import java.math.RoundingMode;
import java.util.Objects;

/**
 * Unit accounting for an account shared by several contributors, like a fund's NAV per unit. A
 * contribution buys units at the current value per unit and a withdrawal redeems them, so each
 * contributor's share of gains is fair whenever they joined. Pure math and not yet wired to the
 * ledger; it is the extension point for pooled capital.
 */
public record UnitLedger(BigDecimal units, BigDecimal equity) {

    private static final MathContext MC = MathContext.DECIMAL64;
    /** Value of one unit before any capital comes in. */
    public static final BigDecimal INITIAL_UNIT_VALUE = BigDecimal.TEN;

    public UnitLedger {
        Objects.requireNonNull(units, "units");
        Objects.requireNonNull(equity, "equity");
        if (units.signum() < 0) {
            throw new IllegalArgumentException("Units must not be negative");
        }
        if (units.signum() == 0 && equity.signum() != 0) {
            throw new IllegalArgumentException("An account with no units holds no equity");
        }
    }

    public static UnitLedger empty() {
        return new UnitLedger(BigDecimal.ZERO, BigDecimal.ZERO);
    }

    public BigDecimal unitValue() {
        return units.signum() == 0 ? INITIAL_UNIT_VALUE : equity.divide(units, MC);
    }

    /** Equity changed by trading, with no money in or out. */
    public UnitLedger revalue(BigDecimal newEquity) {
        if (units.signum() == 0) {
            throw new IllegalStateException("Nothing to revalue before the first contribution");
        }
        return new UnitLedger(units, newEquity);
    }

    /** Units a contribution of {@code amount} buys now. */
    public BigDecimal unitsFor(BigDecimal amount) {
        if (amount.signum() <= 0) {
            throw new IllegalArgumentException("A contribution must be positive");
        }
        if (unitValue().signum() <= 0) {
            throw new IllegalStateException("Units have no value; new capital would dilute nothing fairly");
        }
        return amount.divide(unitValue(), MC).setScale(6, RoundingMode.DOWN);
    }

    public UnitLedger contribute(BigDecimal amount) {
        return new UnitLedger(units.add(unitsFor(amount)), equity.add(amount));
    }

    /** Redeems {@code redeemed} units at the current value and returns the ledger afterwards. */
    public UnitLedger redeem(BigDecimal redeemed) {
        if (redeemed.signum() <= 0 || redeemed.compareTo(units) > 0) {
            throw new IllegalArgumentException("Can only redeem between zero and all units");
        }
        BigDecimal paid = valueOf(redeemed);
        BigDecimal left = units.subtract(redeemed);
        return new UnitLedger(left, left.signum() == 0 ? BigDecimal.ZERO : equity.subtract(paid));
    }

    public BigDecimal valueOf(BigDecimal held) {
        return held.multiply(unitValue(), MC).setScale(2, RoundingMode.DOWN);
    }
}
