package com.aioptionstrading.broker;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Objects;

/**
 * A non-trade options event: an exercise, assignment or expiry, or the share trade that an
 * exercise or assignment produces.
 *
 * @param quantity  signed as the broker reports it: contracts for option events, shares for
 *                  {@link Type#UNDERLYING_TRADE}
 * @param netAmount cash moved by the event; zero for the option side of an event
 * @param price     the trade price for {@link Type#UNDERLYING_TRADE}, otherwise {@code null}
 */
public record OptionEvent(
        String brokerEventId,
        Type type,
        LocalDate date,
        String symbol,
        BigDecimal quantity,
        BigDecimal netAmount,
        BigDecimal price,
        String description) {

    public enum Type {
        EXERCISE,
        ASSIGNMENT,
        EXPIRATION,
        UNDERLYING_TRADE
    }

    public OptionEvent {
        Objects.requireNonNull(brokerEventId, "brokerEventId");
        Objects.requireNonNull(type, "type");
        Objects.requireNonNull(date, "date");
    }
}
