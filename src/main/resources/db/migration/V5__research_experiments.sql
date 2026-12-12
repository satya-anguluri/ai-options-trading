-- INT-003 research experiments: every backtest or research run, reproducible and auditable.

CREATE TABLE research_experiments (
    id                BIGINT        NOT NULL AUTO_INCREMENT,
    experiment_key    VARCHAR(64)   NOT NULL,
    request_reference VARCHAR(64)   NOT NULL,
    provider          VARCHAR(40)   NOT NULL,
    status            VARCHAR(12)   NOT NULL,
    strategy          VARCHAR(20)   NOT NULL,
    underlying        VARCHAR(10)   NOT NULL,
    start_date        DATE          NOT NULL,
    end_date          DATE          NOT NULL,
    request_json      TEXT          NOT NULL,
    capabilities_json TEXT          NOT NULL,
    trades            INT           NULL,
    win_rate          DECIMAL(9,6)  NULL,
    net_profit        DECIMAL(19,4) NULL,
    max_drawdown      DECIMAL(19,4) NULL,
    cagr              DECIMAL(12,6) NULL,
    sharpe            DECIMAL(12,6) NULL,
    raw_result        TEXT          NULL,
    raw_truncated     BOOLEAN       NOT NULL,
    reasons           TEXT          NOT NULL,
    created_at        DATETIME(6)   NOT NULL,
    PRIMARY KEY (id),
    CONSTRAINT uq_research_experiments_reference UNIQUE (request_reference),
    CONSTRAINT ck_research_experiments_status CHECK (status IN ('COMPLETED', 'UNSUPPORTED', 'UNAVAILABLE', 'FAILED', 'PENDING'))
);
CREATE INDEX ix_research_experiments_key ON research_experiments (experiment_key, id);
