-- F-05: the audit log. Who changed what, and when, in every service. Filled from the services'
-- audit.entity.changed.v1 events; rows are only ever added, and removed after the retention period.

CREATE TABLE audit_entry (
    id           uuid         PRIMARY KEY,               -- the audit event's id: a repeated delivery is stored once
    occurred_at  timestamptz  NOT NULL,                  -- when the change was made
    received_at  timestamptz  NOT NULL,
    source       varchar(60)  NOT NULL,                  -- the service that made the change, e.g. identity-service
    action       varchar(20)  NOT NULL
        CHECK (action IN ('CREATE', 'UPDATE', 'SOFT_DELETE', 'RESTORE', 'DELETE', 'REVEAL', 'EXPORT', 'VIEW')),
    entity_type  varchar(100) NOT NULL,                  -- e.g. UserAccount, Role, CompanySettings
    entity_id    varchar(100) NOT NULL,
    actor_id     uuid,                                   -- 00000000-0000-0000-0000-000000000001: the system
    actor_name   varchar(200),                           -- as it was then; kept when the person is renamed
    trace_id     varchar(100),
    changes      jsonb        NOT NULL DEFAULT '[]'      -- [{field, before, after}] in the entity's field order
);

CREATE INDEX ix_audit_entry_time ON audit_entry (occurred_at DESC, id DESC);
CREATE INDEX ix_audit_entry_record ON audit_entry (entity_type, entity_id, occurred_at DESC);
CREATE INDEX ix_audit_entry_actor ON audit_entry (actor_id, occurred_at DESC);

-- An audit trail nobody can rewrite: updates are refused, and only entries older than a year can be
-- removed (the retention job removes them after mailpilot.platform.audit.retention, 730 days by default).
CREATE FUNCTION audit_entry_protect() RETURNS trigger
    LANGUAGE plpgsql AS
$$
BEGIN
    IF TG_OP = 'UPDATE' THEN
        RAISE EXCEPTION 'audit_entry rows cannot be changed';
    END IF;
    IF OLD.occurred_at > now() - interval '365 days' THEN
        RAISE EXCEPTION 'audit_entry rows younger than a year cannot be removed';
    END IF;
    RETURN OLD;
END
$$;

CREATE TRIGGER audit_entry_protect
    BEFORE UPDATE OR DELETE ON audit_entry
    FOR EACH ROW EXECUTE FUNCTION audit_entry_protect();
