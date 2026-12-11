package com.aioptionstrading.risk;

import com.aioptionstrading.decision.DecisionType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;

/** The persisted record of one guardian verdict, with its reasons and policy version. Never updated. */
@Entity
@Table(name = "risk_checks")
public class RiskCheck {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "account_id", nullable = false, updatable = false)
    private Long accountId;

    @Column(name = "decision_id", updatable = false)
    private Long decisionId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20, updatable = false)
    private DecisionType action;

    @Column(nullable = false, length = 20, updatable = false)
    private String underlying;

    @Column(name = "requested_quantity", nullable = false, updatable = false)
    private int requestedQuantity;

    @Column(name = "approved_quantity", nullable = false, updatable = false)
    private int approvedQuantity;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 10, updatable = false)
    private RiskVerdict.Status status;

    @Column(nullable = false, columnDefinition = "TEXT", updatable = false)
    private String reasons;

    @Column(name = "policy_version", nullable = false, length = 40, updatable = false)
    private String policyVersion;

    @Enumerated(EnumType.STRING)
    @Column(name = "kill_switch_state", nullable = false, length = 10, updatable = false)
    private KillSwitchState killSwitchState;

    @Column(name = "state_as_of", updatable = false)
    private Instant stateAsOf;

    @Column(name = "checked_at", nullable = false, updatable = false)
    private Instant checkedAt;

    protected RiskCheck() {
    }

    public RiskCheck(Long accountId, Long decisionId, TradeProposal proposal, RiskVerdict verdict, Instant stateAsOf) {
        this.accountId = accountId;
        this.decisionId = decisionId;
        this.action = proposal.action();
        this.underlying = proposal.underlying();
        this.requestedQuantity = verdict.requestedQuantity();
        this.approvedQuantity = verdict.approvedQuantity();
        this.status = verdict.status();
        this.reasons = String.join("\n", verdict.reasons());
        this.policyVersion = verdict.policyVersion();
        this.killSwitchState = verdict.killSwitch();
        this.stateAsOf = stateAsOf;
        this.checkedAt = verdict.evaluatedAt();
    }

    public Long getId() {
        return id;
    }

    public Long getAccountId() {
        return accountId;
    }

    public Long getDecisionId() {
        return decisionId;
    }

    public DecisionType getAction() {
        return action;
    }

    public String getUnderlying() {
        return underlying;
    }

    public int getRequestedQuantity() {
        return requestedQuantity;
    }

    public int getApprovedQuantity() {
        return approvedQuantity;
    }

    public RiskVerdict.Status getStatus() {
        return status;
    }

    public String getReasons() {
        return reasons;
    }

    public String getPolicyVersion() {
        return policyVersion;
    }

    public KillSwitchState getKillSwitchState() {
        return killSwitchState;
    }

    public Instant getStateAsOf() {
        return stateAsOf;
    }

    public Instant getCheckedAt() {
        return checkedAt;
    }
}
