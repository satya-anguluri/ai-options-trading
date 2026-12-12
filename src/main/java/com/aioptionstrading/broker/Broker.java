package com.aioptionstrading.broker;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

/**
 * A brokerage, seen through the operations the platform needs. Alpaca's paper environment is the
 * first implementation; another broker such as Interactive Brokers implements this same interface
 * and declares what it supports in {@link #capabilities()}.
 *
 * <p>Calls that only read may be retried freely. {@link #submit} and {@link #replace} are never
 * retried blindly: when their outcome is unknown they throw {@link BrokerException.OutcomeUnknown},
 * and the caller looks the order up by its client order id before sending anything again (see
 * {@link OrderSubmission}).
 */
public interface Broker {

    BrokerCapabilities capabilities();

    BrokerAccount account();

    List<BrokerPosition> positions();

    /** Open orders, newest first. */
    List<BrokerOrder> openOrders();

    Optional<BrokerOrder> order(String brokerOrderId);

    /** The order sent with this client order id, or empty if the broker never received it. */
    Optional<BrokerOrder> orderByClientOrderId(String clientOrderId);

    BrokerOrder submit(BrokerOrderRequest request);

    BrokerOrder replace(String brokerOrderId, Replacement replacement);

    /**
     * Asks the broker to cancel. Returns false when the order can no longer be cancelled (it
     * filled, expired or was already cancelled); look it up to see which.
     */
    boolean cancel(String brokerOrderId);

    /** Executions of one order, including each leg of a multi-leg order. */
    List<BrokerFill> fills(BrokerOrder order);

    /** Exercises, assignments and expiries recorded after {@code after}. */
    List<OptionEvent> optionEvents(Instant after);

    MarketClock clock();

    List<TradingDay> calendar(LocalDate from, LocalDate to);

    /** Active contracts for one underlying expiring between {@code from} and {@code to}. */
    List<BrokerOptionContract> optionContracts(String underlying, LocalDate from, LocalDate to);
}
