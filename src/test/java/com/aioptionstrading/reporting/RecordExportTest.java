package com.aioptionstrading.reporting;

import static com.aioptionstrading.reporting.LedgerFixtures.SPY;
import static org.assertj.core.api.Assertions.assertThat;

import com.aioptionstrading.decision.EvidenceType;
import com.aioptionstrading.performance.PeriodType;
import java.time.LocalDate;
import org.junit.jupiter.api.Test;

class RecordExportTest {

    static final LocalDate MON = LocalDate.of(2026, 12, 14);

    @Test
    void exportsLabelledRowsThatSpreadsheetsCannotRun() {
        LedgerFixtures f = new LedgerFixtures().buy(MON, SPY, 6, "0.80").sell(MON, SPY, 6, "1.70")
                .equity(MON, 16, "5532.20");

        String ledger = RecordExport.ledgerCsv(f.ledger, "PAPER");
        assertThat(RecordExport.lines(ledger)).hasSize(6).first().asString().startsWith("label,portfolio");
        assertThat(ledger).contains("PAPER,p5k,").contains(",BUY,f1," + SPY + ",6,0.80,-480.00,");

        assertThat(RecordExport.lines(RecordExport.tradesCsv(f.ledger, "PAPER"))).last().asString()
                .endsWith(",532.20,win");
        assertThat(RecordExport.performanceCsv(PerformanceReporter.report(f.ledger, PeriodType.DAILY,
                EvidenceType.PAPER))).contains("PAPER,p5k,DAILY,2026-12-14");

        assertThat(RecordExport.cell("=HYPERLINK(\"x\")")).isEqualTo("\"'=HYPERLINK(\"\"x\"\")\"");
        assertThat(RecordExport.cell("-480")).isEqualTo("-480");
        assertThat(RecordExport.cell("a,b")).isEqualTo("\"a,b\"");
    }
}
