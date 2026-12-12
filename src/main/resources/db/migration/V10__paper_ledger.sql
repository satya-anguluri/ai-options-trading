-- INT-012 Autonomous paper trading: each paper portfolio's timestamped performance record.
-- Rows are only ever added. (portfolio, kind, ref) is unique so a fill, settlement or day's
-- operating cost is recorded once even when a job runs twice.

CREATE TABLE paper_ledger_entries (
    id           BIGINT         NOT NULL AUTO_INCREMENT,
    portfolio    VARCHAR(8)     NOT NULL,
    recorded_at  DATETIME(6)    NOT NULL,
    kind         VARCHAR(20)    NOT NULL,
    ref          VARCHAR(80)    NOT NULL,
    contract     VARCHAR(32)    NULL,
    quantity     INT            NOT NULL,
    price        DECIMAL(19, 4) NULL,
    amount       DECIMAL(19, 4) NOT NULL,
    note         VARCHAR(300)   NULL,
    PRIMARY KEY (id),
    CONSTRAINT uq_paper_ledger_entry UNIQUE (portfolio, kind, ref),
    CONSTRAINT ck_paper_ledger_kind CHECK (kind IN ('ORDER', 'ORDER_RESOLVED', 'BUY', 'SELL', 'COMMISSION',
        'SETTLEMENT', 'ADOPTED', 'OPERATING_COST', 'EQUITY', 'RISK_INFO'))
);
CREATE INDEX ix_paper_ledger_time ON paper_ledger_entries (portfolio, recorded_at);
