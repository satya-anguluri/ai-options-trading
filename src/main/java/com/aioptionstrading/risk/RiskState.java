package com.aioptionstrading.risk;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Objects;

/**
 * The account's risk picture at one moment, as reconciled with the broker.
 *
 * @param equity cash plus positions at current marks, so it already includes realized gains and
 *     unrealized losses
 * @param peakEquity highest equity reached, for drawdown
 * @param pnlToday realized plus unrealized change since the start of the trading day
 * @param settledCash cash that has settled
 * @param collateral cash held against open short options
 * @param pendingOrderCash cash committed to working orders
 * @param buyingPower options buying power reported by the broker, which is not equity margin
 * @param exposures open positions and pending orders
 * @param reconciled false when the broker and the platform disagree or the state is unknown
 */
public record RiskState(Instant asOf, BigDecimal equity, BigDecimal peakEquity, BigDecimal pnlToday,
        BigDecimal settledCash, BigDecimal collateral, BigDecimal pendingOrderCash, BigDecimal buyingPower,
        List<Exposure> exposures, boolean reconciled) {

    public RiskState {
        Objects.requireNonNull(asOf, "asOf");
        Objects.requireNonNull(equity, "equity");
        Objects.requireNonNull(peakEquity, "peakEquity");
        Objects.requireNonNull(pnlToday, "pnlToday");
        Objects.requireNonNull(settledCash, "settledCash");
        Objects.requireNonNull(collateral, "collateral");
        Objects.requireNonNull(pendingOrderCash, "pendingOrderCash");
        Objects.requireNonNull(buyingPower, "buyingPower");
        exposures = List.copyOf(exposures);
    }

    public int openPositions() {
        return exposures.size();
    }

    /** Settled cash not tied up as collateral or by working orders, before the reserve. */
    public BigDecimal freeCash() {
        BigDecimal cash = settledCash.subtract(collateral).subtract(pendingOrderCash);
        BigDecimal power = buyingPower.subtract(pendingOrderCash);
        return cash.min(power);
    }

    public BigDecimal netDelta() {
        return exposures.stream().map(Exposure::delta).reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    public BigDecimal netVega() {
        return exposures.stream().map(Exposure::vega).reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    public BigDecimal stressLoss() {
        return exposures.stream().map(Exposure::stressLoss).reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    public BigDecimal maxLossWhere(java.util.function.Predicate<Exposure> filter) {
        return exposures.stream().filter(filter).map(Exposure::maxLoss).reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    /** This state with one more pending order: its exposure counts as if filled and its cash is committed. */
    public RiskState withPending(Exposure exposure, BigDecimal cash) {
        List<Exposure> more = new java.util.ArrayList<>(exposures);
        more.add(exposure);
        return new RiskState(asOf, equity, peakEquity, pnlToday, settledCash, collateral, pendingOrderCash.add(cash),
                buyingPower, more, reconciled);
    }
}
