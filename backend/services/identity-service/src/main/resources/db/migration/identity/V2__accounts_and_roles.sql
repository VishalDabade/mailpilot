-- F-02: people who can sign in, roles and what each role may do (project_plan.md 9.3).
-- One organization: no tenant columns. Email is the login name.

CREATE TABLE user_account (
    id                   uuid         NOT NULL PRIMARY KEY,
    email                varchar(254) NOT NULL,             -- stored in lower case
    name                 varchar(200) NOT NULL,
    password_hash        varchar(100),                      -- null until the invitation is accepted
    status               varchar(12)  NOT NULL,
    must_change_password boolean      NOT NULL DEFAULT false,
    password_changed_at  timestamptz,
    failed_attempts      integer      NOT NULL DEFAULT 0,
    locked_until         timestamptz,
    last_login_at        timestamptz,
    created_at           timestamptz  NOT NULL,
    created_by           uuid         NOT NULL,
    updated_at           timestamptz  NOT NULL,
    updated_by           uuid         NOT NULL,
    version              bigint       NOT NULL,
    deleted_at           timestamptz,                       -- cancelled invitations
    CONSTRAINT ck_user_account_status CHECK (status IN ('INVITED', 'ACTIVE', 'DISABLED'))
);

-- One account per address; a cancelled invitation frees the address again
CREATE UNIQUE INDEX ux_user_account_email ON user_account (lower(email)) WHERE deleted_at IS NULL;

CREATE TABLE role (
    id          uuid         NOT NULL PRIMARY KEY,
    code        varchar(60)  NOT NULL,
    name        varchar(120) NOT NULL,
    description varchar(500),
    system_role boolean      NOT NULL DEFAULT false,         -- default roles follow the code's templates
    created_at  timestamptz  NOT NULL,
    created_by  uuid         NOT NULL,
    updated_at  timestamptz  NOT NULL,
    updated_by  uuid         NOT NULL,
    version     bigint       NOT NULL,
    deleted_at  timestamptz,
    CONSTRAINT ux_role_code UNIQUE (code)
);

CREATE TABLE role_permission (
    role_id    uuid         NOT NULL REFERENCES role (id) ON DELETE CASCADE,
    permission varchar(100) NOT NULL,                       -- module.submodule.action
    scope      varchar(10)  NOT NULL DEFAULT 'ALL',
    PRIMARY KEY (role_id, permission),
    CONSTRAINT ck_role_permission_scope CHECK (scope IN ('ALL', 'OWN'))
);

CREATE TABLE user_role (
    user_id uuid NOT NULL REFERENCES user_account (id) ON DELETE CASCADE,
    role_id uuid NOT NULL REFERENCES role (id),
    PRIMARY KEY (user_id, role_id)
);

CREATE INDEX ix_user_role_role ON user_role (role_id);
