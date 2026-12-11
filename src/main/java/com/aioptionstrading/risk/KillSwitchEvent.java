package com.aioptionstrading.risk;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;

/** One change of an account's kill switch. The latest event is the current state; history is never edited. */
@Entity
@Table(name = "kill_switch_events")
public class KillSwitchEvent {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "account_id", nullable = false, updatable = false)
    private Long accountId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 10, updatable = false)
    private KillSwitchState state;

    @Column(nullable = false, length = 500, updatable = false)
    private String reason;

    @Column(name = "changed_by", nullable = false, length = 120, updatable = false)
    private String changedBy;

    @Column(name = "changed_at", nullable = false, updatable = false)
    private Instant changedAt;

    protected KillSwitchEvent() {
    }

    public KillSwitchEvent(Long accountId, KillSwitchState state, String reason, String changedBy, Instant changedAt) {
        this.accountId = accountId;
        this.state = state;
        this.reason = reason;
        this.changedBy = changedBy;
        this.changedAt = changedAt;
    }

    public Long getId() {
        return id;
    }

    public Long getAccountId() {
        return accountId;
    }

    public KillSwitchState getState() {
        return state;
    }

    public String getReason() {
        return reason;
    }

    public String getChangedBy() {
        return changedBy;
    }

    public Instant getChangedAt() {
        return changedAt;
    }
}
