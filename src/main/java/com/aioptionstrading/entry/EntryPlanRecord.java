package com.aioptionstrading.entry;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;

/** A stored {@link EntryPlan}. Never updated: a plan is fixed before the first entry. */
@Entity
@Table(name = "entry_plans")
public class EntryPlanRecord {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "account_id", nullable = false, updatable = false)
    private Long accountId;

    @Column(name = "position_key", nullable = false, length = 80, updatable = false)
    private String positionKey;

    @Column(name = "strategy_version", nullable = false, length = 80, updatable = false)
    private String strategyVersion;

    @Column(name = "plan_json", nullable = false, columnDefinition = "TEXT", updatable = false)
    private String planJson;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    protected EntryPlanRecord() {
    }

    EntryPlanRecord(long accountId, EntryPlan plan, String planJson) {
        this.accountId = accountId;
        this.positionKey = plan.positionId();
        this.strategyVersion = plan.strategyVersion();
        this.planJson = planJson;
        this.createdAt = plan.createdAt();
    }

    public Long getId() { return id; }
    public Long getAccountId() { return accountId; }
    public String getPositionKey() { return positionKey; }
    public String getStrategyVersion() { return strategyVersion; }
    public String getPlanJson() { return planJson; }
    public Instant getCreatedAt() { return createdAt; }
}
