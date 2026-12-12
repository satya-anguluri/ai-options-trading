-- INT-008 Adaptive Entry Engine: the plan fixed before each position's first entry, and every
-- entry decision with its reasons, inputs and versions.

CREATE TABLE entry_plans (
    id               BIGINT       NOT NULL AUTO_INCREMENT,
    account_id       BIGINT       NOT NULL,
    position_key     VARCHAR(80)  NOT NULL,
    strategy_version VARCHAR(80)  NOT NULL,
    plan_json        TEXT         NOT NULL,
    created_at       DATETIME(6)  NOT NULL,
    PRIMARY KEY (id),
    CONSTRAINT fk_entry_plans_account FOREIGN KEY (account_id) REFERENCES accounts (id),
    CONSTRAINT uq_entry_plans_position UNIQUE (account_id, position_key)
);

CREATE TABLE entry_decisions (
    id               BIGINT        NOT NULL AUTO_INCREMENT,
    account_id       BIGINT        NOT NULL,
    plan_id          BIGINT        NOT NULL,
    action           VARCHAR(10)   NOT NULL,
    addition_kind    VARCHAR(14)   NULL,
    units            INT           NOT NULL,
    unit_price       DECIMAL(19,4) NOT NULL,
    reasons          TEXT          NOT NULL,
    inputs_json      TEXT          NOT NULL,
    risk_status      VARCHAR(10)   NULL,
    risk_policy      VARCHAR(40)   NULL,
    strategy_version VARCHAR(80)   NOT NULL,
    policy_version   VARCHAR(40)   NOT NULL,
    quoted_at        DATETIME(6)   NOT NULL,
    decided_at       DATETIME(6)   NOT NULL,
    PRIMARY KEY (id),
    CONSTRAINT fk_entry_decisions_account FOREIGN KEY (account_id) REFERENCES accounts (id),
    CONSTRAINT fk_entry_decisions_plan FOREIGN KEY (plan_id) REFERENCES entry_plans (id),
    CONSTRAINT ck_entry_decisions_action CHECK (action IN ('ENTER', 'ADD', 'HOLD', 'EXIT', 'NO_TRADE')),
    CONSTRAINT ck_entry_decisions_units CHECK (units >= 0)
);
CREATE INDEX ix_entry_decisions_plan ON entry_decisions (plan_id, id);
