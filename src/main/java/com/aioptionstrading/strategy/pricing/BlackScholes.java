package com.aioptionstrading.strategy.pricing;

import com.aioptionstrading.market.OptionRight;

/**
 * Black-Scholes-Merton model value and Greeks for European options with a continuous dividend
 * yield. Used only for modeled (not executable) values: valuing longer-dated legs before their
 * expiry, and filling in Greeks a data provider did not supply. Results are model estimates and
 * are always labelled as such by callers.
 *
 * <p>Inputs: spot {@code s}, strike {@code k}, time to expiry {@code t} in years, risk-free rate
 * {@code r}, dividend yield {@code q}, volatility {@code sigma}. Theta is per calendar day and
 * vega per one volatility point (0.01).
 */
public final class BlackScholes {

    private static final double DAYS_PER_YEAR = 365.0;

    private BlackScholes() {
    }

    public record Greeks(double price, double delta, double gamma, double thetaPerDay, double vegaPerPoint) {
    }

    public static double price(OptionRight right, double s, double k, double t, double r, double q, double sigma) {
        return greeks(right, s, k, t, r, q, sigma).price();
    }

    public static Greeks greeks(OptionRight right, double s, double k, double t, double r, double q, double sigma) {
        if (s <= 0 || k <= 0) {
            throw new IllegalArgumentException("Spot and strike must be positive");
        }
        if (t <= 0 || sigma <= 0) {
            double intrinsic = right == OptionRight.CALL ? Math.max(0, s - k) : Math.max(0, k - s);
            double delta = right == OptionRight.CALL ? (s > k ? 1 : 0) : (s < k ? -1 : 0);
            return new Greeks(intrinsic, delta, 0, 0, 0);
        }
        double sqrtT = Math.sqrt(t);
        double d1 = (Math.log(s / k) + (r - q + 0.5 * sigma * sigma) * t) / (sigma * sqrtT);
        double d2 = d1 - sigma * sqrtT;
        double discQ = Math.exp(-q * t);
        double discR = Math.exp(-r * t);
        double pdf = normalPdf(d1);
        double gamma = discQ * pdf / (s * sigma * sqrtT);
        double vega = s * discQ * pdf * sqrtT / 100.0;
        if (right == OptionRight.CALL) {
            double price = s * discQ * normalCdf(d1) - k * discR * normalCdf(d2);
            double delta = discQ * normalCdf(d1);
            double theta = (-s * discQ * pdf * sigma / (2 * sqrtT) - r * k * discR * normalCdf(d2)
                    + q * s * discQ * normalCdf(d1)) / DAYS_PER_YEAR;
            return new Greeks(price, delta, gamma, theta, vega);
        }
        double price = k * discR * normalCdf(-d2) - s * discQ * normalCdf(-d1);
        double delta = -discQ * normalCdf(-d1);
        double theta = (-s * discQ * pdf * sigma / (2 * sqrtT) + r * k * discR * normalCdf(-d2)
                - q * s * discQ * normalCdf(-d1)) / DAYS_PER_YEAR;
        return new Greeks(price, delta, gamma, theta, vega);
    }

    public static double normalPdf(double x) {
        return Math.exp(-0.5 * x * x) / Math.sqrt(2 * Math.PI);
    }

    /** Standard normal CDF via the complementary error function (Numerical Recipes erfc, |error| &lt; 1.2e-7). */
    public static double normalCdf(double x) {
        return 0.5 * erfc(-x / Math.sqrt(2));
    }

    private static double erfc(double x) {
        double z = Math.abs(x);
        double t = 1 / (1 + 0.5 * z);
        double r = t * Math.exp(-z * z - 1.26551223 + t * (1.00002368 + t * (0.37409196 + t * (0.09678418
                + t * (-0.18628806 + t * (0.27886807 + t * (-1.13520398 + t * (1.48851587
                + t * (-0.82215223 + t * 0.17087277)))))))));
        return x >= 0 ? r : 2 - r;
    }
}
