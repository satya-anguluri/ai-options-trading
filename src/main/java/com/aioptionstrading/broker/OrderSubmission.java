package com.aioptionstrading.broker;

import java.time.Clock;
import java.time.Duration;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Sends orders so that none is ever placed twice.
 *
 * <ol>
 *   <li>Before sending, the order is looked up by its client order id. If the broker already has
 *       it (a retry after a crash, say), that order is returned and nothing is sent.</li>
 *   <li>If the broker does not have it, it is checked with {@link OrderEligibility} against the
 *       account, positions, working orders, capabilities and market clock read from the broker
 *       just before sending; an order that fails is not sent.</li>
 *   <li>If a send times out or fails in a way that leaves its outcome unknown, the order is looked
 *       up again, a few times with a pause, until the broker shows it.</li>
 *   <li>If it still doesn't show, the outcome stays unknown and nothing is resent automatically.
 *       Alpaca advises against resending after a timeout, because the first order may still be
 *       on its way. The client order id is remembered as unknown: calling {@link #submit} again
 *       only looks it up, and never sends, until {@link #confirmAbsent} records a decision that
 *       resending is safe.</li>
 * </ol>
 *
 * <p>The unknown ids are kept in memory, so a restart forgets them; callers that keep orders in
 * the database must also keep the unknown state there and reconcile on start-up before sending.
 */
public class OrderSubmission {

    private static final Logger log = LoggerFactory.getLogger(OrderSubmission.class);

    private final Broker broker;
    private final int lookups;
    private final Duration pause;
    private final Sleeper sleeper;
    private final Clock clock;
    private final Set<String> unknown = ConcurrentHashMap.newKeySet();

    /**
     * @param lookups how many times to look an order up after an unknown outcome
     * @param pause   the wait before each of those lookups
     */
    public OrderSubmission(Broker broker, int lookups, Duration pause, Sleeper sleeper) {
        this(broker, lookups, pause, sleeper, Clock.systemUTC());
    }

    /** @param clock the time eligibility is checked at, such as the same-day expiry cut-off */
    public OrderSubmission(Broker broker, int lookups, Duration pause, Sleeper sleeper, Clock clock) {
        if (lookups < 1) {
            throw new IllegalArgumentException("lookups must be at least 1");
        }
        this.broker = Objects.requireNonNull(broker, "broker");
        this.lookups = lookups;
        this.pause = Objects.requireNonNull(pause, "pause");
        this.sleeper = Objects.requireNonNull(sleeper, "sleeper");
        this.clock = Objects.requireNonNull(clock, "clock");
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
     *                                        every lookup, or an earlier send's outcome is still
     *                                        unknown and the order is still not found; the order
     *                                        must stay in the unknown state and must not be sent
     *                                        again until {@link #confirmAbsent} is called
     * @throws OrderNotEligibleException      when the order fails the eligibility checks; nothing
     *                                        is sent
     */
    public Result submit(BrokerOrderRequest request) {
        String id = request.clientOrderId();
        Optional<BrokerOrder> existing = broker.orderByClientOrderId(id);
        if (existing.isPresent()) {
            unknown.remove(id);
            log.info("Order {} is already at the broker; not sending it again", id);
            return new Result(existing.get(), How.ALREADY_AT_BROKER);
        }
        if (unknown.contains(id)) {
            throw new BrokerException.OutcomeUnknown("Order " + id + " had an unknown outcome and is still not found;"
                    + " it is not sent again until it is confirmed absent", 0, null);
        }
        OrderEligibility.check(request, broker.account(), broker.positions(), broker.openOrders(),
                broker.capabilities(), broker.clock(), clock.instant()).requireEligible();
        return send(request);
    }

    /** Looks up an order whose outcome is unknown. Empty means the broker does not show it. */
    public Optional<BrokerOrder> reconcile(String clientOrderId) {
        Optional<BrokerOrder> found = broker.orderByClientOrderId(clientOrderId);
        found.ifPresent(o -> unknown.remove(clientOrderId));
        return found;
    }

    /** Whether an earlier send of this order had an outcome that is still unknown. */
    public boolean isUnknown(String clientOrderId) {
        return unknown.contains(clientOrderId);
    }

    /**
     * Records the decision that an order whose outcome was unknown never reached the broker, so
     * {@link #submit} may send it again under the same client order id. Make this decision only
     * once the broker has had time to show the order, for example after the market closed.
     */
    public void confirmAbsent(String clientOrderId) {
        unknown.remove(clientOrderId);
    }

    private Result send(BrokerOrderRequest request) {
        BrokerException.OutcomeUnknown firstUnknown;
        try {
            return new Result(broker.submit(request), How.SENT);
        } catch (BrokerException.OutcomeUnknown e) {
            firstUnknown = e;
        }
        unknown.add(request.clientOrderId());
        log.warn("Outcome of order {} is unknown; looking it up before doing anything else", request.clientOrderId());
        for (int attempt = 1; attempt <= lookups; attempt++) {
            pause(request.clientOrderId(), firstUnknown);
            Optional<BrokerOrder> found;
            try {
                found = broker.orderByClientOrderId(request.clientOrderId());
            } catch (BrokerException.Unavailable e) {
                log.warn("Lookup {} of {} for order {} failed", attempt, lookups, request.clientOrderId());
                continue;
            }
            if (found.isPresent()) {
                unknown.remove(request.clientOrderId());
                return new Result(found.get(), How.RECONCILED);
            }
        }
        throw new BrokerException.OutcomeUnknown("Order " + request.clientOrderId()
                + " was not found after " + lookups + " lookups; do not resend it until it is confirmed absent",
                firstUnknown.status(), firstUnknown);
    }

    private void pause(String clientOrderId, BrokerException.OutcomeUnknown cause) {
        try {
            sleeper.sleep(pause);
        } catch (InterruptedException e) {
            // The order may already be live; say so rather than hiding it behind a plain failure.
            Thread.currentThread().interrupt();
            BrokerException.OutcomeUnknown stillUnknown = new BrokerException.OutcomeUnknown("Interrupted while"
                    + " reconciling order " + clientOrderId + "; its outcome is still unknown", cause.status(), cause);
            stillUnknown.addSuppressed(e);
            throw stillUnknown;
        }
    }
}
