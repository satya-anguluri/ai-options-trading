package com.aioptionstrading.exit;

import jakarta.persistence.Column;
import jakarta.persistence.Embeddable;
import jakarta.persistence.EmbeddedId;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import java.io.Serializable;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.Objects;

/** The stored {@link ExitState} of one position, so trailing protection survives a restart. */
@Entity
@Table(name = "exit_position_states")
public class ExitPositionState {

    @Embeddable
    public static class Key implements Serializable {
        @Column(name = "account_id", nullable = false)
        private Long accountId;

        @Column(name = "position_key", nullable = false, length = 80)
        private String positionKey;

        protected Key() {
        }

        public Key(long accountId, String positionKey) {
            this.accountId = accountId;
            this.positionKey = positionKey;
        }

        @Override
        public boolean equals(Object o) {
            return o instanceof Key k && Objects.equals(accountId, k.accountId)
                    && Objects.equals(positionKey, k.positionKey);
        }

        @Override
        public int hashCode() {
            return Objects.hash(accountId, positionKey);
        }
    }

    @EmbeddedId
    private Key key;

    @Column(name = "high_water_gain", nullable = false, precision = 19, scale = 4)
    private BigDecimal highWaterGain;

    @Column(name = "units_at_start", nullable = false)
    private int unitsAtStart;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected ExitPositionState() {
    }

    ExitPositionState(Key key, ExitState state, Instant at) {
        this.key = key;
        update(state, at);
    }

    /**
     * Keeps the higher of the stored and the new best gain, so an evaluation that read an older
     * state and records late never lowers trailing protection.
     */
    void update(ExitState state, Instant at) {
        highWaterGain = highWaterGain == null ? state.highWaterGain() : highWaterGain.max(state.highWaterGain());
        unitsAtStart = state.unitsAtStart();
        updatedAt = at;
    }

    ExitState toState() {
        return new ExitState(highWaterGain, unitsAtStart);
    }
}
