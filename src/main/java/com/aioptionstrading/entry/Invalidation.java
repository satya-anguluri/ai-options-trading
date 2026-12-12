package com.aioptionstrading.entry;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Objects;

/**
 * A condition, fixed before entry, that ends the thesis: the underlying closing beyond a level, or
 * time running out without the expected move.
 */
public record Invalidation(Type type, BigDecimal level, Instant deadline, String description) {

    public enum Type { PRICE_BELOW, PRICE_ABOVE, DEADLINE }

    public Invalidation {
        Objects.requireNonNull(type, "type");
        Objects.requireNonNull(description, "description");
        if (type == Type.DEADLINE ? deadline == null : level == null) {
            throw new IllegalArgumentException(type + " needs a " + (type == Type.DEADLINE ? "deadline" : "level"));
        }
    }

    public static Invalidation below(String level, String description) {
        return new Invalidation(Type.PRICE_BELOW, new BigDecimal(level), null, description);
    }

    public static Invalidation above(String level, String description) {
        return new Invalidation(Type.PRICE_ABOVE, new BigDecimal(level), null, description);
    }

    public static Invalidation by(Instant deadline, String description) {
        return new Invalidation(Type.DEADLINE, null, deadline, description);
    }

    public boolean triggered(BigDecimal underlyingPrice, Instant now) {
        return switch (type) {
            case PRICE_BELOW -> underlyingPrice != null && underlyingPrice.compareTo(level) < 0;
            case PRICE_ABOVE -> underlyingPrice != null && underlyingPrice.compareTo(level) > 0;
            case DEADLINE -> !now.isBefore(deadline);
        };
    }
}
