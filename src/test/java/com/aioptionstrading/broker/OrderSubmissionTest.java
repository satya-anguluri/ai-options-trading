package com.aioptionstrading.broker;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.aioptionstrading.market.OccSymbol;
import com.aioptionstrading.order.OrderStatus;
import com.aioptionstrading.order.OrderType;
import com.aioptionstrading.order.PositionEffect;
import com.aioptionstrading.order.TimeInForce;
import com.aioptionstrading.strategy.LegSide;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;

class OrderSubmissionTest {

    /** Monday 14 December 2026, 10:15 a.m. New York time. */
    private static final Instant NOW = Instant.parse("2026-12-14T15:15:00Z");

    private static final BrokerOrderRequest REQUEST = new BrokerOrderRequest("aiot-7", OrderType.LIMIT, TimeInForce.DAY,
            new BigDecimal("1.00"), 1, List.of(new BrokerOrderRequest.Leg(OccSymbol.parse("SPY270115C00600000"),
                    LegSide.BUY, PositionEffect.OPEN, 1)));
    private static final BrokerOrder AT_BROKER = new BrokerOrder("b-7", "aiot-7", "SPY270115C00600000", "new",
            OrderStatus.SUBMITTED, 1, 0, null, new BigDecimal("1.00"), null, null, null, null, List.of());

    private final ScriptedBroker broker = new ScriptedBroker();
    private final List<Duration> sleeps = new ArrayList<>();
    private final OrderSubmission submission = new OrderSubmission(broker, 3, Duration.ofSeconds(2), sleeps::add,
            Clock.fixed(NOW, ZoneOffset.UTC));

    @Test
    void sendsANewOrderOnce() {
        broker.lookups.add(Optional.empty());
        broker.submitOutcomes.add(AT_BROKER);

        OrderSubmission.Result result = submission.submit(REQUEST);

        assertThat(result.how()).isEqualTo(OrderSubmission.How.SENT);
        assertThat(broker.submits).isEqualTo(1);
    }

    @Test
    void doesNotSendAnOrderTheBrokerAlreadyHas() {
        broker.lookups.add(Optional.of(AT_BROKER));

        OrderSubmission.Result result = submission.submit(REQUEST);

        assertThat(result.how()).isEqualTo(OrderSubmission.How.ALREADY_AT_BROKER);
        assertThat(result.order()).isEqualTo(AT_BROKER);
        assertThat(broker.submits).isZero();
    }

    @Test
    void looksAnOrderUpAfterATimeoutInsteadOfResendingIt() {
        broker.lookups.add(Optional.empty());
        broker.submitOutcomes.add(new BrokerException.OutcomeUnknown("timed out", 0, null));
        broker.lookups.add(Optional.empty());
        broker.lookups.add(Optional.of(AT_BROKER));

        OrderSubmission.Result result = submission.submit(REQUEST);

        assertThat(result.how()).isEqualTo(OrderSubmission.How.RECONCILED);
        assertThat(result.order()).isEqualTo(AT_BROKER);
        assertThat(broker.submits).isEqualTo(1);
        assertThat(sleeps).containsExactly(Duration.ofSeconds(2), Duration.ofSeconds(2));
    }

    @Test
    void aFailedLookupIsTriedAgain() {
        broker.lookups.add(Optional.empty());
        broker.submitOutcomes.add(new BrokerException.OutcomeUnknown("timed out", 0, null));
        broker.lookups.add(new BrokerException.Unavailable("reset", 0, null));
        broker.lookups.add(Optional.of(AT_BROKER));

        assertThat(submission.submit(REQUEST).how()).isEqualTo(OrderSubmission.How.RECONCILED);
    }

    @Test
    void anOrderStillNotFoundStaysUnknownAndIsNotResent() {
        broker.lookups.add(Optional.empty());
        broker.submitOutcomes.add(new BrokerException.OutcomeUnknown("timed out", 0, null));
        broker.lookups.add(Optional.empty());
        broker.lookups.add(Optional.empty());
        broker.lookups.add(Optional.empty());

        assertThatThrownBy(() -> submission.submit(REQUEST))
                .isInstanceOf(BrokerException.OutcomeUnknown.class)
                .hasMessageContaining("do not resend it until it is confirmed absent");
        assertThat(broker.submits).isEqualTo(1);
    }

    @Test
    void submittingAgainLaterLooksUpFirstAndResendsUnderTheSameId() {
        broker.lookups.add(Optional.empty());
        broker.submitOutcomes.add(AT_BROKER);

        submission.submit(REQUEST);

        assertThat(broker.submitted).extracting(BrokerOrderRequest::clientOrderId).containsExactly("aiot-7");
    }

    @Test
    void aRejectionIsNotRetried() {
        broker.lookups.add(Optional.empty());
        broker.submitOutcomes.add(new BrokerException.Rejected("insufficient options buying power", 403));

        assertThatThrownBy(() -> submission.submit(REQUEST)).isInstanceOf(BrokerException.Rejected.class);
        assertThat(broker.submits).isEqualTo(1);
        assertThat(broker.lookups).isEmpty();
    }

    @Test
    void anIneligibleOrderIsNotSent() {
        broker.lookups.add(Optional.empty());
        broker.optionsLevel = OptionsLevel.COVERED;

        assertThatThrownBy(() -> submission.submit(REQUEST))
                .isInstanceOf(OrderNotEligibleException.class)
                .hasMessageContaining("needs options level 2");
        assertThat(broker.submits).isZero();
    }

    @Test
    void anOrderWithAnUnknownOutcomeIsOnlyLookedUpUntilConfirmedAbsent() {
        broker.lookups.add(Optional.empty());
        broker.submitOutcomes.add(new BrokerException.OutcomeUnknown("timed out", 0, null));
        broker.lookups.add(Optional.empty());
        broker.lookups.add(Optional.empty());
        broker.lookups.add(Optional.empty());
        assertThatThrownBy(() -> submission.submit(REQUEST)).isInstanceOf(BrokerException.OutcomeUnknown.class);
        assertThat(submission.isUnknown("aiot-7")).isTrue();

        // Still not shown: submitting again only looks it up.
        broker.lookups.add(Optional.empty());
        assertThatThrownBy(() -> submission.submit(REQUEST))
                .isInstanceOf(BrokerException.OutcomeUnknown.class)
                .hasMessageContaining("not sent again until it is confirmed absent");
        assertThat(broker.submits).isEqualTo(1);

        // Once the decision is recorded, it may be sent again under the same id.
        submission.confirmAbsent("aiot-7");
        broker.lookups.add(Optional.empty());
        broker.submitOutcomes.add(AT_BROKER);
        assertThat(submission.submit(REQUEST).how()).isEqualTo(OrderSubmission.How.SENT);
        assertThat(broker.submits).isEqualTo(2);
        assertThat(submission.isUnknown("aiot-7")).isFalse();
    }

    @Test
    void anUnknownOrderThatShowsUpLaterIsNoLongerUnknown() {
        broker.lookups.add(Optional.empty());
        broker.submitOutcomes.add(new BrokerException.OutcomeUnknown("timed out", 0, null));
        broker.lookups.add(Optional.empty());
        broker.lookups.add(Optional.empty());
        broker.lookups.add(Optional.empty());
        assertThatThrownBy(() -> submission.submit(REQUEST)).isInstanceOf(BrokerException.OutcomeUnknown.class);

        broker.lookups.add(Optional.of(AT_BROKER));
        assertThat(submission.reconcile("aiot-7")).contains(AT_BROKER);
        assertThat(submission.isUnknown("aiot-7")).isFalse();
    }

    @Test
    void anInterruptWhileReconcilingKeepsTheOutcomeUnknown() {
        OrderSubmission interrupted = new OrderSubmission(broker, 3, Duration.ofSeconds(2), d -> {
            throw new InterruptedException();
        }, Clock.fixed(NOW, ZoneOffset.UTC));
        broker.lookups.add(Optional.empty());
        broker.submitOutcomes.add(new BrokerException.OutcomeUnknown("timed out", 0, null));
        try {
            assertThatThrownBy(() -> interrupted.submit(REQUEST))
                    .isInstanceOf(BrokerException.OutcomeUnknown.class)
                    .hasMessageContaining("its outcome is still unknown");
            assertThat(Thread.currentThread().isInterrupted()).isTrue();
            assertThat(interrupted.isUnknown("aiot-7")).isTrue();
        } finally {
            Thread.interrupted();
        }
    }

    /** A broker whose answers are scripted in order. */
    static final class ScriptedBroker implements Broker {

        final Deque<Object> lookups = new ArrayDeque<>();
        final Deque<Object> submitOutcomes = new ArrayDeque<>();
        final List<BrokerOrderRequest> submitted = new ArrayList<>();
        int submits;
        OptionsLevel optionsLevel = OptionsLevel.LONG;

        @Override
        @SuppressWarnings("unchecked")
        public Optional<BrokerOrder> orderByClientOrderId(String clientOrderId) {
            Object next = lookups.poll();
            if (next == null) {
                throw new AssertionError("Unexpected lookup");
            }
            if (next instanceof RuntimeException e) {
                throw e;
            }
            return (Optional<BrokerOrder>) next;
        }

        @Override
        public BrokerOrder submit(BrokerOrderRequest request) {
            submits++;
            submitted.add(request);
            Object next = submitOutcomes.poll();
            if (next instanceof RuntimeException e) {
                throw e;
            }
            return (BrokerOrder) next;
        }

        @Override
        public BrokerCapabilities capabilities() {
            return new BrokerCapabilities("scripted", true, 4, false, false, 200, List.of());
        }

        @Override
        public BrokerAccount account() {
            return new BrokerAccount("acct", "PA3TEST", "USD", "ACTIVE", new BigDecimal("50000"),
                    new BigDecimal("25000"), null, new BigDecimal("50000"), new BigDecimal("5000"), optionsLevel,
                    optionsLevel, true, NOW);
        }

        @Override
        public List<BrokerPosition> positions() {
            return List.of();
        }

        @Override
        public List<BrokerOrder> openOrders() {
            return List.of();
        }

        @Override
        public Optional<BrokerOrder> order(String brokerOrderId) {
            throw new UnsupportedOperationException();
        }

        @Override
        public BrokerOrder replace(String brokerOrderId, Replacement replacement) {
            throw new UnsupportedOperationException();
        }

        @Override
        public boolean cancel(String brokerOrderId) {
            throw new UnsupportedOperationException();
        }

        @Override
        public List<BrokerFill> fills(BrokerOrder order) {
            throw new UnsupportedOperationException();
        }

        @Override
        public List<OptionEvent> optionEvents(Instant after) {
            throw new UnsupportedOperationException();
        }

        @Override
        public MarketClock clock() {
            return new MarketClock(NOW, true, null, null);
        }

        @Override
        public List<TradingDay> calendar(LocalDate from, LocalDate to) {
            throw new UnsupportedOperationException();
        }

        @Override
        public List<BrokerOptionContract> optionContracts(String underlying, LocalDate from, LocalDate to) {
            throw new UnsupportedOperationException();
        }
    }
}
