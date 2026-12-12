package com.aioptionstrading.research;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;

/**
 * One research run, kept so it can be audited and run again. Runs of the same request share an
 * {@code experimentKey}; each run has its own {@code requestReference}. Never updated.
 */
@Entity
@Table(name = "research_experiments")
public class ExperimentRecord {

    /** Longest provider result kept, in UTF-8 bytes; anything longer is cut at a character and marked. */
    public static final int MAX_RAW = 60_000;

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "experiment_key", nullable = false, updatable = false, length = 64)
    private String experimentKey;

    @Column(name = "request_reference", nullable = false, updatable = false, unique = true, length = 64)
    private String requestReference;

    @Column(nullable = false, updatable = false, length = 40)
    private String provider;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, updatable = false, length = 12)
    private ResearchOutcome.Status status;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, updatable = false, length = 20)
    private StrategyKind strategy;

    @Column(nullable = false, updatable = false, length = 10)
    private String underlying;

    @Column(name = "start_date", nullable = false, updatable = false)
    private LocalDate startDate;

    @Column(name = "end_date", nullable = false, updatable = false)
    private LocalDate endDate;

    @Column(name = "request_json", nullable = false, updatable = false, columnDefinition = "TEXT")
    private String requestJson;

    @Column(name = "capabilities_json", nullable = false, updatable = false, columnDefinition = "TEXT")
    private String capabilitiesJson;

    @Column(updatable = false)
    private Integer trades;

    @Column(name = "win_rate", updatable = false, precision = 9, scale = 6)
    private BigDecimal winRate;

    @Column(name = "net_profit", updatable = false, precision = 19, scale = 4)
    private BigDecimal netProfit;

    @Column(name = "max_drawdown", updatable = false, precision = 19, scale = 4)
    private BigDecimal maxDrawdown;

    @Column(updatable = false, precision = 12, scale = 6)
    private BigDecimal cagr;

    @Column(updatable = false, precision = 12, scale = 6)
    private BigDecimal sharpe;

    @Column(name = "raw_result", updatable = false, columnDefinition = "TEXT")
    private String rawResult;

    @Column(name = "raw_truncated", nullable = false, updatable = false)
    private boolean rawTruncated;

    @Column(nullable = false, updatable = false, columnDefinition = "TEXT")
    private String reasons;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    protected ExperimentRecord() {
    }

    public ExperimentRecord(String experimentKey, BacktestRequest request, String requestJson, String capabilitiesJson,
            ResearchOutcome outcome, Instant now) {
        this.experimentKey = experimentKey;
        this.requestReference = outcome.requestReference();
        this.provider = outcome.provider();
        this.status = outcome.status();
        this.strategy = request.strategy();
        this.underlying = request.underlying();
        this.startDate = request.start();
        this.endDate = request.end();
        this.requestJson = requestJson;
        this.capabilitiesJson = capabilitiesJson;
        BacktestMetrics m = outcome.metrics();
        this.trades = m.trades();
        this.winRate = m.winRate();
        this.netProfit = m.netProfit();
        this.maxDrawdown = m.maxDrawdown();
        this.cagr = m.cagr();
        this.sharpe = m.sharpe();
        String raw = outcome.raw();
        this.rawResult = truncateUtf8(raw, MAX_RAW);
        this.rawTruncated = raw != null && rawResult.length() < raw.length();
        this.reasons = String.join("\n", outcome.reasons());
        this.createdAt = now;
    }

    /**
     * At most {@code maxBytes} of UTF-8, cut at a character boundary: MySQL's TEXT holds 65,535
     * bytes, not characters, and multibyte text reaches that long before 60,000 characters.
     */
    static String truncateUtf8(String text, int maxBytes) {
        if (text == null) {
            return null;
        }
        int bytes = 0;
        int i = 0;
        while (i < text.length()) {
            int cp = text.codePointAt(i);
            int size = cp < 0x80 ? 1 : cp < 0x800 ? 2 : cp < 0x10000 ? 3 : 4;
            if (bytes + size > maxBytes) {
                return text.substring(0, i);
            }
            bytes += size;
            i += Character.charCount(cp);
        }
        return text;
    }

    public Long getId() {
        return id;
    }

    public String getExperimentKey() {
        return experimentKey;
    }

    public String getRequestReference() {
        return requestReference;
    }

    public String getProvider() {
        return provider;
    }

    public ResearchOutcome.Status getStatus() {
        return status;
    }

    public StrategyKind getStrategy() {
        return strategy;
    }

    public String getUnderlying() {
        return underlying;
    }

    public String getRequestJson() {
        return requestJson;
    }

    public String getCapabilitiesJson() {
        return capabilitiesJson;
    }

    public BacktestMetrics getMetrics() {
        return new BacktestMetrics(trades, winRate, netProfit, maxDrawdown, cagr, sharpe);
    }

    public String getRawResult() {
        return rawResult;
    }

    public boolean isRawTruncated() {
        return rawTruncated;
    }

    public String getReasons() {
        return reasons;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }
}
