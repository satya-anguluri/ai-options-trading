-- INT-014 Notifications: one row per event, with its delivery status. (portfolio, dedup_key) is
-- unique so an event raised twice is one notification.

CREATE TABLE notifications (
    id              BIGINT        NOT NULL AUTO_INCREMENT,
    portfolio       VARCHAR(8)    NOT NULL,
    type            VARCHAR(20)   NOT NULL,
    dedup_key       VARCHAR(120)  NOT NULL,
    title           VARCHAR(160)  NOT NULL,
    body            VARCHAR(1000) NOT NULL,
    created_at      DATETIME(6)   NOT NULL,
    status          VARCHAR(10)   NOT NULL,
    attempts        INT           NOT NULL,
    last_attempt_at DATETIME(6)   NULL,
    last_error      VARCHAR(300)  NULL,
    delivered_at    DATETIME(6)   NULL,
    PRIMARY KEY (id),
    CONSTRAINT uq_notification_dedup UNIQUE (portfolio, dedup_key),
    CONSTRAINT ck_notification_status CHECK (status IN ('PENDING', 'SENT', 'FAILED')),
    CONSTRAINT ck_notification_type CHECK (type IN ('ENTRY', 'ADDITION', 'PARTIAL_EXIT', 'EXIT',
        'CAPITAL_RECOVERED', 'THESIS_INVALIDATED', 'RISK_BREACH', 'OUTAGE'))
);
CREATE INDEX ix_notifications_status ON notifications (status, id);
