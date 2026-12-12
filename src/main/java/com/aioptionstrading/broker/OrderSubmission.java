package com.aioptionstrading.broker;

import java.time.Duration;
import java.util.Objects;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Sends orders so that none is ever placed twice.
 *
 * <ol>
 *   <li>Before sending, the order is looked up by its client order id. If the broker already has
 *       it (a retry after a crash, say), that order is returned and nothing is sent.</li>
 *   <li>If a send times out or fails in a way that leaves its outcome unknown, the order is looked
 *       up again, a few times with a pause, until the broker shows it.</li>
 *   <li>If it still doesn't show, the outcome stays unknown and nothing is resent automatically.
 *       Alpaca advises against resending after a timeout, because the first order may still be
 *       on its way. Calling {@link #submit} again later looks the order up first and sends it,
 *       with the same client order id, only if the broker still does not have it.</li>
 * </ol>
 */
public class OrderSubmission {

    private static final Logger log = LoggerFactory.getLogger(OrderSubmission.class);

    private final Broker broker;
    private final int lookups;
    private final Duration pause;
    private final Sleeper sleeper;

    /**
     * @param lookups how many times to look an order up after an unknown outcome
     * @param pause   the wait before each of those lookups
     */
    public OrderSubmission(Broker broker, int lookups, Duration pause, Sleeper sleeper) {
        if (lookups < 1) {
            throw new IllegalArgumentException("lookups must be at least 1");
        }
        this.broker = Objects.requireNonNull(broker, "broker");
        this.lookups = lookups;
        this.pause = Objects.requireNonNull(pause, "pause");
        this.sleeper = Objects.requireNonNull(sleeper, "sleeper");
    }

    /** How an order reached the broker. */
    public enum How {
        /** Sent now, and the broker confirmed it. */
        SENT,
        /** The broker already had it from an earlier attempt; nothing was sent. */
        ALREADY_AT_BROKER,
        /** The send's outcome was unknown; looking it up showed the broker has it. */
        RECONCILED
    }

    public record Result(BrokerOrder order, How how) {
    }

    /**
     * Sends {@code request} unless the broker already has it.
     *
     * @throws BrokerException.OutcomeUnknown when the send's outcome is still unknown after
     *                                        every lookup; the order must stay in the unknown
     *                                        state and must not be sent again yet
     */
    public Result submit(BrokerOrderRequest request) {
        Optional<BrokerOrder> existing = broker.orderByClientOrderId(request.clientOrderId());
        if (existing.isPresent()) {
            log.info("Order {} is already at the broker; not sending it again", request.clientOrderId());
            return new Result(existing.get(), How.ALREADY_AT_BROKER);
        }
        return send(request);
    }

    /** Looks up an order whose outcome is unknown. Empty means the broker does not show it. */
    public Optional<BrokerOrder> reconcile(String clientOrderId) {
        return broker.orderByClientOrderId(clientOrderId);
    }

    private Result send(BrokerOrderRequest request) {
        BrokerException.OutcomeUnknown unknown;
        try {
            return new Result(broker.submit(request), How.SENT);
        } catch (BrokerException.OutcomeUnknown e) {
            unknown = e;
        }
        log.warn("Outcome of order {} is unknown; looking it up before doing anything else", request.clientOrderId());
        for (int attempt = 1; attempt <= lookups; attempt++) {
            pause();
            Optional<BrokerOrder> found;
            try {
                found = broker.orderByClientOrderId(request.clientOrderId());
            } catch (BrokerException.Unavailable e) {
                log.warn("Lookup {} of {} for order {} failed", attempt, lookups, request.clientOrderId());
                continue;
            }
            if (found.isPresent()) {
                return new Result(found.get(), How.RECONCILED);
            }
        }
        throw new BrokerException.OutcomeUnknown("Order " + request.clientOrderId()
                + " was not found after " + lookups + " lookups; do not resend it until it is confirmed absent",
                unknown.status(), unknown);
    }

    private void pause() {
        try {
            sleeper.sleep(pause);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new BrokerException.Unavailable("Interrupted while reconciling an order", 0, e);
        }
    }
}
