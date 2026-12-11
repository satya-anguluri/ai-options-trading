package com.aioptionstrading.strategy.evaluation;

import com.aioptionstrading.market.OptionRight;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/** An option chain for one underlying at one moment: the input to candidate generation. */
public record ChainSnapshot(
        String underlying, BigDecimal underlyingPrice, Instant asOf, LocalDate tradeDate, List<OptionQuote> options) {

    public ChainSnapshot {
        Objects.requireNonNull(underlying, "underlying");
        Objects.requireNonNull(underlyingPrice, "underlyingPrice");
        Objects.requireNonNull(asOf, "asOf");
        Objects.requireNonNull(tradeDate, "tradeDate");
        options = List.copyOf(options);
        if (underlyingPrice.signum() <= 0) {
            throw new IllegalArgumentException("Underlying price must be positive");
        }
    }

    public List<LocalDate> expirations() {
        return options.stream().map(OptionQuote::expiration).distinct().sorted().toList();
    }

    public long daysToExpiry(LocalDate expiration) {
        return ChronoUnit.DAYS.between(tradeDate, expiration);
    }

    public List<OptionQuote> options(LocalDate expiration, OptionRight right) {
        return options.stream()
                .filter(o -> o.expiration().equals(expiration) && o.right() == right)
                .sorted(Comparator.comparing(OptionQuote::strike))
                .toList();
    }

    public Optional<OptionQuote> find(LocalDate expiration, OptionRight right, BigDecimal strike) {
        return options(expiration, right).stream().filter(o -> o.strike().compareTo(strike) == 0).findFirst();
    }
}
