package com.aioptionstrading.audit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import jakarta.persistence.EntityManager;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Transactional;

@SpringBootTest
@ActiveProfiles("test")
class EvidenceServiceTest {

    @Autowired EvidenceService evidence;
    @Autowired JdbcTemplate jdbc;
    @Autowired EntityManager em;

    /** Writes behind JPA's back, then forgets cached entities so verify() reads what is stored. */
    private void tamper(String sql, Object... args) {
        em.flush();
        jdbc.update(sql, args);
        em.clear();
    }

    @Test
    void recordsRedactedEntriesThatChainAndVerify() {
        EvidenceEntry first = evidence.record(EvidenceKind.BROKER_REQUEST, null, "order", "evidence-test-1",
                Map.of("symbol", "SPY", "authorization", "Bearer secret-value"), "test");
        EvidenceEntry second = evidence.record(EvidenceKind.FILL, null, "order", "evidence-test-1",
                Map.of("price", "1.25"), "test");

        assertThat(first.getPayloadJson()).doesNotContain("secret-value").contains(Redactor.MASK);
        assertThat(first.getRedactedPaths()).contains("$.authorization");
        assertThat(second.getPreviousHash()).isEqualTo(first.getEntryHash());
        assertThat(evidence.history("order", "evidence-test-1")).extracting(EvidenceEntry::getId)
                .containsExactly(first.getId(), second.getId());
        assertThat(evidence.verify().intact()).isTrue();
    }

    @Test
    void correctionsAreNewEntriesThatLeaveTheOriginalAlone() {
        EvidenceEntry original = evidence.record(EvidenceKind.RISK_DECISION, null, "decision", "evidence-test-2",
                Map.of("status", "APPROVED"), "test");
        EvidenceEntry fix = evidence.correct(original.getId(), Map.of("status", "REJECTED"), "Wrong verdict copied",
                "reviewer");

        assertThat(fix.getKind()).isEqualTo(EvidenceKind.CORRECTION);
        assertThat(fix.getCorrectsEntryId()).isEqualTo(original.getId());
        assertThat(evidence.corrections(original.getId())).extracting(EvidenceEntry::getId).containsExactly(fix.getId());
        assertThat(jdbc.queryForObject("SELECT payload_json FROM evidence_entries WHERE id = ?", String.class,
                original.getId())).isEqualTo(original.getPayloadJson());
        assertThat(evidence.verify().intact()).isTrue();
        assertThatThrownBy(() -> evidence.correct(original.getId(), Map.of(), " ", "reviewer"))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @Transactional
    void detectsAnEditedEntry() {
        EvidenceEntry e = evidence.record(EvidenceKind.APPROVAL, null, "decision", "evidence-test-3",
                Map.of("approved", true), "test");
        tamper("UPDATE evidence_entries SET payload_json = ? WHERE id = ?", "{\"approved\":false}", e.getId());

        EvidenceService.Verification v = evidence.verify();
        assertThat(v.intact()).isFalse();
        assertThat(v.firstBrokenId()).isEqualTo(e.getId());
    }

    @Test
    @Transactional
    void detectsARemovedEntry() {
        EvidenceEntry a = evidence.record(EvidenceKind.APPROVAL, null, "decision", "evidence-test-4", Map.of(), "test");
        EvidenceEntry b = evidence.record(EvidenceKind.APPROVAL, null, "decision", "evidence-test-4", Map.of("n", 2),
                "test");
        evidence.record(EvidenceKind.APPROVAL, null, "decision", "evidence-test-4", Map.of("n", 3), "test");
        tamper("DELETE FROM evidence_entries WHERE id = ?", b.getId());

        EvidenceService.Verification v = evidence.verify();
        assertThat(v.intact()).isFalse();
        assertThat(v.firstBrokenId()).isGreaterThan(a.getId());
    }

    @Test
    @Transactional
    void detectsTheNewestEntryRemoved() {
        EvidenceEntry e = evidence.record(EvidenceKind.FILL, null, "order", "evidence-test-5", Map.of(), "test");
        tamper("DELETE FROM evidence_entries WHERE id = ?", e.getId());

        EvidenceService.Verification v = evidence.verify();
        assertThat(v.intact()).isFalse();
        assertThat(v.problem()).contains("newest");
    }

    @Test
    @Transactional
    void detectsAChangedIdOnTheNewestEntry() {
        EvidenceEntry e = evidence.record(EvidenceKind.FILL, null, "order", "evidence-test-6", Map.of(), "test");
        tamper("UPDATE evidence_entries SET id = ? WHERE id = ?", e.getId() + 1000, e.getId());

        assertThat(evidence.verify().intact()).isFalse();
    }

    @Test
    @Transactional
    void detectsATimeChangedWithinTheSameMillisecond() {
        EvidenceEntry e = evidence.record(EvidenceKind.FILL, null, "order", "evidence-test-7", Map.of(), "test");
        tamper("UPDATE evidence_entries SET recorded_at = ? WHERE id = ?",
                java.sql.Timestamp.from(e.getRecordedAt().plusNanos(1_000)), e.getId());

        EvidenceService.Verification v = evidence.verify();
        assertThat(v.intact()).isFalse();
        assertThat(v.firstBrokenId()).isEqualTo(e.getId());
    }

    @Test
    @Transactional
    void verifiedEntriesAreNotKeptInMemory() {
        EvidenceEntry e = evidence.record(EvidenceKind.FILL, null, "order", "evidence-test-8", Map.of(), "test");
        em.flush();
        em.clear();

        assertThat(evidence.verify().intact()).isTrue();
        assertThat(em.unwrap(org.hibernate.Session.class).getStatistics().getEntityKeys())
                .noneMatch(k -> String.valueOf(k).contains("EvidenceEntry"));
        assertThat(e.getId()).isPositive();
    }

    @Test
    void rejectsSubjectsThatAreMissingOrTooLong() {
        assertThatThrownBy(() -> evidence.record(EvidenceKind.FILL, null, "order", " ", List.of(), "test"))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> evidence.record(EvidenceKind.FILL, null, "order", "x".repeat(121), List.of(), "test"))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
