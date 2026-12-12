package com.aioptionstrading.paper;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;

/**
 * Adaptive exits for long options, judged on the price a sale would get (the bid):
 * <ol>
 *   <li>a loss of {@code stopLoss} or more sells everything;</li>
 *   <li>{@code daysBeforeExpiry} days or fewer before expiration sells everything;</li>
 *   <li>a gain of twice {@code takeProfit} sells everything;</li>
 *   <li>a gain of {@code takeProfit} sells half, once, and lets the rest run.</li>
 * </ol>
 */
public record RuleExitAdvisor(BigDecimal takeProfit, BigDecimal stopLoss, int daysBeforeExpiry) implements ExitAdvisor {

    public static RuleExitAdvisor defaults() {
        return new RuleExitAdvisor(new BigDecimal("0.50"), new BigDecimal("0.50"), 1);
    }

    @Override
    public List<ExitInstruction> exits(List<PaperHolding> holdings, Instant now) {
        List<ExitInstruction> out = new ArrayList<>();
        for (PaperHolding h : holdings) {
            if (h.quantity() <= 0 || h.avgPrice().signum() <= 0) {
                continue;
            }
            int all = (int) h.quantity();
            long days = ChronoUnit.DAYS.between(h.today(), h.contract().expiration());
            if (h.quote() == null) {
                if (days <= daysBeforeExpiry) {
                    // Without a quote nothing can be priced; the engine reports it rather than guessing.
                    out.add(new ExitInstruction(h.contract(), all, "expiry", "Expires in " + days + " days"));
                }
                continue;
            }
            BigDecimal change = h.quote().bid().subtract(h.avgPrice()).divide(h.avgPrice(), 4, RoundingMode.HALF_EVEN);
            if (change.compareTo(stopLoss.negate()) <= 0) {
                out.add(new ExitInstruction(h.contract(), all, "stop", "Down " + pct(change.negate())));
            } else if (days <= daysBeforeExpiry) {
                out.add(new ExitInstruction(h.contract(), all, "expiry", "Expires in " + days + " days"));
            } else if (change.compareTo(takeProfit.multiply(BigDecimal.valueOf(2))) >= 0) {
                out.add(new ExitInstruction(h.contract(), all, "target", "Up " + pct(change)));
            } else if (change.compareTo(takeProfit) >= 0 && !h.reduced() && all > 1) {
                out.add(new ExitInstruction(h.contract(), all / 2, "partial", "Up " + pct(change) + "; taking half"));
            }
        }
        return out;
    }

    private static String pct(BigDecimal fraction) {
        return fraction.multiply(BigDecimal.valueOf(100)).setScale(0, RoundingMode.HALF_EVEN).toPlainString() + "%";
    }
}
