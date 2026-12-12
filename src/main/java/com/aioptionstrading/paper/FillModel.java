package com.aioptionstrading.paper;

import java.math.BigDecimal;
import java.util.List;
import java.util.Objects;

/**
 * How the simulated broker fills orders. Every assumption here is listed by {@link #disclosures()},
 * and that list goes into each promotion report, because paper results are only as good as these.
 *
 * @param commissionPerContract charged on every contract filled, buys and sells alike
 * @param maxContractsPerMatch  the most contracts one order fills per matching pass; 0 means no limit.
 *                              Values above 0 model thin markets and produce partial fills.
 */
public record FillModel(BigDecimal commissionPerContract, int maxContractsPerMatch) {

    public FillModel {
        Objects.requireNonNull(commissionPerContract, "commissionPerContract");
        if (commissionPerContract.signum() < 0) {
            throw new IllegalArgumentException("Commission cannot be negative");
        }
        if (maxContractsPerMatch < 0) {
            throw new IllegalArgumentException("maxContractsPerMatch cannot be negative");
        }
    }

    public static FillModel defaults() {
        return new FillModel(new BigDecimal("0.65"), 0);
    }

    public List<String> disclosures() {
        return List.of(
                "Buys fill at the quoted ask and sells at the quoted bid, never at the mid",
                "A limit order fills only when the quote reaches its limit, and only during the regular session",
                "No fill without a quote; quotes come from the configured quote source",
                "Commission of " + commissionPerContract.toPlainString() + " per contract on every fill",
                maxContractsPerMatch == 0
                        ? "Orders fill in full when marketable; market depth is not modelled"
                        : "At most " + maxContractsPerMatch + " contracts per order fill per matching pass",
                "Day orders still open at the close expire",
                "Contracts are settled at expiration for their intrinsic value in cash; early assignment is not modelled",
                "Single-leg orders only");
    }
}
