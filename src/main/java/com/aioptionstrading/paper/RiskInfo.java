package com.aioptionstrading.paper;

import java.math.BigDecimal;
import java.util.Objects;

/**
 * What the risk checks need to know about a contract the engine holds or is buying: its underlying,
 * sector, correlation group and greeks per share. The engine records it in the ledger when it buys,
 * so a restart does not lose it and count the position's exposure as zero.
 */
public record RiskInfo(String underlying, String sector, String correlationGroup, BigDecimal deltaPerShare,
        BigDecimal vegaPerShare) {

    public RiskInfo {
        Objects.requireNonNull(underlying, "underlying");
        deltaPerShare = deltaPerShare == null ? BigDecimal.ZERO : deltaPerShare;
        vegaPerShare = vegaPerShare == null ? BigDecimal.ZERO : vegaPerShare;
    }

    public static RiskInfo of(Candidate c) {
        return new RiskInfo(c.underlying(), c.sector(), c.correlationGroup(), c.deltaPerShare(), c.vegaPerShare());
    }

    /** One line, tab separated, for the ledger's note. */
    String encode() {
        return String.join("\t", clean(underlying), clean(sector), clean(correlationGroup),
                deltaPerShare.toPlainString(), vegaPerShare.toPlainString());
    }

    static RiskInfo decode(String line) {
        String[] f = line.split("\t", -1);
        if (f.length != 5) {
            throw new IllegalArgumentException("Not a risk info line");
        }
        return new RiskInfo(f[0], blankToNull(f[1]), blankToNull(f[2]), new BigDecimal(f[3]), new BigDecimal(f[4]));
    }

    private static String clean(String s) {
        return s == null ? "" : s.replace('\t', ' ').replace('\n', ' ');
    }

    private static String blankToNull(String s) {
        return s.isEmpty() ? null : s;
    }
}
