-- INT-001 foundation schema.
--
-- Conventions
--   * Money and prices are DECIMAL(19,4) (average prices DECIMAL(19,6)); quantities of contracts/shares are whole numbers.
--   * Every timestamp is stored in UTC as DATETIME(6). The application forces the JDBC time zone to UTC.
--   * Reference data (instruments, option contracts, market snapshots) is shared and append-only.
--   * Everything that reflects a decision, an order or money carries account_id and is always
--     queried with it, so accounts are isolated from each other.
--   * Enumerations are VARCHAR columns validated by the application, which keeps migrations
--     simple to evolve and portable to the H2 database used by fast tests.

CREATE TABLE accounts (
    id              BIGINT       NOT NULL AUTO_INCREMENT,
    name            VARCHAR(120) NOT NULL,
    owner_type      VARCHAR(20)  NOT NULL,
    trading_mode    VARCHAR(10)  NOT NULL,
    base_currency   CHAR(3)      NOT NULL,
    status          VARCHAR(20)  NOT NULL,
    created_at      DATETIME(6)  NOT NULL,
    updated_at      DATETIME(6)  NOT NULL,
    version         BIGINT       NOT NULL DEFAULT 0,
    PRIMARY KEY (id),
    CONSTRAINT ck_accounts_trading_mode CHECK (trading_mode IN ('PAPER', 'LIVE'))
);

CREATE TABLE instruments (
    id              BIGINT       NOT NULL AUTO_INCREMENT,
    symbol          VARCHAR(16)  NOT NULL,
    instrument_type VARCHAR(16)  NOT NULL,
    currency        CHAR(3)      NOT NULL,
    created_at      DATETIME(6)  NOT NULL,
    PRIMARY KEY (id),
    CONSTRAINT uk_instruments_symbol UNIQUE (symbol)
);

CREATE TABLE option_contracts (
    id                  BIGINT        NOT NULL AUTO_INCREMENT,
    underlying_id       BIGINT        NOT NULL,
    occ_symbol          VARCHAR(32)   NOT NULL,
    expiration_date     DATE          NOT NULL,
    strike_price        DECIMAL(19,4) NOT NULL,
    option_right        VARCHAR(4)    NOT NULL,
    exercise_style      VARCHAR(10)   NOT NULL,
    contract_multiplier INT           NOT NULL,
    created_at          DATETIME(6)   NOT NULL,
    PRIMARY KEY (id),
    CONSTRAINT uk_option_contracts_occ UNIQUE (occ_symbol),
    CONSTRAINT fk_option_contracts_underlying FOREIGN KEY (underlying_id) REFERENCES instruments (id),
    CONSTRAINT ck_option_contracts_multiplier CHECK (contract_multiplier > 0),
    CONSTRAINT ck_option_contracts_strike CHECK (strike_price > 0)
);

CREATE TABLE market_snapshots (
    id                 BIGINT        NOT NULL AUTO_INCREMENT,
    instrument_id      BIGINT        NOT NULL,
    option_contract_id BIGINT        NULL,
    source             VARCHAR(40)   NOT NULL,
    as_of              DATETIME(6)   NOT NULL,
    captured_at        DATETIME(6)   NOT NULL,
    bid_price          DECIMAL(19,4) NULL,
    ask_price          DECIMAL(19,4) NULL,
    last_price         DECIMAL(19,4) NULL,
    underlying_price   DECIMAL(19,4) NULL,
    implied_volatility DECIMAL(12,6) NULL,
    delta              DECIMAL(12,6) NULL,
    gamma              DECIMAL(12,6) NULL,
    theta              DECIMAL(12,6) NULL,
    vega               DECIMAL(12,6) NULL,
    volume             BIGINT        NULL,
    open_interest      BIGINT        NULL,
    PRIMARY KEY (id),
    CONSTRAINT fk_market_snapshots_instrument FOREIGN KEY (instrument_id) REFERENCES instruments (id),
    CONSTRAINT fk_market_snapshots_contract FOREIGN KEY (option_contract_id) REFERENCES option_contracts (id)
);
CREATE INDEX ix_market_snapshots_instrument_as_of ON market_snapshots (instrument_id, as_of);

CREATE TABLE strategies (
    id               BIGINT       NOT NULL AUTO_INCREMENT,
    account_id       BIGINT       NOT NULL,
    name             VARCHAR(120) NOT NULL,
    strategy_type    VARCHAR(40)  NOT NULL,
    strategy_version VARCHAR(40)  NOT NULL,
    status           VARCHAR(20)  NOT NULL,
    parameters_json  TEXT         NULL,
    created_at       DATETIME(6)  NOT NULL,
    updated_at       DATETIME(6)  NOT NULL,
    version          BIGINT       NOT NULL DEFAULT 0,
    PRIMARY KEY (id),
    CONSTRAINT fk_strategies_account FOREIGN KEY (account_id) REFERENCES accounts (id)
);
CREATE INDEX ix_strategies_account ON strategies (account_id);

CREATE TABLE strategy_legs (
    id                 BIGINT      NOT NULL AUTO_INCREMENT,
    strategy_id        BIGINT      NOT NULL,
    leg_index          INT         NOT NULL,
    instrument_id      BIGINT      NOT NULL,
    option_contract_id BIGINT      NULL,
    side               VARCHAR(4)  NOT NULL,
    ratio_quantity     INT         NOT NULL,
    PRIMARY KEY (id),
    CONSTRAINT uk_strategy_legs_index UNIQUE (strategy_id, leg_index),
    CONSTRAINT fk_strategy_legs_strategy FOREIGN KEY (strategy_id) REFERENCES strategies (id),
    CONSTRAINT fk_strategy_legs_instrument FOREIGN KEY (instrument_id) REFERENCES instruments (id),
    CONSTRAINT fk_strategy_legs_contract FOREIGN KEY (option_contract_id) REFERENCES option_contracts (id),
    CONSTRAINT ck_strategy_legs_ratio CHECK (ratio_quantity > 0)
);

CREATE TABLE decisions (
    id                 BIGINT       NOT NULL AUTO_INCREMENT,
    account_id         BIGINT       NOT NULL,
    strategy_id        BIGINT       NULL,
    market_snapshot_id BIGINT       NULL,
    decision_type      VARCHAR(20)  NOT NULL,
    status             VARCHAR(20)  NOT NULL,
    rationale          TEXT         NOT NULL,
    policy_version     VARCHAR(40)  NOT NULL,
    model_version      VARCHAR(80)  NULL,
    evidence_type      VARCHAR(10)  NOT NULL,
    decided_at         DATETIME(6)  NOT NULL,
    created_at         DATETIME(6)  NOT NULL,
    PRIMARY KEY (id),
    CONSTRAINT fk_decisions_account FOREIGN KEY (account_id) REFERENCES accounts (id),
    CONSTRAINT fk_decisions_strategy FOREIGN KEY (strategy_id) REFERENCES strategies (id),
    CONSTRAINT fk_decisions_snapshot FOREIGN KEY (market_snapshot_id) REFERENCES market_snapshots (id)
);
CREATE INDEX ix_decisions_account_decided ON decisions (account_id, decided_at);

CREATE TABLE trade_orders (
    id              BIGINT        NOT NULL AUTO_INCREMENT,
    account_id      BIGINT        NOT NULL,
    decision_id     BIGINT        NULL,
    client_order_id VARCHAR(64)   NOT NULL,
    broker_order_id VARCHAR(64)   NULL,
    trading_mode    VARCHAR(10)   NOT NULL,
    order_type      VARCHAR(10)   NOT NULL,
    time_in_force   VARCHAR(10)   NOT NULL,
    limit_price     DECIMAL(19,4) NULL,
    quantity        INT           NOT NULL,
    status          VARCHAR(20)   NOT NULL,
    created_at      DATETIME(6)   NOT NULL,
    submitted_at    DATETIME(6)   NULL,
    updated_at      DATETIME(6)   NOT NULL,
    version         BIGINT        NOT NULL DEFAULT 0,
    PRIMARY KEY (id),
    CONSTRAINT uk_trade_orders_client_id UNIQUE (client_order_id),
    CONSTRAINT fk_trade_orders_account FOREIGN KEY (account_id) REFERENCES accounts (id),
    CONSTRAINT fk_trade_orders_decision FOREIGN KEY (decision_id) REFERENCES decisions (id),
    CONSTRAINT ck_trade_orders_quantity CHECK (quantity > 0),
    CONSTRAINT ck_trade_orders_mode CHECK (trading_mode IN ('PAPER', 'LIVE'))
);
CREATE INDEX ix_trade_orders_account_status ON trade_orders (account_id, status);

CREATE TABLE order_legs (
    id                 BIGINT      NOT NULL AUTO_INCREMENT,
    order_id           BIGINT      NOT NULL,
    leg_index          INT         NOT NULL,
    instrument_id      BIGINT      NOT NULL,
    option_contract_id BIGINT      NULL,
    side               VARCHAR(4)  NOT NULL,
    position_effect    VARCHAR(10) NOT NULL,
    ratio_quantity     INT         NOT NULL,
    PRIMARY KEY (id),
    CONSTRAINT uk_order_legs_index UNIQUE (order_id, leg_index),
    CONSTRAINT fk_order_legs_order FOREIGN KEY (order_id) REFERENCES trade_orders (id),
    CONSTRAINT fk_order_legs_instrument FOREIGN KEY (instrument_id) REFERENCES instruments (id),
    CONSTRAINT fk_order_legs_contract FOREIGN KEY (option_contract_id) REFERENCES option_contracts (id),
    CONSTRAINT ck_order_legs_ratio CHECK (ratio_quantity > 0)
);

CREATE TABLE fills (
    id             BIGINT        NOT NULL AUTO_INCREMENT,
    account_id     BIGINT        NOT NULL,
    order_id       BIGINT        NOT NULL,
    order_leg_id   BIGINT        NOT NULL,
    broker_fill_id VARCHAR(64)   NULL,
    quantity       INT           NOT NULL,
    price          DECIMAL(19,4) NOT NULL,
    fees           DECIMAL(19,4) NOT NULL,
    filled_at      DATETIME(6)   NOT NULL,
    created_at     DATETIME(6)   NOT NULL,
    PRIMARY KEY (id),
    CONSTRAINT uk_fills_broker_fill UNIQUE (broker_fill_id),
    CONSTRAINT fk_fills_account FOREIGN KEY (account_id) REFERENCES accounts (id),
    CONSTRAINT fk_fills_order FOREIGN KEY (order_id) REFERENCES trade_orders (id),
    CONSTRAINT fk_fills_order_leg FOREIGN KEY (order_leg_id) REFERENCES order_legs (id),
    CONSTRAINT ck_fills_quantity CHECK (quantity > 0),
    CONSTRAINT ck_fills_price CHECK (price >= 0),
    CONSTRAINT ck_fills_fees CHECK (fees >= 0)
);
CREATE INDEX ix_fills_account_filled ON fills (account_id, filled_at);

CREATE TABLE positions (
    id                 BIGINT        NOT NULL AUTO_INCREMENT,
    account_id         BIGINT        NOT NULL,
    instrument_id      BIGINT        NOT NULL,
    option_contract_id BIGINT        NULL,
    quantity           INT           NOT NULL,
    average_price      DECIMAL(19,6) NOT NULL,
    realized_pnl       DECIMAL(19,4) NOT NULL,
    opened_at          DATETIME(6)   NOT NULL,
    updated_at         DATETIME(6)   NOT NULL,
    version            BIGINT        NOT NULL DEFAULT 0,
    PRIMARY KEY (id),
    CONSTRAINT fk_positions_account FOREIGN KEY (account_id) REFERENCES accounts (id),
    CONSTRAINT fk_positions_instrument FOREIGN KEY (instrument_id) REFERENCES instruments (id),
    CONSTRAINT fk_positions_contract FOREIGN KEY (option_contract_id) REFERENCES option_contracts (id)
);
CREATE INDEX ix_positions_account ON positions (account_id);

CREATE TABLE cash_ledger_entries (
    id             BIGINT        NOT NULL AUTO_INCREMENT,
    account_id     BIGINT        NOT NULL,
    entry_type     VARCHAR(20)   NOT NULL,
    amount         DECIMAL(19,4) NOT NULL,
    currency       CHAR(3)       NOT NULL,
    settles_on     DATE          NOT NULL,
    reference_type VARCHAR(30)   NULL,
    reference_id   BIGINT        NULL,
    description    VARCHAR(255)  NULL,
    occurred_at    DATETIME(6)   NOT NULL,
    created_at     DATETIME(6)   NOT NULL,
    PRIMARY KEY (id),
    CONSTRAINT fk_cash_ledger_account FOREIGN KEY (account_id) REFERENCES accounts (id)
);
CREATE INDEX ix_cash_ledger_account_settles ON cash_ledger_entries (account_id, settles_on);

CREATE TABLE performance_snapshots (
    id                BIGINT        NOT NULL AUTO_INCREMENT,
    account_id        BIGINT        NOT NULL,
    period_type       VARCHAR(10)   NOT NULL,
    period_start      DATE          NOT NULL,
    period_end        DATE          NOT NULL,
    evidence_type     VARCHAR(10)   NOT NULL,
    equity            DECIMAL(19,4) NOT NULL,
    cash              DECIMAL(19,4) NOT NULL,
    realized_pnl      DECIMAL(19,4) NOT NULL,
    unrealized_pnl    DECIMAL(19,4) NOT NULL,
    fees              DECIMAL(19,4) NOT NULL,
    net_contributions DECIMAL(19,4) NOT NULL,
    computed_at       DATETIME(6)   NOT NULL,
    PRIMARY KEY (id),
    CONSTRAINT uk_performance_period UNIQUE (account_id, period_type, period_start, evidence_type),
    CONSTRAINT fk_performance_account FOREIGN KEY (account_id) REFERENCES accounts (id)
);

-- Placeholder for later phases (entity accounts, contributions, units and NAV).
-- No investor onboarding is implemented in the core backlog; nothing writes here yet.
CREATE TABLE capital_contributions (
    id              BIGINT        NOT NULL AUTO_INCREMENT,
    account_id      BIGINT        NOT NULL,
    contributor_ref VARCHAR(64)   NOT NULL,
    amount          DECIMAL(19,4) NOT NULL,
    currency        CHAR(3)       NOT NULL,
    units_issued    DECIMAL(24,8) NULL,
    nav_per_unit    DECIMAL(19,8) NULL,
    contributed_at  DATETIME(6)   NOT NULL,
    created_at      DATETIME(6)   NOT NULL,
    PRIMARY KEY (id),
    CONSTRAINT fk_capital_contributions_account FOREIGN KEY (account_id) REFERENCES accounts (id)
);
