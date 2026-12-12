package com.aioptionstrading.intelligence;

import static com.aioptionstrading.intelligence.Fixtures.NOW;
import static com.aioptionstrading.intelligence.Fixtures.item;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.aioptionstrading.marketdata.DataProvenance;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.Test;

class IntelligenceSnapshotTest {

    private static final LocalDate DAY = LocalDate.of(2026, 12, 11);

    @Test
    void hashIgnoresInputOrderButNotContent() {
        EvidenceItem a = item("A:quote", EvidenceItem.Category.QUOTE, "A", NOW);
        EvidenceItem b = item("B:quote", EvidenceItem.Category.QUOTE, "B", NOW);
        IntelligenceSnapshot one = new IntelligenceSnapshot(IntelligencePhase.PRE_MARKET, DAY, NOW, List.of(a, b));
        IntelligenceSnapshot two = new IntelligenceSnapshot(IntelligencePhase.PRE_MARKET, DAY, NOW, List.of(b, a));
        assertThat(one.sha256()).isEqualTo(two.sha256());
        EvidenceItem changed = new EvidenceItem("B:quote", EvidenceItem.Category.QUOTE, "B", "different", b.provenance());
        assertThat(new IntelligenceSnapshot(IntelligencePhase.PRE_MARKET, DAY, NOW, List.of(a, changed)).sha256())
                .isNotEqualTo(one.sha256());
    }

    @Test
    void refusesEvidenceFromAfterTheSnapshotAndDuplicateIds() {
        EvidenceItem future = new EvidenceItem("A:quote", EvidenceItem.Category.QUOTE, "A", "x",
                new DataProvenance("p", "/e", NOW, NOW.plusSeconds(1)));
        assertThatThrownBy(() -> new IntelligenceSnapshot(IntelligencePhase.INTRADAY, DAY, NOW, List.of(future)))
                .hasMessageContaining("after the snapshot");
        EvidenceItem a = item("A:quote", EvidenceItem.Category.QUOTE, "A", NOW);
        assertThatThrownBy(() -> new IntelligenceSnapshot(IntelligencePhase.INTRADAY, DAY, NOW, List.of(a, a)))
                .hasMessageContaining("Duplicate");
    }
}
