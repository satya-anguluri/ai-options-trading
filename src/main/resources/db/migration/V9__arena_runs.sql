-- INT-007: Strategy Arena runs, keyed by engine version, dataset fingerprint and settings.

CREATE TABLE arena_runs (
    id                  BIGINT      NOT NULL AUTO_INCREMENT,
    run_key             VARCHAR(64) NOT NULL,
    engine_version      VARCHAR(20) NOT NULL,
    dataset_id          VARCHAR(80) NOT NULL,
    dataset_version     VARCHAR(40) NOT NULL,
    dataset_fingerprint VARCHAR(64) NOT NULL,
    synthetic           BOOLEAN     NOT NULL,
    created_at          DATETIME(6) NOT NULL,
    report_json         LONGTEXT    NOT NULL,
    PRIMARY KEY (id),
    CONSTRAINT uq_arena_runs_key UNIQUE (run_key)
);
