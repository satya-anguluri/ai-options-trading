-- INT-009 Adaptive Exit Engine: proposed exits with their reasons, and what the engine remembers per position.

CREATE TABLE exit_decisions (
    id                 BIGINT        NOT NULL AUTO_INCREMENT,
    account_id         BIGINT        NOT NULL,
    position_key       VARCHAR(80)   NOT NULL,
    decision_key       VARCHAR(200)  NOT NULL,
    open_position_key  VARCHAR(100)  NULL,
    action             VARCHAR(20)   NOT NULL,
    decision_type      VARCHAR(20)   NOT NULL,
    units              INT           NOT NULL,
    gain_per_unit      DECIMAL(19,4) NOT NULL,
    trailing_stop_gain DECIMAL(19,4) NULL,
    reasons            TEXT          NOT NULL,
    -- For a roll or transformation: the checked candidate, step plan and Guardian verdict, as JSON.
    replacement        TEXT          NULL,
    policy_version     VARCHAR(40)   NOT NULL,
    status             VARCHAR(12)   NOT NULL,
    client_order_id    VARCHAR(64)   NULL,
    status_note        VARCHAR(500)  NULL,
    quoted_at          DATETIME(6)   NOT NULL,
    decided_at         DATETIME(6)   NOT NULL,
    updated_at         DATETIME(6)   NOT NULL,
    PRIMARY KEY (id),
    CONSTRAINT fk_exit_decisions_account FOREIGN KEY (account_id) REFERENCES accounts (id),
    CONSTRAINT uq_exit_decisions_key UNIQUE (account_id, decision_key),
    -- At most one open exit per position: closed rows set this to NULL, which a unique index allows many of.
    CONSTRAINT uq_exit_decisions_open UNIQUE (open_position_key),
    CONSTRAINT ck_exit_decisions_status CHECK (status IN ('PROPOSED', 'SUBMITTED', 'FILLED', 'CANCELED', 'REJECTED')),
    CONSTRAINT ck_exit_decisions_units CHECK (units > 0)
);
CREATE INDEX ix_exit_decisions_position ON exit_decisions (account_id, position_key, id);

CREATE TABLE exit_position_states (
    account_id      BIGINT        NOT NULL,
    position_key    VARCHAR(80)   NOT NULL,
    high_water_gain DECIMAL(19,4) NOT NULL,
    units_at_start  INT           NOT NULL,
    updated_at      DATETIME(6)   NOT NULL,
    PRIMARY KEY (account_id, position_key),
    CONSTRAINT fk_exit_position_states_account FOREIGN KEY (account_id) REFERENCES accounts (id)
);
