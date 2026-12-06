-- Module 5.6 / 2.5: usage against plan limits.
-- Stock metrics (users, workspaces, contacts, storage...) keep one row with cycle 'STOCK', set by the
-- service that owns the data. Per-cycle metrics (emails, API calls) keep one row per billing period,
-- keyed by the period start date, and grow when reservations are confirmed.
CREATE TABLE usage_counter (
    tenant_id  BINARY(16)  NOT NULL,
    metric     VARCHAR(32) NOT NULL,
    cycle      VARCHAR(10) NOT NULL COMMENT 'STOCK or the period start date yyyy-mm-dd',
    used       BIGINT      NOT NULL DEFAULT 0,
    updated_at DATETIME(6) NOT NULL,
    PRIMARY KEY (tenant_id, metric, cycle)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci;

-- Reserve before bulk work, confirm what was used, release the rest. The reference makes calls
-- idempotent (a retried reserve returns the same reservation).
CREATE TABLE usage_reservation (
    id              BINARY(16)   NOT NULL,
    tenant_id       BINARY(16)   NOT NULL,
    metric          VARCHAR(32)  NOT NULL,
    cycle           VARCHAR(10)  NOT NULL,
    amount          BIGINT       NOT NULL,
    confirmed       BIGINT       NULL,
    status          VARCHAR(16)  NOT NULL COMMENT 'RESERVED, CONFIRMED, RELEASED',
    reference       VARCHAR(100) NOT NULL,
    expires_at      DATETIME(6)  NOT NULL,
    created_at      DATETIME(6)  NOT NULL,
    settled_at      DATETIME(6)  NULL,
    PRIMARY KEY (id),
    UNIQUE KEY ux_usage_reservation_reference (tenant_id, reference),
    KEY ix_usage_reservation_open (tenant_id, metric, cycle, status, expires_at)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci;
