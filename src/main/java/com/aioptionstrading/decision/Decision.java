package com.aioptionstrading.decision;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.Objects;

/**
 * A recorded trading decision with its rationale and the versions of the policy and model that
 * produced it, so every action (including NO_TRADE) can be traced and replayed.
 */
@Entity
@Table(name = "decisions")
public class Decision {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "account_id", nullable = false)
    private Long accountId;

    @Column(name = "strategy_id")
    private Long strategyId;

    @Column(name = "market_snapshot_id")
    private Long marketSnapshotId;

    @Enumerated(EnumType.STRING)
    @Column(name = "decision_type", nullable = false, length = 20)
    private DecisionType type;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private DecisionStatus status;

    @Column(nullable = false, columnDefinition = "TEXT")
    private String rationale;

    @Column(name = "policy_version", nullable = false, length = 40)
    private String policyVersion;

    @Column(name = "model_version", length = 80)
    private String modelVersion;

    @Enumerated(EnumType.STRING)
    @Column(name = "evidence_type", nullable = false, length = 10)
    private EvidenceType evidenceType;

    @Column(name = "decided_at", nullable = false)
    private Instant decidedAt;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    protected Decision() {
    }

    public Decision(Long accountId, DecisionType type, String rationale, String policyVersion,
            EvidenceType evidenceType, Instant decidedAt, Instant now) {
        this.accountId = Objects.requireNonNull(accountId, "accountId");
        this.type = Objects.requireNonNull(type, "type");
        if (rationale == null || rationale.isBlank()) {
            throw new IllegalArgumentException("Every decision needs a rationale");
        }
        this.rationale = rationale;
        this.policyVersion = Objects.requireNonNull(policyVersion, "policyVersion");
        this.evidenceType = Objects.requireNonNull(evidenceType, "evidenceType");
        this.status = DecisionStatus.PROPOSED;
        this.decidedAt = Objects.requireNonNull(decidedAt, "decidedAt");
        this.createdAt = Objects.requireNonNull(now, "now");
    }

    public Decision withContext(Long strategyId, Long marketSnapshotId, String modelVersion) {
        this.strategyId = strategyId;
        this.marketSnapshotId = marketSnapshotId;
        this.modelVersion = modelVersion;
        return this;
    }

    public Long getId() {
        return id;
    }

    public Long getAccountId() {
        return accountId;
    }

    public DecisionType getType() {
        return type;
    }

    public DecisionStatus getStatus() {
        return status;
    }

    public String getRationale() {
        return rationale;
    }

    public String getPolicyVersion() {
        return policyVersion;
    }

    public EvidenceType getEvidenceType() {
        return evidenceType;
    }

    public Instant getDecidedAt() {
        return decidedAt;
    }
}
