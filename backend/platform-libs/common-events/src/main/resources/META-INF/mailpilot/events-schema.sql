-- common-events tables (PostgreSQL 17). Every service that publishes or receives events copies this into its
-- own Flyway migration with its service prefix in place of ${prefix} (e.g. identity_outbox_event), because all
-- services share one database and schema (coding standards 6.1). The service refuses to start without them.

CREATE TABLE IF NOT EXISTS ${prefix}_outbox_event (
    id              uuid          NOT NULL PRIMARY KEY,      -- event id, UUID v7
    event_type      varchar(150)  NOT NULL,                  -- audience.contact.created.v1
    source          varchar(60)   NOT NULL,                  -- publishing service
    subject         varchar(200)  NOT NULL,                  -- aggregate, e.g. contact/0193…
    occurred_at     timestamptz   NOT NULL,
    correlation_id  varchar(64)   NULL,
    actor_id        uuid          NULL,
    payload         jsonb         NOT NULL,
    status          varchar(12)   NOT NULL CHECK (status IN ('PENDING', 'PROCESSING', 'DELIVERED', 'DEAD')),
    attempts        integer       NOT NULL DEFAULT 0,
    next_attempt_at timestamptz   NOT NULL,
    locked_until    timestamptz   NULL,                      -- PROCESSING lease, an expired lease means a crashed worker
    last_error      varchar(1000) NULL,
    delivered_at    timestamptz   NULL
);
CREATE INDEX IF NOT EXISTS ix_${prefix}_outbox_due ON ${prefix}_outbox_event (status, next_attempt_at);
CREATE INDEX IF NOT EXISTS ix_${prefix}_outbox_type ON ${prefix}_outbox_event (event_type, occurred_at);

-- One row per (handler, event) that completed: makes every handler idempotent.
CREATE TABLE IF NOT EXISTS ${prefix}_processed_event (
    handler      varchar(100) NOT NULL,
    event_id     uuid         NOT NULL,
    processed_at timestamptz  NOT NULL,
    PRIMARY KEY (handler, event_id)
);
