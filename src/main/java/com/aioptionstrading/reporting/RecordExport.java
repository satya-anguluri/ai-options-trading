package com.aioptionstrading.reporting;

import com.aioptionstrading.paper.LedgerEntry;
import com.aioptionstrading.paper.PerformanceLedger;
import java.math.BigDecimal;
import java.util.List;

/**
 * Exports a portfolio's records as CSV for the owner's own files. Every row carries its evidence
 * label, so paper rows can never be mistaken for live ones.
 */
public final class RecordExport {

    private RecordExport() {
    }

    /** Every ledger entry: orders, fills, commissions, settlements, operating costs and equity readings. */
    public static String ledgerCsv(PerformanceLedger ledger, String label) {
        StringBuilder out = new StringBuilder("label,portfolio,recorded_at,kind,ref,contract,quantity,price,amount,note\n");
        for (LedgerEntry e : ledger.entries()) {
            row(out, label, e.portfolio(), e.at().toString(), e.kind().name(), e.ref(), e.contract(),
                    String.valueOf(e.quantity()), plain(e.price()), plain(e.amount()), e.note());
        }
        return out.toString();
    }

    /** Every closed trade with its result. */
    public static String tradesCsv(PerformanceLedger ledger, String label) {
        StringBuilder out = new StringBuilder("label,portfolio,contract,opened_at,closed_at,pnl,result\n");
        for (PerformanceLedger.ClosedTrade t : ledger.summary().closedTrades()) {
            row(out, label, ledger.portfolio(), t.contract(), t.opened().toString(), t.closed().toString(),
                    plain(t.pnl()), t.win() ? "win" : "loss");
        }
        return out.toString();
    }

    public static String performanceCsv(PerformanceReport report) {
        StringBuilder out = new StringBuilder("label,portfolio,period,start,end,start_equity,end_equity,trading_result,"
                + "commissions,operating_costs,net,wins,losses,max_drawdown\n");
        for (PeriodPerformance p : report.periods()) {
            row(out, p.label().name(), report.portfolio(), p.type().name(), p.start().toString(), p.end().toString(),
                    plain(p.startEquity()), plain(p.endEquity()), plain(p.tradingResult()), plain(p.commissions()),
                    plain(p.operatingCosts()), plain(p.net()), String.valueOf(p.wins()), String.valueOf(p.losses()),
                    plain(p.maxDrawdown()));
        }
        return out.toString();
    }

    private static void row(StringBuilder out, String... cells) {
        for (int i = 0; i < cells.length; i++) {
            if (i > 0) {
                out.append(',');
            }
            out.append(cell(cells[i]));
        }
        out.append('\n');
    }

    /** Quotes a cell when needed, and defuses values a spreadsheet would run as a formula. */
    static String cell(String value) {
        if (value == null) {
            return "";
        }
        String v = value;
        if (!v.isEmpty() && "=+-@".indexOf(v.charAt(0)) >= 0 && !v.matches("-?\\d+(\\.\\d+)?")) {
            v = "'" + v;
        }
        if (v.contains(",") || v.contains("\"") || v.contains("\n") || v.contains("\r")) {
            return "\"" + v.replace("\"", "\"\"") + "\"";
        }
        return v;
    }

    private static String plain(BigDecimal value) {
        return value == null ? null : value.toPlainString();
    }

    static List<String> lines(String csv) {
        return List.of(csv.split("\n"));
    }
}
