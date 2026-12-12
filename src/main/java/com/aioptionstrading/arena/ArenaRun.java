package com.aioptionstrading.arena;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;

/** A stored arena run. Never updated. */
@Entity
@Table(name = "arena_runs")
public class ArenaRun {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "run_key", nullable = false, updatable = false, unique = true, length = 64)
    private String runKey;

    @Column(name = "engine_version", nullable = false, updatable = false, length = 20)
    private String engineVersion;

    @Column(name = "dataset_id", nullable = false, updatable = false, length = 80)
    private String datasetId;

    @Column(name = "dataset_version", nullable = false, updatable = false, length = 40)
    private String datasetVersion;

    @Column(name = "dataset_fingerprint", nullable = false, updatable = false, length = 64)
    private String datasetFingerprint;

    @Column(nullable = false, updatable = false)
    private boolean synthetic;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "report_json", nullable = false, updatable = false, columnDefinition = "LONGTEXT")
    private String reportJson;

    protected ArenaRun() {
    }

    ArenaRun(ArenaReport report, boolean synthetic, String reportJson) {
        this.runKey = report.runKey();
        this.engineVersion = report.engineVersion();
        this.datasetId = report.datasetId();
        this.datasetVersion = report.datasetVersion();
        this.datasetFingerprint = report.datasetFingerprint();
        this.synthetic = synthetic;
        this.createdAt = report.createdAt();
        this.reportJson = reportJson;
    }

    public Long getId() {
        return id;
    }

    public String getRunKey() {
        return runKey;
    }

    public String getReportJson() {
        return reportJson;
    }
}
