package com.aioptionstrading.broker;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Objects;

/**
 * A brokerage account's balances and options permissions, as the broker reports them.
 *
 * @param settledCash        settled cash, or {@code null} when the broker does not report it
 *                           (Alpaca's trading API has no settled-cash field)
 * @param optionsBuyingPower what the broker will let new options positions use
 * @param optionsLevel       the options level the account can trade at now (the lower of the
 *                           approved and configured levels)
 * @param canTrade           false when the broker blocks orders for this account
 */
public record BrokerAccount(
        String accountId,
        String accountNumber,
        String currency,
        String status,
        BigDecimal equity,
        BigDecimal cash,
        BigDecimal settledCash,
        BigDecimal buyingPower,
        BigDecimal optionsBuyingPower,
        OptionsLevel optionsLevel,
        OptionsLevel optionsApprovedLevel,
        boolean canTrade,
        Instant readAt) {

    public BrokerAccount {
        Objects.requireNonNull(accountId, "accountId");
        Objects.requireNonNull(optionsLevel, "optionsLevel");
        Objects.requireNonNull(optionsApprovedLevel, "optionsApprovedLevel");
        Objects.requireNonNull(readAt, "readAt");
    }
}
