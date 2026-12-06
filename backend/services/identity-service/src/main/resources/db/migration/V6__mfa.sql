-- Two-step sign-in with an authenticator app (module 3.1 MFA, plan 9.1).

CREATE TABLE mfa_credential (
    id               BINARY(16)   NOT NULL,
    user_id          BINARY(16)   NOT NULL,
    type             VARCHAR(16)  NOT NULL COMMENT 'TOTP; WEBAUTHN later',
    secret_encrypted VARCHAR(512) NOT NULL COMMENT 'common-crypto envelope, context mfa:<user id>',
    confirmed_at     DATETIME(6)  NULL COMMENT 'null while setup is not finished',
    last_used_step   BIGINT       NULL COMMENT 'last accepted 30-second step: a code works once',
    last_used_at     DATETIME(6)  NULL,
    created_at       DATETIME(6)  NOT NULL,
    PRIMARY KEY (id),
    UNIQUE KEY ux_mfa_credential_user_type (user_id, type),
    CONSTRAINT fk_mfa_credential_user FOREIGN KEY (user_id) REFERENCES user_account (id)
);

CREATE TABLE mfa_recovery_code (
    id         BINARY(16)  NOT NULL,
    user_id    BINARY(16)  NOT NULL,
    code_hash  CHAR(64)    NOT NULL COMMENT 'SHA-256 of the normalised code',
    used_at    DATETIME(6) NULL,
    created_at DATETIME(6) NOT NULL,
    PRIMARY KEY (id),
    KEY ix_mfa_recovery_code_user (user_id),
    CONSTRAINT fk_mfa_recovery_code_user FOREIGN KEY (user_id) REFERENCES user_account (id)
);

-- Company security rules (modules 3.3, 36.1). Only the MFA rule for now.
CREATE TABLE security_policy (
    tenant_id    BINARY(16)  NOT NULL,
    mfa_required BOOLEAN     NOT NULL DEFAULT FALSE,
    updated_at   DATETIME(6) NOT NULL,
    updated_by   BINARY(16)  NULL,
    PRIMARY KEY (tenant_id)
);
