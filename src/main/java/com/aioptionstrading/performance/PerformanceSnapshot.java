package com.aioptionstrading.performance;

import com.aioptionstrading.decision.EvidenceType;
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
import java.util.Objects;

/**
 * Account performance for one period, labelled by where the evidence came from so backtest,
 * paper and live results are never blended. Unique per account, period and evidence type.
 */
@Entity
@Table(name = "performance_snapshots")
public class PerformanceSnapshot {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "account_id", nullable = false)
    private Long accountId;

    @Enumerated(EnumType.STRING)
    @Column(name = "period_type", nullable = false, length = 10)
    private PeriodType periodType;

    @Column(name = "period_start", nullable = false)
    private LocalDate periodStart;

    @Column(name = "period_end", nullable = false)
    private LocalDate periodEnd;

    @Enumerated(EnumType.STRING)
    @Column(name = "evidence_type", nullable = false, length = 10)
    private EvidenceType evidenceType;

    @Column(nullable = false, precision = 19, scale = 4)
    private BigDecimal equity;

    @Column(nullable = false, precision = 19, scale = 4)
    private BigDecimal cash;

    @Column(name = "realized_pnl", nullable = false, precision = 19, scale = 4)
    private BigDecimal realizedPnl;

    @Column(name = "unrealized_pnl", nullable = false, precision = 19, scale = 4)
    private BigDecimal unrealizedPnl;

    @Column(nullable = false, precision = 19, scale = 4)
    private BigDecimal fees;

    @Column(name = "net_contributions", nullable = false, precision = 19, scale = 4)
    private BigDecimal netContributions;

    @Column(name = "computed_at", nullable = false)
    private Instant computedAt;

    protected PerformanceSnapshot() {
    }

    public PerformanceSnapshot(Long accountId, PeriodType periodType, LocalDate periodStart, LocalDate periodEnd,
            EvidenceType evidenceType, BigDecimal equity, BigDecimal cash, BigDecimal realizedPnl,
            BigDecimal unrealizedPnl, BigDecimal fees, BigDecimal netContributions, Instant computedAt) {
        if (periodEnd.isBefore(periodStart)) {
            throw new IllegalArgumentException("Period end is before period start");
        }
        this.accountId = Objects.requireNonNull(accountId, "accountId");
        this.periodType = Objects.requireNonNull(periodType, "periodType");
        this.periodStart = periodStart;
        this.periodEnd = periodEnd;
        this.evidenceType = Objects.requireNonNull(evidenceType, "evidenceType");
        this.equity = Objects.requireNonNull(equity, "equity");
        this.cash = Objects.requireNonNull(cash, "cash");
        this.realizedPnl = Objects.requireNonNull(realizedPnl, "realizedPnl");
        this.unrealizedPnl = Objects.requireNonNull(unrealizedPnl, "unrealizedPnl");
        this.fees = Objects.requireNonNull(fees, "fees");
        this.netContributions = Objects.requireNonNull(netContributions, "netContributions");
        this.computedAt = Objects.requireNonNull(computedAt, "computedAt");
    }

    /** Net profit for the period after fees, excluding money added or withdrawn. */
    public BigDecimal netPnl() {
        return realizedPnl.add(unrealizedPnl);
    }

    public Long getId() {
        return id;
    }

    public Long getAccountId() {
        return accountId;
    }

    public PeriodType getPeriodType() {
        return periodType;
    }

    public EvidenceType getEvidenceType() {
        return evidenceType;
    }

    public BigDecimal getEquity() {
        return equity;
    }
}
