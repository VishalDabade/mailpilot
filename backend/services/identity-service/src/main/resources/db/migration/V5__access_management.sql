-- User management (modules 3.1, 4.1-4.4): invitations, password reset, teams. Token tables store only
-- the SHA-256 of the token (reference pattern).

CREATE TABLE user_invitation (
    id          BINARY(16)  NOT NULL,
    tenant_id   BINARY(16)  NOT NULL,
    user_id     BINARY(16)  NOT NULL,
    token_hash  CHAR(64)    NOT NULL,
    expires_at  DATETIME(6) NOT NULL,
    accepted_at DATETIME(6) NULL,
    revoked_at  DATETIME(6) NULL,
    invited_by  BINARY(16)  NULL,
    created_at  DATETIME(6) NOT NULL,
    PRIMARY KEY (id),
    UNIQUE KEY ux_user_invitation_token (token_hash),
    KEY ix_user_invitation_user (tenant_id, user_id, created_at),
    CONSTRAINT fk_user_invitation_user FOREIGN KEY (user_id) REFERENCES user_account (id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci;

CREATE TABLE password_reset (
    id         BINARY(16)  NOT NULL,
    user_id    BINARY(16)  NOT NULL,
    token_hash CHAR(64)    NOT NULL,
    expires_at DATETIME(6) NOT NULL,
    used_at    DATETIME(6) NULL,
    revoked_at DATETIME(6) NULL,
    created_at DATETIME(6) NOT NULL,
    PRIMARY KEY (id),
    UNIQUE KEY ux_password_reset_token (token_hash),
    KEY ix_password_reset_user (user_id, created_at),
    CONSTRAINT fk_password_reset_user FOREIGN KEY (user_id) REFERENCES user_account (id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci;

CREATE TABLE team (
    id            BINARY(16)   NOT NULL,
    tenant_id     BINARY(16)   NOT NULL,
    workspace_id  BINARY(16)   NULL COMMENT 'null = company-wide team',
    name          VARCHAR(100) NOT NULL,
    description   VARCHAR(500) NULL,
    owner_user_id BINARY(16)   NULL,
    created_at    DATETIME(6)  NOT NULL,
    created_by    BINARY(16)   NULL,
    updated_at    DATETIME(6)  NULL,
    updated_by    BINARY(16)   NULL,
    version       BIGINT       NOT NULL DEFAULT 0,
    deleted_at    DATETIME(6)  NULL,
    active_name   VARCHAR(100) AS (CASE WHEN deleted_at IS NULL THEN name END) STORED,
    PRIMARY KEY (id),
    UNIQUE KEY ux_team_active_name (tenant_id, active_name)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci;

CREATE TABLE team_member (
    team_id      BINARY(16)  NOT NULL,
    tenant_id    BINARY(16)  NOT NULL,
    user_id      BINARY(16)  NOT NULL,
    role_in_team VARCHAR(16) NOT NULL COMMENT 'MEMBER, LEAD',
    added_at     DATETIME(6) NOT NULL,
    PRIMARY KEY (team_id, user_id),
    KEY ix_team_member_user (tenant_id, user_id),
    CONSTRAINT fk_team_member_team FOREIGN KEY (team_id) REFERENCES team (id) ON DELETE CASCADE,
    CONSTRAINT fk_team_member_user FOREIGN KEY (user_id) REFERENCES user_account (id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci;
