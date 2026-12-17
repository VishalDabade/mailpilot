-- Outbox and inbox of audience-service (common-events, events-schema.sql with prefix "audience").

CREATE TABLE audience_outbox_event (
    id              uuid          NOT NULL PRIMARY KEY,
    event_type      varchar(150)  NOT NULL,
    source          varchar(60)   NOT NULL,
    subject         varchar(200)  NOT NULL,
    occurred_at     timestamptz   NOT NULL,
    correlation_id  varchar(64)   NULL,
    actor_id        uuid          NULL,
    payload         jsonb         NOT NULL,
    status          varchar(12)   NOT NULL CHECK (status IN ('PENDING', 'PROCESSING', 'DELIVERED', 'DEAD')),
    attempts        integer       NOT NULL DEFAULT 0,
    next_attempt_at timestamptz   NOT NULL,
    locked_until    timestamptz   NULL,
    last_error      varchar(1000) NULL,
    delivered_at    timestamptz   NULL
);
CREATE INDEX ix_audience_outbox_due ON audience_outbox_event (status, next_attempt_at);
CREATE INDEX ix_audience_outbox_type ON audience_outbox_event (event_type, occurred_at);

CREATE TABLE audience_processed_event (
    handler      varchar(100) NOT NULL,
    event_id     uuid         NOT NULL,
    processed_at timestamptz  NOT NULL,
    PRIMARY KEY (handler, event_id)
);
