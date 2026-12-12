package com.aioptionstrading.intelligence;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.time.LocalDate;

/** A stored report and its snapshot. Never updated: a new run makes a new row. */
@Entity
@Table(name = "intelligence_reports")
public class IntelligenceReportRecord {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, updatable = false, length = 12)
    private IntelligencePhase phase;

    @Column(name = "trading_date", nullable = false, updatable = false)
    private LocalDate tradingDate;

    @Column(name = "generated_at", nullable = false, updatable = false)
    private Instant generatedAt;

    @Column(name = "policy_version", nullable = false, updatable = false, length = 40)
    private String policyVersion;

    @Column(name = "research_model", nullable = false, updatable = false, length = 80)
    private String researchModel;

    @Column(name = "snapshot_sha256", nullable = false, updatable = false, length = 64)
    private String snapshotSha256;

    @Column(name = "executable_count", nullable = false, updatable = false)
    private int executableCount;

    @Column(name = "snapshot_json", nullable = false, updatable = false, columnDefinition = "LONGTEXT")
    private String snapshotJson;

    @Column(name = "report_json", nullable = false, updatable = false, columnDefinition = "LONGTEXT")
    private String reportJson;

    protected IntelligenceReportRecord() {
    }

    IntelligenceReportRecord(IntelligenceReport report, String snapshotJson, String reportJson) {
        this.phase = report.phase();
        this.tradingDate = report.tradingDate();
        this.generatedAt = report.generatedAt();
        this.policyVersion = report.policyVersion();
        this.researchModel = report.researchModelId();
        this.snapshotSha256 = report.snapshotSha256();
        this.executableCount = report.executable().size();
        this.snapshotJson = snapshotJson;
        this.reportJson = reportJson;
    }

    public Long getId() {
        return id;
    }

    public IntelligencePhase getPhase() {
        return phase;
    }

    public LocalDate getTradingDate() {
        return tradingDate;
    }

    public Instant getGeneratedAt() {
        return generatedAt;
    }

    public String getSnapshotSha256() {
        return snapshotSha256;
    }

    public int getExecutableCount() {
        return executableCount;
    }

    public String getSnapshotJson() {
        return snapshotJson;
    }

    public String getReportJson() {
        return reportJson;
    }
}
