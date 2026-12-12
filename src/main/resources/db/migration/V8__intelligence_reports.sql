-- INT-005: point-in-time intelligence reports with the exact evidence each one used.

CREATE TABLE intelligence_reports (
    id               BIGINT      NOT NULL AUTO_INCREMENT,
    phase            VARCHAR(12) NOT NULL,
    trading_date     DATE        NOT NULL,
    generated_at     DATETIME(6) NOT NULL,
    policy_version   VARCHAR(40) NOT NULL,
    research_model   VARCHAR(80) NOT NULL,
    snapshot_sha256  VARCHAR(64) NOT NULL,
    executable_count INT         NOT NULL,
    snapshot_json    LONGTEXT    NOT NULL,
    report_json      LONGTEXT    NOT NULL,
    PRIMARY KEY (id),
    CONSTRAINT ck_intelligence_reports_phase CHECK (phase IN ('PRE_MARKET', 'INTRADAY', 'POST_MARKET'))
);
CREATE INDEX ix_intelligence_reports_day ON intelligence_reports (trading_date, phase, id);
