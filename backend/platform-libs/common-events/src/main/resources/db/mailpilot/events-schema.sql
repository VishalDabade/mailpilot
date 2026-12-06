-- Canonical DDL for common-events (plan 11.2). Copy into a Flyway migration of every service that
-- publishes or consumes domain events; OutboxSchemaCheck fails startup if the tables are missing.

-- Transactional outbox: written in the same transaction as the business change, sent by OutboxRelay.
CREATE TABLE outbox_event (
    id              BINARY(16)   NOT NULL COMMENT 'event id (UUID v7)',
    event_type      VARCHAR(100) NOT NULL,
    event_version   INT          NOT NULL,
    aggregate_type  VARCHAR(100) NOT NULL,
    aggregate_id    BINARY(16)   NULL,
    tenant_id       BINARY(16)   NULL COMMENT 'null only for platform events',
    workspace_id    BINARY(16)   NULL,
    actor_id        BINARY(16)   NULL,
    trace_id        VARCHAR(64)  NULL,
    payload         JSON         NOT NULL,
    occurred_at     DATETIME(6)  NOT NULL,
    published_at    DATETIME(6)  NULL,
    attempts        INT          NOT NULL DEFAULT 0,
    next_attempt_at DATETIME(6)  NOT NULL,
    last_error      VARCHAR(500) NULL,
    PRIMARY KEY (id),
    KEY ix_outbox_event_pending (published_at, next_attempt_at)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci;

-- Consumer dedupe: one row per (consumer, event) committed together with the handler's changes.
CREATE TABLE processed_event (
    consumer     VARCHAR(100) NOT NULL,
    event_id     BINARY(16)   NOT NULL,
    processed_at DATETIME(6)  NOT NULL,
    PRIMARY KEY (consumer, event_id),
    KEY ix_processed_event_at (processed_at)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci;
