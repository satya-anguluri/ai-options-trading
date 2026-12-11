-- INT-011 Capital Guardian: kill switch with history, and a record of every risk check.

CREATE TABLE kill_switch_events (
    id          BIGINT       NOT NULL AUTO_INCREMENT,
    account_id  BIGINT       NOT NULL,
    state       VARCHAR(10)  NOT NULL,
    reason      VARCHAR(500) NOT NULL,
    changed_by  VARCHAR(120) NOT NULL,
    changed_at  DATETIME(6)  NOT NULL,
    PRIMARY KEY (id),
    CONSTRAINT fk_kill_switch_events_account FOREIGN KEY (account_id) REFERENCES accounts (id),
    CONSTRAINT ck_kill_switch_events_state CHECK (state IN ('ACTIVE', 'HALTED', 'RECOVERY'))
);
CREATE INDEX ix_kill_switch_events_account ON kill_switch_events (account_id, id);

CREATE TABLE risk_checks (
    id                 BIGINT       NOT NULL AUTO_INCREMENT,
    account_id         BIGINT       NOT NULL,
    decision_id        BIGINT       NULL,
    action             VARCHAR(20)  NOT NULL,
    underlying         VARCHAR(20)  NOT NULL,
    requested_quantity INT          NOT NULL,
    approved_quantity  INT          NOT NULL,
    status             VARCHAR(10)  NOT NULL,
    reasons            TEXT         NOT NULL,
    policy_version     VARCHAR(40)  NOT NULL,
    kill_switch_state  VARCHAR(10)  NOT NULL,
    state_as_of        DATETIME(6)  NULL,
    checked_at         DATETIME(6)  NOT NULL,
    PRIMARY KEY (id),
    CONSTRAINT fk_risk_checks_account FOREIGN KEY (account_id) REFERENCES accounts (id),
    CONSTRAINT fk_risk_checks_decision FOREIGN KEY (decision_id) REFERENCES decisions (id),
    CONSTRAINT ck_risk_checks_status CHECK (status IN ('APPROVED', 'RESIZED', 'REJECTED'))
);
CREATE INDEX ix_risk_checks_account_checked ON risk_checks (account_id, checked_at);
