-- Module 36.2: append-only audit log, one row per AuditableActionPerformed event (id = event id, so a
-- redelivered event is stored once). tenant_id is null for platform-wide actions (plans, staff).
CREATE TABLE audit_event (
    id           BINARY(16)   NOT NULL COMMENT 'event id (UUID v7)',
    tenant_id    BINARY(16)   NULL,
    workspace_id BINARY(16)   NULL,
    actor_id     BINARY(16)   NULL,
    actor_type   VARCHAR(16)  NOT NULL COMMENT 'TENANT, PLATFORM, API, SERVICE or SYSTEM',
    actor_name   VARCHAR(200) NULL COMMENT 'name at the time of the action',
    action       VARCHAR(100) NOT NULL,
    category     VARCHAR(32)  NOT NULL,
    entity_type  VARCHAR(100) NULL,
    entity_id    BINARY(16)   NULL,
    changes      JSON         NOT NULL COMMENT 'masked by the publishing service',
    ip           VARCHAR(45)  NULL,
    user_agent   VARCHAR(300) NULL,
    trace_id     VARCHAR(64)  NULL,
    occurred_at  DATETIME(6)  NOT NULL,
    recorded_at  DATETIME(6)  NOT NULL,
    PRIMARY KEY (id),
    KEY ix_audit_event_tenant_time (tenant_id, occurred_at),
    KEY ix_audit_event_tenant_category (tenant_id, category, occurred_at),
    KEY ix_audit_event_tenant_actor (tenant_id, actor_id, occurred_at),
    KEY ix_audit_event_tenant_entity (tenant_id, entity_type, entity_id),
    KEY ix_audit_event_time (occurred_at)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci;

-- Records are never changed. (Deletion is left to the retention job of M-04.)
CREATE TRIGGER audit_event_no_update BEFORE UPDATE ON audit_event FOR EACH ROW
    SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'audit_event is append-only';
