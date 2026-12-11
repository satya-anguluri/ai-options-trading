package com.aioptionstrading.strategy.evaluation;

/**
 * The forecast distribution used to model a candidate's value: an annualized drift (expected
 * return of the underlying) and an annualized volatility, with the price lognormal at the
 * evaluation date. This is an explicit assumption, recorded with the result, not a prediction.
 */
public record Outlook(double annualDrift, double annualVolatility, String source) {

    public Outlook {
        if (annualVolatility <= 0) {
            throw new IllegalArgumentException("Volatility must be positive");
        }
    }
}
