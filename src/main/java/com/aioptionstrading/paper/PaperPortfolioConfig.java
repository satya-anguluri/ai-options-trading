package com.aioptionstrading.paper;

import java.math.BigDecimal;
import java.util.Objects;

/**
 * One independent paper portfolio. Each has its own paper account, ledger and engine, so the $5,000
 * and $15,000 portfolios never share cash or positions.
 *
 * @param id                   short and stable, such as {@code p5k}; it prefixes every order's client id
 * @param reinvest             true sizes new positions on current equity, so gains are reinvested; false
 *                             sizes on the starting capital at most, so gains are set aside
 * @param riskPerPosition      the share of sizing capital one new position may cost, premium and commission
 * @param monthlyOperatingCost data, model and hosting costs charged against the portfolio's results
 * @param strategyVariant      which strategy or Strategy Arena variant feeds this portfolio
 */
public record PaperPortfolioConfig(String id, BigDecimal startingCash, boolean reinvest, BigDecimal riskPerPosition,
        BigDecimal monthlyOperatingCost, String strategyVariant) {

    public PaperPortfolioConfig {
        Objects.requireNonNull(id, "id");
        if (!id.matches("[a-z0-9]{1,8}")) {
            throw new IllegalArgumentException("Portfolio id must be 1-8 lower-case letters or digits");
        }
        Objects.requireNonNull(startingCash, "startingCash");
        Objects.requireNonNull(riskPerPosition, "riskPerPosition");
        Objects.requireNonNull(monthlyOperatingCost, "monthlyOperatingCost");
        if (startingCash.signum() <= 0) {
            throw new IllegalArgumentException("Starting cash must be positive");
        }
        if (riskPerPosition.signum() <= 0 || riskPerPosition.compareTo(BigDecimal.ONE) > 0) {
            throw new IllegalArgumentException("riskPerPosition must be above 0 and at most 1");
        }
        if (monthlyOperatingCost.signum() < 0) {
            throw new IllegalArgumentException("Operating cost cannot be negative");
        }
        strategyVariant = strategyVariant == null ? "default" : strategyVariant;
    }

    /** The two portfolios the platform validates on paper. */
    public static PaperPortfolioConfig small() {
        return new PaperPortfolioConfig("p5k", new BigDecimal("5000"), true, new BigDecimal("0.02"),
                new BigDecimal("125"), "default");
    }

    public static PaperPortfolioConfig large() {
        return new PaperPortfolioConfig("p15k", new BigDecimal("15000"), true, new BigDecimal("0.02"),
                new BigDecimal("125"), "default");
    }

    public PaperPortfolioConfig withVariant(String variant) {
        return new PaperPortfolioConfig(id, startingCash, reinvest, riskPerPosition, monthlyOperatingCost, variant);
    }

    public PaperPortfolioConfig withReinvest(boolean value) {
        return new PaperPortfolioConfig(id, startingCash, value, riskPerPosition, monthlyOperatingCost, strategyVariant);
    }

    public PaperPortfolioConfig withRiskPerPosition(BigDecimal value) {
        return new PaperPortfolioConfig(id, startingCash, reinvest, value, monthlyOperatingCost, strategyVariant);
    }
}
