-- Phase 0 sample table. Follows plan 11.1 conventions: BINARY(16) UUID v7 ids, tenant_id first in
-- indexes, DATETIME(6) UTC audit columns, optimistic-locking version.
CREATE TABLE greeting (
    id         BINARY(16)   NOT NULL,
    tenant_id  BINARY(16)   NOT NULL,
    message    VARCHAR(200) NOT NULL,
    created_at DATETIME(6)  NOT NULL,
    created_by BINARY(16)   NULL,
    updated_at DATETIME(6)  NULL,
    updated_by BINARY(16)   NULL,
    version    BIGINT       NOT NULL DEFAULT 0,
    PRIMARY KEY (id),
    KEY ix_greeting_tenant_created (tenant_id, created_at)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci;
