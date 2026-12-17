-- One-time links: only the SHA-256 of the token is stored; the token exists only in the email.

CREATE TABLE user_invitation (
    id          uuid        NOT NULL PRIMARY KEY,
    user_id     uuid        NOT NULL REFERENCES user_account (id) ON DELETE CASCADE,
    token_hash  char(64)    NOT NULL,
    expires_at  timestamptz NOT NULL,
    accepted_at timestamptz,
    revoked_at  timestamptz,
    created_at  timestamptz NOT NULL,
    created_by  uuid        NOT NULL,
    updated_at  timestamptz NOT NULL,
    updated_by  uuid        NOT NULL,
    version     bigint      NOT NULL,
    deleted_at  timestamptz,
    CONSTRAINT ux_user_invitation_token UNIQUE (token_hash)
);

CREATE INDEX ix_user_invitation_user ON user_invitation (user_id);

CREATE TABLE password_reset (
    id         uuid        NOT NULL PRIMARY KEY,
    user_id    uuid        NOT NULL REFERENCES user_account (id) ON DELETE CASCADE,
    token_hash char(64)    NOT NULL,
    expires_at timestamptz NOT NULL,
    used_at    timestamptz,
    revoked_at timestamptz,
    created_at timestamptz NOT NULL,
    created_by uuid        NOT NULL,
    updated_at timestamptz NOT NULL,
    updated_by uuid        NOT NULL,
    version    bigint      NOT NULL,
    deleted_at timestamptz,
    CONSTRAINT ux_password_reset_token UNIQUE (token_hash)
);

CREATE INDEX ix_password_reset_user ON password_reset (user_id, created_at);
