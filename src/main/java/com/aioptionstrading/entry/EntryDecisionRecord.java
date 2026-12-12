package com.aioptionstrading.entry;

import com.aioptionstrading.risk.RiskVerdict;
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
import java.util.List;

/** One entry decision as recorded, with its reasons, the inputs behind it and its versions. Never updated. */
@Entity
@Table(name = "entry_decisions")
public class EntryDecisionRecord {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "account_id", nullable = false, updatable = false)
    private Long accountId;

    @Column(name = "plan_id", nullable = false, updatable = false)
    private Long planId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 10, updatable = false)
    private EntryAction action;

    @Enumerated(EnumType.STRING)
    @Column(name = "addition_kind", length = 14, updatable = false)
    private AdditionKind additionKind;

    @Column(nullable = false, updatable = false)
    private int units;

    @Column(name = "unit_price", nullable = false, precision = 19, scale = 4, updatable = false)
    private BigDecimal unitPrice;

    @Column(nullable = false, columnDefinition = "TEXT", updatable = false)
    private String reasons;

    @Column(name = "inputs_json", nullable = false, columnDefinition = "TEXT", updatable = false)
    private String inputsJson;

    @Enumerated(EnumType.STRING)
    @Column(name = "risk_status", length = 10, updatable = false)
    private RiskVerdict.Status riskStatus;

    @Column(name = "risk_policy", length = 40, updatable = false)
    private String riskPolicy;

    @Column(name = "strategy_version", nullable = false, length = 80, updatable = false)
    private String strategyVersion;

    @Column(name = "policy_version", nullable = false, length = 40, updatable = false)
    private String policyVersion;

    @Column(name = "quoted_at", nullable = false, updatable = false)
    private Instant quotedAt;

    @Column(name = "decided_at", nullable = false, updatable = false)
    private Instant decidedAt;

    protected EntryDecisionRecord() {
    }

    EntryDecisionRecord(long accountId, long planId, EntryDecision d, String inputsJson) {
        this.accountId = accountId;
        this.planId = planId;
        this.action = d.action();
        this.additionKind = d.kind();
        this.units = d.units();
        this.unitPrice = d.unitPrice();
        this.reasons = String.join("\n", d.reasons());
        this.inputsJson = inputsJson;
        this.riskStatus = d.verdict() == null ? null : d.verdict().status();
        this.riskPolicy = d.verdict() == null ? null : d.verdict().policyVersion();
        this.strategyVersion = d.strategyVersion();
        this.policyVersion = d.policyVersion();
        this.quotedAt = d.quotedAt();
        this.decidedAt = d.decidedAt();
    }

    public Long getId() { return id; }
    public Long getAccountId() { return accountId; }
    public Long getPlanId() { return planId; }
    public EntryAction getAction() { return action; }
    public AdditionKind getAdditionKind() { return additionKind; }
    public int getUnits() { return units; }
    public BigDecimal getUnitPrice() { return unitPrice; }
    public List<String> getReasons() { return List.of(reasons.split("\n")); }
    public String getInputsJson() { return inputsJson; }
    public RiskVerdict.Status getRiskStatus() { return riskStatus; }
    public String getRiskPolicy() { return riskPolicy; }
    public String getStrategyVersion() { return strategyVersion; }
    public String getPolicyVersion() { return policyVersion; }
    public Instant getQuotedAt() { return quotedAt; }
    public Instant getDecidedAt() { return decidedAt; }
}
