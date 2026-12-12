package com.aioptionstrading.broker;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.aioptionstrading.market.OccSymbol;
import com.aioptionstrading.order.OrderType;
import com.aioptionstrading.order.PositionEffect;
import com.aioptionstrading.order.TimeInForce;
import com.aioptionstrading.strategy.LegSide;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

class OrderEligibilityTest {

    /** Monday 14 December 2026, 10:15 a.m. New York time. */
    private static final Instant MORNING = Instant.parse("2026-12-14T15:15:00Z");
    private static final MarketClock OPEN = new MarketClock(MORNING, true, null, null);
    private static final MarketClock CLOSED = new MarketClock(MORNING, false, null, null);
    private static final BrokerCapabilities ALPACA = new BrokerCapabilities("alpaca", true, 4, false, false, 200,
            List.of());

    private static final OccSymbol C600 = OccSymbol.parse("SPY270115C00600000");
    private static final OccSymbol C610 = OccSymbol.parse("SPY270115C00610000");
    private static final OccSymbol P580 = OccSymbol.parse("SPY270115P00580000");
    private static final OccSymbol P570 = OccSymbol.parse("SPY270115P00570000");
    private static final OccSymbol AAPL_C200 = OccSymbol.parse("AAPL270115C00200000");
    private static final OccSymbol AAPL_P180 = OccSymbol.parse("AAPL270115P00180000");

    private static BrokerAccount account(OptionsLevel level, String optionsBuyingPower, boolean canTrade) {
        return new BrokerAccount("acct", "PA3TEST", "USD", "ACTIVE", new BigDecimal("50000"), new BigDecimal("25000"),
                null, new BigDecimal("50000"), new BigDecimal(optionsBuyingPower), level, level, canTrade, MORNING);
    }

    private static BrokerOrderRequest.Leg leg(OccSymbol c, LegSide side, PositionEffect effect, int ratio) {
        return new BrokerOrderRequest.Leg(c, side, effect, ratio);
    }

    private static BrokerOrderRequest limit(String price, int qty, BrokerOrderRequest.Leg... legs) {
        return new BrokerOrderRequest("aiot-1", OrderType.LIMIT, TimeInForce.DAY, new BigDecimal(price), qty,
                List.of(legs));
    }

    private static OrderEligibility.Decision check(BrokerOrderRequest order, BrokerAccount account,
            List<BrokerPosition> positions, MarketClock clock, Instant now) {
        return OrderEligibility.check(order, account, positions, ALPACA, clock, now);
    }

    private static OrderEligibility.Decision check(BrokerOrderRequest order, BrokerAccount account) {
        return check(order, account, List.of(), OPEN, MORNING);
    }

    @Test
    void aLongCallWithinBuyingPowerIsEligibleAtLevelTwo() {
        assertThat(check(limit("6.25", 2, leg(C600, LegSide.BUY, PositionEffect.OPEN, 1)),
                account(OptionsLevel.LONG, "5000", true)).eligible()).isTrue();
    }

    @Test
    void buyingToOpenNeedsLevelTwo() {
        assertThat(check(limit("6.25", 1, leg(C600, LegSide.BUY, PositionEffect.OPEN, 1)),
                account(OptionsLevel.COVERED, "5000", true)).reasons())
                .anyMatch(r -> r.contains("needs options level 2"));
    }

    @Test
    void aDebitLargerThanOptionsBuyingPowerIsRefused() {
        assertThat(check(limit("6.25", 10, leg(C600, LegSide.BUY, PositionEffect.OPEN, 1)),
                account(OptionsLevel.LONG, "5000", true)).reasons())
                .containsExactly("The order could cost 6250.00, more than the options buying power of 5000");
    }

    @Test
    void aBlockedAccountOrOneWithoutOptionsCannotTrade() {
        BrokerOrderRequest order = limit("6.25", 1, leg(C600, LegSide.BUY, PositionEffect.OPEN, 1));

        assertThat(check(order, account(OptionsLevel.LONG, "5000", false)).reasons())
                .anyMatch(r -> r.contains("cannot place orders"));
        assertThat(check(order, account(OptionsLevel.NONE, "5000", true)).reasons())
                .anyMatch(r -> r.contains("not enabled"));
    }

    @Test
    void aCoveredCallNeedsTheShares() {
        BrokerOrderRequest sellCall = limit("6.40", 2, leg(AAPL_C200, LegSide.SELL, PositionEffect.OPEN, 1));
        BrokerAccount level1 = account(OptionsLevel.COVERED, "0", true);
        BrokerPosition shares200 = new BrokerPosition("AAPL", null, 200, 1, null, null, null);
        BrokerPosition shares150 = new BrokerPosition("AAPL", null, 150, 1, null, null, null);

        assertThat(check(sellCall, level1, List.of(shares200), OPEN, MORNING).eligible()).isTrue();
        assertThat(check(sellCall, level1, List.of(shares150), OPEN, MORNING).reasons())
                .containsExactly("Selling 2 AAPL270115C00200000 needs 200 shares of AAPL to cover it; 150 are held and 0 of them"
                        + " already cover other calls");
    }

    @Test
    void aCashSecuredPutNeedsBuyingPowerForTheStrike() {
        BrokerOrderRequest sellPut = limit("3.10", 1, leg(AAPL_P180, LegSide.SELL, PositionEffect.OPEN, 1));

        assertThat(check(sellPut, account(OptionsLevel.COVERED, "18000", true)).eligible()).isTrue();
        assertThat(check(sellPut, account(OptionsLevel.COVERED, "17999.99", true)).reasons())
                .anyMatch(r -> r.contains("needs 18000 of options buying power"));
    }

    @Test
    void aDebitSpreadIsEligibleAtLevelThree() {
        BrokerOrderRequest spread = limit("1.90", 3, leg(C600, LegSide.BUY, PositionEffect.OPEN, 1),
                leg(C610, LegSide.SELL, PositionEffect.OPEN, 1));

        assertThat(check(spread, account(OptionsLevel.SPREADS, "1000", true)).eligible()).isTrue();
        assertThat(check(spread, account(OptionsLevel.LONG, "1000", true)).reasons())
                .anyMatch(r -> r.contains("need options level 3"));
    }

    @Test
    void aCreditSpreadIsNotLimitedByTheDebitCheck() {
        BrokerOrderRequest putCredit = limit("-1.20", 5, leg(P580, LegSide.SELL, PositionEffect.OPEN, 1),
                leg(P570, LegSide.BUY, PositionEffect.OPEN, 1));

        assertThat(check(putCredit, account(OptionsLevel.SPREADS, "0", true)).eligible()).isTrue();
    }

    @Test
    void anUncoveredShortLegInAMultiLegOrderIsRefused() {
        BrokerOrderRequest twoShortCalls = limit("-2.00", 1, leg(C600, LegSide.SELL, PositionEffect.OPEN, 1),
                leg(C610, LegSide.SELL, PositionEffect.OPEN, 1));
        BrokerOrderRequest ratio = limit("-0.50", 1, leg(C600, LegSide.BUY, PositionEffect.OPEN, 1),
                leg(C610, LegSide.SELL, PositionEffect.OPEN, 2));

        assertThat(check(twoShortCalls, account(OptionsLevel.SPREADS, "10000", true)).reasons())
                .anyMatch(r -> r.contains("short call leg must be covered"));
        assertThat(check(ratio, account(OptionsLevel.SPREADS, "10000", true)).reasons())
                .anyMatch(r -> r.contains("short call leg must be covered"));
    }

    @Test
    void legRatiosMustBeInLowestTerms() {
        BrokerOrderRequest twoToFour = limit("1.00", 1, leg(C600, LegSide.BUY, PositionEffect.OPEN, 2),
                leg(C610, LegSide.BUY, PositionEffect.OPEN, 4));

        assertThat(check(twoToFour, account(OptionsLevel.SPREADS, "10000", true)).reasons())
                .contains("Leg ratios must have no common factor; divide them by 2");
    }

    @Test
    void moreLegsThanTheBrokerTakesAreRefused() {
        OccSymbol c620 = OccSymbol.parse("SPY270115C00620000");
        OccSymbol c630 = OccSymbol.parse("SPY270115C00630000");
        BrokerOrderRequest five = limit("1.00", 1, leg(C600, LegSide.BUY, PositionEffect.OPEN, 1),
                leg(C610, LegSide.SELL, PositionEffect.OPEN, 1), leg(c620, LegSide.BUY, PositionEffect.OPEN, 1),
                leg(c630, LegSide.SELL, PositionEffect.OPEN, 1), leg(P580, LegSide.BUY, PositionEffect.OPEN, 1));

        assertThat(check(five, account(OptionsLevel.SPREADS, "10000", true)).reasons())
                .contains("The broker accepts at most 4 legs per order");
    }

    @Test
    void legsMustShareOneUnderlyingAndNotRepeatAContract() {
        BrokerOrderRequest mixed = limit("1.00", 1, leg(C600, LegSide.BUY, PositionEffect.OPEN, 1),
                leg(AAPL_C200, LegSide.SELL, PositionEffect.OPEN, 1));
        BrokerOrderRequest repeated = limit("1.00", 1, leg(C600, LegSide.BUY, PositionEffect.OPEN, 1),
                leg(C600, LegSide.SELL, PositionEffect.OPEN, 1));

        assertThat(check(mixed, account(OptionsLevel.SPREADS, "10000", true)).reasons())
                .contains("All legs of a multi-leg order must be on one underlying");
        assertThat(check(repeated, account(OptionsLevel.SPREADS, "10000", true)).reasons())
                .contains("SPY270115C00600000 appears in more than one leg");
    }

    @Test
    void spxAndItsWeeklyRootCountAsOneUnderlying() {
        assertThat(OrderEligibility.underlyingOf("SPXW")).isEqualTo("SPX");
        assertThat(OrderEligibility.underlyingOf("SPY")).isEqualTo("SPY");
    }

    @Test
    void closingNeedsAPositionOnTheRightSide() {
        BrokerOrderRequest sellToClose = limit("7.00", 2, leg(C600, LegSide.SELL, PositionEffect.CLOSE, 1));
        BrokerOrderRequest buyToClose = limit("7.00", 2, leg(C600, LegSide.BUY, PositionEffect.CLOSE, 1));
        BrokerPosition longTwo = new BrokerPosition("SPY270115C00600000", C600, 2, 100, null, null, null);
        BrokerPosition longOne = new BrokerPosition("SPY270115C00600000", C600, 1, 100, null, null, null);
        BrokerPosition shortTwo = new BrokerPosition("SPY270115C00600000", C600, -2, 100, null, null, null);
        BrokerAccount level1 = account(OptionsLevel.COVERED, "0", true);

        assertThat(check(sellToClose, level1, List.of(longTwo), OPEN, MORNING).eligible()).isTrue();
        assertThat(check(sellToClose, level1, List.of(longOne), OPEN, MORNING).reasons())
                .anyMatch(r -> r.contains("needs a long position of at least 2 not already reserved by working orders; the account holds 1"));
        assertThat(check(sellToClose, level1, List.of(shortTwo), OPEN, MORNING).eligible()).isFalse();
        assertThat(check(buyToClose, level1, List.of(shortTwo), OPEN, MORNING).eligible()).isTrue();
        assertThat(check(buyToClose, level1, List.of(), OPEN, MORNING).eligible()).isFalse();
    }

    @Test
    void marketOrdersOnlyWhileTheMarketIsOpen() {
        BrokerOrderRequest market = new BrokerOrderRequest("aiot-2", OrderType.MARKET, TimeInForce.DAY, null, 1,
                List.of(leg(C600, LegSide.BUY, PositionEffect.OPEN, 1)));
        BrokerAccount account = account(OptionsLevel.LONG, "5000", true);

        assertThat(check(market, account, List.of(), OPEN, MORNING).eligible()).isTrue();
        assertThat(check(market, account, List.of(), CLOSED, MORNING).reasons())
                .anyMatch(r -> r.contains("only accepted while the market is open"));
        assertThat(check(market, account, List.of(), null, MORNING).eligible()).isFalse();
    }

    @Test
    void noNewPositionsInTodaysExpiryAfterHalfPastThree() {
        OccSymbol today = OccSymbol.parse("SPY261214C00600000");
        BrokerOrderRequest open = limit("0.50", 1, leg(today, LegSide.BUY, PositionEffect.OPEN, 1));
        BrokerOrderRequest close = limit("0.50", 1, leg(today, LegSide.SELL, PositionEffect.CLOSE, 1));
        BrokerPosition held = new BrokerPosition("SPY261214C00600000", today, 1, 100, null, null, null);
        BrokerAccount account = account(OptionsLevel.LONG, "5000", true);
        Instant before = Instant.parse("2026-12-14T20:29:00Z"); // 3:29 p.m. New York
        Instant after = Instant.parse("2026-12-14T20:30:00Z");  // 3:30 p.m. New York

        assertThat(check(open, account, List.of(held), OPEN, before).eligible()).isTrue();
        assertThat(check(open, account, List.of(held), OPEN, after).reasons())
                .anyMatch(r -> r.contains("after 3:30 p.m. New York time"));
        assertThat(check(close, account, List.of(held), OPEN, after).eligible()).isTrue();
    }

    @Test
    void anExpiredContractIsRefused() {
        OccSymbol expired = OccSymbol.parse("SPY261211C00600000");

        assertThat(check(limit("0.50", 1, leg(expired, LegSide.BUY, PositionEffect.OPEN, 1)),
                account(OptionsLevel.LONG, "5000", true)).reasons()).contains("SPY261211C00600000 has expired");
    }

    @Test
    void reportsEveryReasonAtOnce() {
        BrokerOrderRequest order = limit("6.25", 100, leg(C600, LegSide.BUY, PositionEffect.OPEN, 1));

        OrderEligibility.Decision decision = check(order, account(OptionsLevel.COVERED, "10", false));

        assertThat(decision.reasons()).hasSize(3);
        assertThatThrownBy(decision::requireEligible)
                .isInstanceOf(OrderNotEligibleException.class)
                .satisfies(e -> assertThat(((OrderNotEligibleException) e).reasons()).hasSize(3));
    }

    @Test
    void theRequestItselfRefusesMalformedOrders() {
        List<BrokerOrderRequest.Leg> one = new ArrayList<>(List.of(leg(C600, LegSide.BUY, PositionEffect.OPEN, 1)));
        assertThatThrownBy(() -> new BrokerOrderRequest("has space", OrderType.LIMIT, TimeInForce.DAY,
                BigDecimal.ONE, 1, one)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new BrokerOrderRequest("a", OrderType.LIMIT, TimeInForce.DAY, null, 1, one))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new BrokerOrderRequest("a", OrderType.MARKET, TimeInForce.DAY, BigDecimal.ONE, 1, one))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new BrokerOrderRequest("a", OrderType.LIMIT, TimeInForce.DAY,
                new BigDecimal("-1"), 1, one)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new BrokerOrderRequest("a", OrderType.LIMIT, TimeInForce.DAY, BigDecimal.ONE, 0, one))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new BrokerOrderRequest("a", OrderType.LIMIT, TimeInForce.DAY, BigDecimal.ONE, 1,
                List.of())).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> leg(C600, LegSide.BUY, PositionEffect.OPEN, 0))
                .isInstanceOf(IllegalArgumentException.class);
    }

    private static final OccSymbol AAPL_C210_FEB = OccSymbol.parse("AAPL270219C00210000");
    private static final OccSymbol C600_FEB = OccSymbol.parse("SPY270219C00600000");
    private static final OccSymbol C610_FEB = OccSymbol.parse("SPY270219C00610000");

    @Test
    void sharesAlreadyCoveringAShortCallAreNotCountedAgain() {
        BrokerOrderRequest sellCall = limit("6.40", 1, leg(AAPL_C200, LegSide.SELL, PositionEffect.OPEN, 1));
        BrokerAccount level1 = account(OptionsLevel.COVERED, "0", true);
        BrokerPosition shares100 = new BrokerPosition("AAPL", null, 100, 1, null, null, null);
        BrokerPosition shortCall = new BrokerPosition("AAPL270219C00210000", AAPL_C210_FEB, -1, 100, null, null, null);

        assertThat(check(sellCall, level1, List.of(shares100, shortCall), OPEN, MORNING).reasons())
                .anyMatch(r -> r.contains("100 are held and 100 of them already cover other calls"));
        // A long call that expires no earlier covers the held short call, so the shares are free.
        BrokerPosition longFebCall = new BrokerPosition("AAPL270219C00220000",
                OccSymbol.parse("AAPL270219C00220000"), 1, 100, null, null, null);
        assertThat(check(sellCall, level1, List.of(shares100, shortCall, longFebCall), OPEN, MORNING).eligible())
                .isTrue();
        // A long call that expires earlier does not.
        BrokerPosition longJanCall = new BrokerPosition("AAPL270115C00220000",
                OccSymbol.parse("AAPL270115C00220000"), 1, 100, null, null, null);
        assertThat(check(sellCall, level1, List.of(shares100, shortCall, longJanCall), OPEN, MORNING).eligible())
                .isFalse();
    }

    @Test
    void sharesPromisedToAWorkingCallSaleAreNotCountedAgain() {
        BrokerOrderRequest sellCall = limit("6.40", 1, leg(AAPL_C200, LegSide.SELL, PositionEffect.OPEN, 1));
        BrokerAccount level1 = account(OptionsLevel.COVERED, "0", true);
        BrokerPosition shares100 = new BrokerPosition("AAPL", null, 100, 1, null, null, null);
        BrokerOrder working = new BrokerOrder("b-1", "aiot-0", "AAPL270219C00210000", "new",
                com.aioptionstrading.order.OrderStatus.SUBMITTED, 1, 0, null, new BigDecimal("3.00"), null, null,
                null, null, List.of(), "sell", "sell_to_open");
        BrokerOrder workingClose = new BrokerOrder("b-2", "aiot-9", "AAPL270219C00210000", "new",
                com.aioptionstrading.order.OrderStatus.SUBMITTED, 1, 0, null, new BigDecimal("3.00"), null, null,
                null, null, List.of(), "sell", "sell_to_close");

        assertThat(OrderEligibility.check(sellCall, level1, List.of(shares100), List.of(working), ALPACA, OPEN,
                MORNING).reasons()).anyMatch(r -> r.contains("100 of them already cover other calls"));
        assertThat(OrderEligibility.check(sellCall, level1, List.of(shares100), List.of(workingClose), ALPACA, OPEN,
                MORNING).eligible()).isTrue();
    }

    @Test
    void aLongLegThatExpiresBeforeTheShortDoesNotCoverIt() {
        BrokerAccount level3 = account(OptionsLevel.SPREADS, "10000", true);
        BrokerOrderRequest janLongFebShort = limit("1.00", 1, leg(C600, LegSide.BUY, PositionEffect.OPEN, 1),
                leg(C610_FEB, LegSide.SELL, PositionEffect.OPEN, 1));
        BrokerOrderRequest febLongJanShort = limit("1.00", 1, leg(C600_FEB, LegSide.BUY, PositionEffect.OPEN, 1),
                leg(C610, LegSide.SELL, PositionEffect.OPEN, 1));

        assertThat(check(janLongFebShort, level3).reasons())
                .anyMatch(r -> r.contains("short call leg must be covered") && r.contains("expires no earlier"));
        assertThat(check(febLongJanShort, level3).eligible()).isTrue();
    }

    @Test
    void contractsReservedByWorkingOrdersCannotBeClosedAgain() {
        BrokerOrderRequest sellToClose = limit("7.00", 2, leg(C600, LegSide.SELL, PositionEffect.CLOSE, 1));
        BrokerPosition longTwoReserved = new BrokerPosition("SPY270115C00600000", C600, 2, 100, null, null, null, 0);

        assertThat(check(sellToClose, account(OptionsLevel.COVERED, "0", true), List.of(longTwoReserved), OPEN,
                MORNING).reasons()).anyMatch(r -> r.contains("the account holds 2, of which 0 are free"));
    }

    @Test
    void adjustedContractsAreRefused() {
        BrokerAccount level2 = account(OptionsLevel.LONG, "50000", true);
        BrokerOrderRequest adjustedRoot = limit("1.00", 1,
                leg(OccSymbol.parse("AAPL1270115C00200000"), LegSide.BUY, PositionEffect.OPEN, 1));
        BrokerOrderRequest closeAdjusted = limit("1.00", 1, leg(AAPL_C200, LegSide.SELL, PositionEffect.CLOSE, 1));
        BrokerPosition held = new BrokerPosition("AAPL270115C00200000", AAPL_C200, 1, 150, null, null, null);

        assertThat(check(adjustedRoot, level2).reasons()).anyMatch(r -> r.contains("adjusted contract"));
        assertThat(check(closeAdjusted, level2, List.of(held), OPEN, MORNING).reasons())
                .anyMatch(r -> r.contains("adjusted contract"));
    }
}
