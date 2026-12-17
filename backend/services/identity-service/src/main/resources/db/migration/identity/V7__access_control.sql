-- F-03: access control (project_plan.md 9.3). The permission catalog with an on/off status, single-user
-- exceptions, the access log and the history of every change to roles and permissions.

-- Filled and kept in step with the code catalog (PermissionCatalog) at every start; only status is edited here.
CREATE TABLE permission (
    code        varchar(100) NOT NULL PRIMARY KEY,           -- module.submodule.action
    module      varchar(40)  NOT NULL,
    submodule   varchar(40)  NOT NULL,
    action      varchar(40)  NOT NULL,
    name        varchar(120) NOT NULL,
    description varchar(300) NOT NULL,
    own_scope   boolean      NOT NULL DEFAULT false,         -- may be granted for the user's own records only
    status      varchar(10)  NOT NULL DEFAULT 'ACTIVE',
    sort_order  integer      NOT NULL,
    updated_at  timestamptz,                                -- last status change
    updated_by  uuid,
    CONSTRAINT ck_permission_status CHECK (status IN ('ACTIVE', 'INACTIVE'))
);

-- A single user's exception to their roles: GRANT adds a permission (or sets its scope), DENY takes it away.
CREATE TABLE user_permission (
    user_id    uuid         NOT NULL REFERENCES user_account (id) ON DELETE CASCADE,
    permission varchar(100) NOT NULL,
    effect     varchar(5)   NOT NULL,
    scope      varchar(10)  NOT NULL DEFAULT 'ALL',
    granted_by uuid         NOT NULL,
    granted_at timestamptz  NOT NULL,
    PRIMARY KEY (user_id, permission),
    CONSTRAINT ck_user_permission_effect CHECK (effect IN ('GRANT', 'DENY')),
    CONSTRAINT ck_user_permission_scope CHECK (scope IN ('ALL', 'OWN'))
);

-- Every refused API request (401 and 403). Kept 180 days.
CREATE TABLE access_event (
    id          uuid         NOT NULL PRIMARY KEY,
    user_id     uuid,                                       -- null for 401
    occurred_at timestamptz  NOT NULL,
    method      varchar(10)  NOT NULL,
    path        varchar(500) NOT NULL,
    permission  varchar(300),                               -- the permission(s) required; null for 401
    outcome     varchar(20)  NOT NULL,
    ip          varchar(45),
    CONSTRAINT ck_access_event_outcome CHECK (outcome IN ('DENIED', 'UNAUTHENTICATED'))
);

CREATE INDEX ix_access_event_time ON access_event (occurred_at DESC);
CREATE INDEX ix_access_event_user ON access_event (user_id, occurred_at DESC);

-- Who changed which access, and when. Names are copied so the history still reads after a role is deleted.
CREATE TABLE permission_change (
    id          uuid         NOT NULL PRIMARY KEY,
    actor_id    uuid         NOT NULL,
    occurred_at timestamptz  NOT NULL,
    target_type varchar(12)  NOT NULL,
    target_id   varchar(100) NOT NULL,                      -- role or user id, or the permission code
    target_name varchar(254) NOT NULL,
    permission  varchar(100),
    change      varchar(20)  NOT NULL,
    detail      varchar(300),
    CONSTRAINT ck_permission_change_target CHECK (target_type IN ('ROLE', 'USER', 'PERMISSION'))
);

CREATE INDEX ix_permission_change_time ON permission_change (occurred_at DESC);
CREATE INDEX ix_permission_change_target ON permission_change (target_type, target_id, occurred_at DESC);

-- Custom roles can be deleted (soft): their code and name become free again.
ALTER TABLE role DROP CONSTRAINT ux_role_code;
CREATE UNIQUE INDEX ux_role_code ON role (code) WHERE deleted_at IS NULL;
CREATE UNIQUE INDEX ux_role_name ON role (lower(name)) WHERE deleted_at IS NULL;
