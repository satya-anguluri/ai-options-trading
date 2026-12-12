package com.aioptionstrading.exit;

import com.aioptionstrading.decision.DecisionType;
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

/**
 * A proposed exit as recorded, with its reasons, policy version and, for a roll or transformation,
 * the replacement that was checked. Only its status moves after it
 * is recorded: PROPOSED, then SUBMITTED, then FILLED, or CANCELED or REJECTED on the way. While it
 * is PROPOSED or SUBMITTED it is the position's one open exit.
 */
@Entity
@Table(name = "exit_decisions")
public class ExitDecisionRecord {

    public enum Status {
        PROPOSED, SUBMITTED, FILLED, CANCELED, REJECTED;

        public boolean open() {
            return this == PROPOSED || this == SUBMITTED;
        }
    }

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "account_id", nullable = false, updatable = false)
    private Long accountId;

    @Column(name = "position_key", nullable = false, length = 80, updatable = false)
    private String positionKey;

    @Column(name = "decision_key", nullable = false, length = 200, updatable = false)
    private String decisionKey;

    @Column(name = "open_position_key", length = 100)
    private String openPositionKey;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20, updatable = false)
    private ExitAction action;

    @Enumerated(EnumType.STRING)
    @Column(name = "decision_type", nullable = false, length = 20, updatable = false)
    private DecisionType decisionType;

    @Column(nullable = false, updatable = false)
    private int units;

    @Column(name = "gain_per_unit", nullable = false, precision = 19, scale = 4, updatable = false)
    private BigDecimal gainPerUnit;

    @Column(name = "trailing_stop_gain", precision = 19, scale = 4, updatable = false)
    private BigDecimal trailingStopGain;

    @Column(nullable = false, columnDefinition = "TEXT", updatable = false)
    private String reasons;

    @Column(columnDefinition = "TEXT", updatable = false)
    private String replacement;

    @Column(name = "policy_version", nullable = false, length = 40, updatable = false)
    private String policyVersion;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 12)
    private Status status;

    @Column(name = "client_order_id", length = 64)
    private String clientOrderId;

    @Column(name = "status_note", length = 500)
    private String statusNote;

    @Column(name = "quoted_at", nullable = false, updatable = false)
    private Instant quotedAt;

    @Column(name = "decided_at", nullable = false, updatable = false)
    private Instant decidedAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected ExitDecisionRecord() {
    }

    ExitDecisionRecord(long accountId, ExitDecision decision, int attempt, String replacement) {
        this.replacement = replacement;
        this.accountId = accountId;
        this.positionKey = decision.positionId();
        this.decisionKey = decision.key() + "#" + attempt;
        this.openPositionKey = openKey(accountId, decision.positionId());
        this.action = decision.action();
        this.decisionType = decision.decisionType();
        this.units = decision.units();
        this.gainPerUnit = decision.gainPerUnit();
        this.trailingStopGain = decision.trailingStopGain();
        this.reasons = String.join("\n", decision.reasons());
        this.policyVersion = decision.policyVersion();
        this.status = Status.PROPOSED;
        this.quotedAt = decision.quotedAt();
        this.decidedAt = decision.decidedAt();
        this.updatedAt = decision.decidedAt();
    }

    static String openKey(long accountId, String positionKey) {
        return accountId + ":" + positionKey;
    }

    void move(Status to, String clientOrderId, String note, Instant at) {
        boolean allowed = switch (status) {
            case PROPOSED -> to == Status.SUBMITTED || to == Status.CANCELED || to == Status.REJECTED;
            case SUBMITTED -> to == Status.FILLED || to == Status.CANCELED || to == Status.REJECTED;
            default -> false;
        };
        if (!allowed) {
            throw new IllegalStateException("Exit " + id + " cannot move from " + status + " to " + to);
        }
        status = to;
        if (clientOrderId != null) {
            this.clientOrderId = clientOrderId;
        }
        if (note != null) {
            statusNote = note.length() > 500 ? note.substring(0, 500) : note;
        }
        openPositionKey = to.open() ? openPositionKey : null;
        updatedAt = at;
    }

    public Long getId() { return id; }
    public Long getAccountId() { return accountId; }
    public String getPositionKey() { return positionKey; }
    public String getDecisionKey() { return decisionKey; }
    public ExitAction getAction() { return action; }
    public DecisionType getDecisionType() { return decisionType; }
    public int getUnits() { return units; }
    public BigDecimal getGainPerUnit() { return gainPerUnit; }
    public BigDecimal getTrailingStopGain() { return trailingStopGain; }
    public List<String> getReasons() { return List.of(reasons.split("\n")); }
    public String getPolicyVersion() { return policyVersion; }
    /**
     * For a roll or transformation, JSON with the checked {@code candidate} (description, target
     * holdings, cash, buy price limits and Guardian proposal), the step {@code plan} in order and the
     * Guardian {@code verdict}, so the replacement can be rebuilt and checked again before it is
     * sent; otherwise {@code null}.
     */
    public String getReplacementJson() { return replacement; }
    public Status getStatus() { return status; }
    public String getClientOrderId() { return clientOrderId; }
    public String getStatusNote() { return statusNote; }
    public Instant getQuotedAt() { return quotedAt; }
    public Instant getDecidedAt() { return decidedAt; }
    public Instant getUpdatedAt() { return updatedAt; }
}
