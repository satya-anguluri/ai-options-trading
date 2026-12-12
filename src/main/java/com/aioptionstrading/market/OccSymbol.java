package com.aioptionstrading.market;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.Objects;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The OCC option symbol, the exact identifier for a listed option contract.
 *
 * <p>Canonical form is 21 characters: the root padded to 6, the expiry as {@code yyMMdd},
 * {@code C} or {@code P}, and the strike times 1000 as 8 digits, e.g.
 * {@code "SPY   260116C00500000"}. Brokers that drop the padding ({@code "SPY260116C00500000"})
 * are accepted by {@link #parse(String)}.
 */
public record OccSymbol(String root, LocalDate expiration, OptionRight right, BigDecimal strike) {

    /** Strict, so an impossible date such as 250231 is refused instead of rolled back to Feb 28. */
    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("uuMMdd")
            .withResolverStyle(java.time.format.ResolverStyle.STRICT);
    private static final Pattern FORMAT = Pattern.compile("^([A-Z0-9.]{1,6})\\s*(\\d{6})([CP])(\\d{8})$");
    private static final BigDecimal THOUSAND = BigDecimal.valueOf(1000);

    public OccSymbol {
        Objects.requireNonNull(root, "root");
        Objects.requireNonNull(expiration, "expiration");
        Objects.requireNonNull(right, "right");
        Objects.requireNonNull(strike, "strike");
        if (root.isBlank() || root.length() > 6) {
            throw new IllegalArgumentException("Option root must be 1-6 characters: " + root);
        }
        if (strike.signum() <= 0) {
            throw new IllegalArgumentException("Strike must be positive: " + strike);
        }
        BigDecimal thousandths = strike.multiply(THOUSAND);
        if (thousandths.stripTrailingZeros().scale() > 0 || thousandths.compareTo(BigDecimal.valueOf(99_999_999)) > 0) {
            throw new IllegalArgumentException("Strike cannot be expressed in OCC format: " + strike);
        }
        strike = strike.setScale(3).stripTrailingZeros();
        if (strike.scale() < 0) {
            strike = strike.setScale(0);
        }
    }

    public static OccSymbol parse(String symbol) {
        Matcher m = FORMAT.matcher(Objects.requireNonNull(symbol, "symbol").trim());
        if (!m.matches()) {
            throw new IllegalArgumentException("Not an OCC option symbol: " + symbol);
        }
        LocalDate expiration;
        try {
            expiration = LocalDate.parse(m.group(2), DATE);
        } catch (java.time.format.DateTimeParseException e) {
            throw new IllegalArgumentException("Not a valid expiration date in " + symbol, e);
        }
        OptionRight right = m.group(3).equals("C") ? OptionRight.CALL : OptionRight.PUT;
        BigDecimal strike = new BigDecimal(m.group(4)).divide(THOUSAND);
        return new OccSymbol(m.group(1), expiration, right, strike);
    }

    /** The padded 21-character form. */
    public String canonical() {
        return String.format("%-6s", root) + compactSuffix();
    }

    /** The unpadded form some brokers use. */
    public String compact() {
        return root + compactSuffix();
    }

    private String compactSuffix() {
        long thousandths = strike.multiply(THOUSAND).longValueExact();
        return expiration.format(DATE) + (right == OptionRight.CALL ? "C" : "P") + String.format("%08d", thousandths);
    }

    @Override
    public String toString() {
        return canonical();
    }
}
