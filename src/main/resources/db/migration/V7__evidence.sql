-- INT-015 evidence: an append-only, hash-chained record of decisions, approvals, broker traffic and fills.

CREATE TABLE evidence_entries (
    -- The entry's position in the chain, assigned under the chain-head lock and covered by its hash.
    id                BIGINT       NOT NULL,
    account_id        BIGINT       NULL,
    kind              VARCHAR(20)  NOT NULL,
    subject_type      VARCHAR(40)  NOT NULL,
    subject_ref       VARCHAR(120) NOT NULL,
    payload_json      TEXT         NOT NULL,
    redacted_paths    TEXT         NOT NULL,
    corrects_entry_id BIGINT       NULL,
    recorded_by       VARCHAR(80)  NOT NULL,
    recorded_at       DATETIME(6)  NOT NULL,
    previous_hash     VARCHAR(64)  NOT NULL,
    entry_hash        VARCHAR(64)  NOT NULL,
    PRIMARY KEY (id),
    CONSTRAINT uq_evidence_entries_hash UNIQUE (entry_hash),
    CONSTRAINT fk_evidence_entries_account FOREIGN KEY (account_id) REFERENCES accounts (id),
    CONSTRAINT fk_evidence_entries_corrects FOREIGN KEY (corrects_entry_id) REFERENCES evidence_entries (id),
    CONSTRAINT ck_evidence_entries_kind CHECK (kind IN ('DATA_SNAPSHOT', 'PROMPT', 'MODEL_VERSION',
        'STRATEGY_VERSION', 'POLICY_VERSION', 'APPROVAL', 'RISK_DECISION', 'GOVERNANCE_DECISION',
        'BROKER_REQUEST', 'BROKER_RESPONSE', 'FILL', 'CORRECTION'))
);
CREATE INDEX ix_evidence_entries_subject ON evidence_entries (subject_type, subject_ref, id);

CREATE TABLE evidence_chain_head (
    id        BIGINT      NOT NULL,
    last_hash VARCHAR(64) NOT NULL,
    entries   BIGINT      NOT NULL,
    PRIMARY KEY (id)
);
INSERT INTO evidence_chain_head (id, last_hash, entries)
VALUES (1, '0000000000000000000000000000000000000000000000000000000000000000', 0);
