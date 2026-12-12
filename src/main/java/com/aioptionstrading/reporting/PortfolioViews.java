package com.aioptionstrading.reporting;

import com.aioptionstrading.broker.Broker;
import com.aioptionstrading.broker.BrokerAccount;
import com.aioptionstrading.broker.BrokerOrder;
import com.aioptionstrading.broker.BrokerPosition;
import com.aioptionstrading.common.MarketTime;
import com.aioptionstrading.decision.EvidenceType;
import com.aioptionstrading.paper.LedgerEntry;
import com.aioptionstrading.paper.PaperPortfolioConfig;
import com.aioptionstrading.paper.PerformanceLedger;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Builds a {@link PortfolioView} from the broker's current state and the portfolio's ledger. */
public final class PortfolioViews {

    public static final String OBJECTIVE_DISCLAIMER = "A research objective to judge results against. It does not"
            + " make the system trade and is not a promise of returns.";


    private PortfolioViews() {
    }

    /**
     * @param dailyAmbition the owner's daily profit ambition, shown only as a research objective; may be null
     */
    public static PortfolioView build(PaperPortfolioConfig portfolio, Broker broker, PerformanceLedger ledger,
            BigDecimal dailyAmbition, Instant now) {
        BrokerAccount account = broker.account();
        Map<String, Lot> lots = lots(ledger.entries());

        List<PortfolioView.PositionLine> lines = new ArrayList<>();
        BigDecimal unrealized = BigDecimal.ZERO;
        BigDecimal recovered = BigDecimal.ZERO;
        BigDecimal residual = BigDecimal.ZERO;
        for (BrokerPosition p : broker.positions()) {
            if (p.quantity() == 0) {
                continue;
            }
            BigDecimal value = p.marketValue() == null ? BigDecimal.ZERO : p.marketValue();
            BigDecimal basis = p.costBasis() == null ? BigDecimal.ZERO : p.costBasis();
            BigDecimal mark = value.divide(BigDecimal.valueOf(p.quantity()).multiply(BigDecimal.valueOf(p.multiplier())),
                    4, RoundingMode.HALF_EVEN);
            Lot lot = lots.getOrDefault(p.symbol(), new Lot());
            BigDecimal back = lot.proceeds.min(lot.cost);
            BigDecimal atRisk = lot.cost.subtract(back).max(BigDecimal.ZERO);
            if (p.quantity() < 0) {
                // Residual risk is capital paid for long positions; a short paid nothing in.
                back = BigDecimal.ZERO;
                atRisk = BigDecimal.ZERO;
            } else if (lot.cost.signum() == 0) {
                atRisk = basis.max(BigDecimal.ZERO); // not in the ledger: the whole cost basis is still at risk
            }
            BigDecimal gain = value.subtract(basis);
            lines.add(new PortfolioView.PositionLine(p.symbol(), p.quantity(), p.avgEntryPrice(), mark, gain, back,
                    atRisk));
            unrealized = unrealized.add(gain);
            recovered = recovered.add(back);
            residual = residual.add(atRisk);
        }

        List<PortfolioView.OrderLine> orders = new ArrayList<>();
        for (BrokerOrder o : broker.openOrders()) {
            orders.add(new PortfolioView.OrderLine(o.clientOrderId(), o.symbol(), o.quantity(), o.filledQuantity(),
                    o.limitPrice(), o.status().name()));
        }

        BigDecimal realized = lots.values().stream().map(l -> l.realized).reduce(BigDecimal.ZERO, BigDecimal::add);
        List<String> proposals = new ArrayList<>();
        BigDecimal gain = account.equity().subtract(portfolio.startingCash());
        if (gain.signum() > 0 && !portfolio.reinvest()) {
            proposals.add("Proposal: withdraw " + money(gain) + ", the gain above the starting "
                    + money(portfolio.startingCash()) + ". Nothing moves until you decide.");
        } else if (gain.signum() > 0) {
            proposals.add("Proposal: keep the " + money(gain) + " gain invested; new positions are sized on equity."
                    + " Switch reinvestment off to set gains aside instead.");
        }

        PortfolioView.ObjectiveProgress objective = null;
        if (dailyAmbition != null) {
            objective = new PortfolioView.ObjectiveProgress(dailyAmbition, todaysChange(ledger, now),
                    OBJECTIVE_DISCLAIMER);
        }
        return new PortfolioView(portfolio.id(), EvidenceType.PAPER, now, portfolio.startingCash(), account.equity(),
                account.cash(), lines, orders, realized, unrealized, recovered, residual, proposals, objective);
    }

    /** Equity change since the last reading before today, less today's operating cost. */
    static BigDecimal todaysChange(PerformanceLedger ledger, Instant now) {
        LocalDate today = now.atZone(MarketTime.ZONE).toLocalDate();
        BigDecimal before = ledger.startingCash();
        BigDecimal latest = null;
        BigDecimal cost = BigDecimal.ZERO;
        for (LedgerEntry e : ledger.entries()) {
            if (e.kind() == LedgerEntry.Kind.EQUITY) {
                if (e.at().atZone(MarketTime.ZONE).toLocalDate().isBefore(today)) {
                    before = e.amount();
                } else {
                    latest = e.amount();
                }
            } else if (e.kind() == LedgerEntry.Kind.OPERATING_COST && LocalDate.parse(e.ref()).equals(today)) {
                cost = cost.add(e.amount().negate());
            }
        }
        return (latest == null ? BigDecimal.ZERO : latest.subtract(before)).subtract(cost);
    }

    /** Per contract: what was paid, what came back, and what was realized, by average cost. */
    static Map<String, Lot> lots(List<LedgerEntry> entries) {
        Map<String, LedgerEntry.Kind> fillKinds = new HashMap<>();
        for (LedgerEntry e : entries) {
            if (e.kind() == LedgerEntry.Kind.BUY || e.kind() == LedgerEntry.Kind.SELL) {
                fillKinds.put(e.ref(), e.kind());
            }
        }
        Map<String, Lot> lots = new HashMap<>();
        for (LedgerEntry e : entries) {
            if (e.contract() == null) {
                continue;
            }
            Lot lot = lots.computeIfAbsent(e.contract(), c -> new Lot());
            switch (e.kind()) {
                case BUY, ADOPTED -> {
                    lot.quantity += e.quantity();
                    lot.cost = lot.cost.add(e.amount().negate());
                    lot.openCost = lot.openCost.add(e.amount().negate());
                }
                case COMMISSION -> {
                    // A buy's commission is part of its cost; a sale's comes out of its proceeds.
                    if (fillKinds.get(e.ref()) == LedgerEntry.Kind.SELL) {
                        lot.proceeds = lot.proceeds.add(e.amount());
                        lot.realized = lot.realized.add(e.amount());
                    } else {
                        lot.cost = lot.cost.add(e.amount().negate());
                        lot.openCost = lot.openCost.add(e.amount().negate());
                    }
                }
                case SELL, SETTLEMENT -> {
                    if (lot.quantity > 0) {
                        BigDecimal share = lot.openCost.multiply(BigDecimal.valueOf(e.quantity()))
                                .divide(BigDecimal.valueOf(lot.quantity), 4, RoundingMode.HALF_EVEN);
                        lot.realized = lot.realized.add(e.amount()).subtract(share);
                        lot.openCost = lot.openCost.subtract(share);
                        lot.quantity -= e.quantity();
                    }
                    lot.proceeds = lot.proceeds.add(e.amount());
                    if (lot.quantity <= 0) {
                        lot.reset();
                    }
                }
                default -> {
                }
            }
        }
        return lots;
    }

    private static String money(BigDecimal amount) {
        return "$" + amount.setScale(2, RoundingMode.HALF_EVEN).toPlainString();
    }

    static final class Lot {
        long quantity;
        BigDecimal cost = BigDecimal.ZERO;
        BigDecimal openCost = BigDecimal.ZERO;
        BigDecimal proceeds = BigDecimal.ZERO;
        BigDecimal realized = BigDecimal.ZERO;

        void reset() {
            cost = BigDecimal.ZERO;
            openCost = BigDecimal.ZERO;
            proceeds = BigDecimal.ZERO;
        }
    }
}
