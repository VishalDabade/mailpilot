-- identity database (plan 11.4). MySQL has no partial or NULLS NOT DISTINCT unique indexes, so
-- uniqueness over nullable columns uses STORED generated key columns.

CREATE TABLE user_account (
    id                BINARY(16)   NOT NULL,
    tenant_id         BINARY(16)   NULL COMMENT 'null for PLATFORM users',
    user_type         VARCHAR(16)  NOT NULL,
    email             VARCHAR(320) NOT NULL,
    email_normalized  VARCHAR(320) NOT NULL,
    name              VARCHAR(200) NOT NULL,
    password_hash     VARCHAR(200) NULL,
    status            VARCHAR(32)  NOT NULL,
    email_verified_at DATETIME(6)  NULL,
    mfa_required      BOOLEAN      NOT NULL DEFAULT FALSE,
    failed_attempts   INT          NOT NULL DEFAULT 0,
    locked_until      DATETIME(6)  NULL,
    last_login_at     DATETIME(6)  NULL,
    locale            VARCHAR(16)  NOT NULL DEFAULT 'en',
    time_zone         VARCHAR(64)  NOT NULL DEFAULT 'UTC',
    avatar_asset_id   BINARY(16)   NULL,
    created_at        DATETIME(6)  NOT NULL,
    created_by        BINARY(16)   NULL,
    updated_at        DATETIME(6)  NULL,
    updated_by        BINARY(16)   NULL,
    version           BIGINT       NOT NULL DEFAULT 0,
    deleted_at        DATETIME(6)  NULL,
    active_email      VARCHAR(320) AS (CASE WHEN deleted_at IS NULL THEN email_normalized END) STORED,
    PRIMARY KEY (id),
    UNIQUE KEY ux_user_account_active_email (active_email),
    KEY ix_user_account_tenant (tenant_id, status)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci;

CREATE TABLE role (
    id            BINARY(16)   NOT NULL,
    tenant_id     BINARY(16)   NULL COMMENT 'null = system role template',
    code          VARCHAR(64)  NOT NULL,
    name          VARCHAR(100) NOT NULL,
    description   VARCHAR(500) NULL,
    system_role   BOOLEAN      NOT NULL DEFAULT FALSE,
    template_code VARCHAR(64)  NULL,
    created_at    DATETIME(6)  NOT NULL,
    created_by    BINARY(16)   NULL,
    updated_at    DATETIME(6)  NULL,
    updated_by    BINARY(16)   NULL,
    version       BIGINT       NOT NULL DEFAULT 0,
    tenant_key    BINARY(16)   AS (COALESCE(tenant_id, 0x00000000000000000000000000000000)) STORED,
    PRIMARY KEY (id),
    UNIQUE KEY ux_role_tenant_code (tenant_key, code)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci;

CREATE TABLE role_permission (
    role_id    BINARY(16)   NOT NULL,
    permission VARCHAR(100) NOT NULL,
    scope      VARCHAR(16)  NOT NULL,
    PRIMARY KEY (role_id, permission),
    CONSTRAINT fk_role_permission_role FOREIGN KEY (role_id) REFERENCES role (id) ON DELETE CASCADE
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci;

CREATE TABLE role_assignment (
    id           BINARY(16)  NOT NULL,
    tenant_id    BINARY(16)  NULL COMMENT 'null for platform role assignments',
    user_id      BINARY(16)  NOT NULL,
    role_id      BINARY(16)  NOT NULL,
    workspace_id BINARY(16)  NULL COMMENT 'null = tenant-wide',
    brand_id     BINARY(16)  NULL,
    expires_at   DATETIME(6) NULL,
    granted_by   BINARY(16)  NULL,
    created_at   DATETIME(6) NOT NULL,
    created_by   BINARY(16)  NULL,
    updated_at   DATETIME(6) NULL,
    updated_by   BINARY(16)  NULL,
    version      BIGINT      NOT NULL DEFAULT 0,
    workspace_key BINARY(16) AS (COALESCE(workspace_id, 0x00000000000000000000000000000000)) STORED,
    brand_key     BINARY(16) AS (COALESCE(brand_id, 0x00000000000000000000000000000000)) STORED,
    PRIMARY KEY (id),
    UNIQUE KEY ux_role_assignment (user_id, role_id, workspace_key, brand_key),
    KEY ix_role_assignment_tenant_user (tenant_id, user_id),
    KEY ix_role_assignment_expires (expires_at),
    CONSTRAINT fk_role_assignment_user FOREIGN KEY (user_id) REFERENCES user_account (id),
    CONSTRAINT fk_role_assignment_role FOREIGN KEY (role_id) REFERENCES role (id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci;

-- Copies of platform data, kept current from platform events (tenant status, workspaces).
CREATE TABLE tenant_state (
    tenant_id  BINARY(16)  NOT NULL,
    code       VARCHAR(64) NOT NULL,
    status     VARCHAR(32) NOT NULL,
    updated_at DATETIME(6) NOT NULL,
    PRIMARY KEY (tenant_id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci;

CREATE TABLE workspace_ref (
    workspace_id BINARY(16)  NOT NULL,
    tenant_id    BINARY(16)  NOT NULL,
    status       VARCHAR(16) NOT NULL,
    updated_at   DATETIME(6) NOT NULL,
    PRIMARY KEY (workspace_id),
    KEY ix_workspace_ref_tenant (tenant_id, status)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci;

-- Sign-in history (module 3.2). Partitioning by occurred_at is added with the retention job.
CREATE TABLE sign_in_event (
    id          BINARY(16)   NOT NULL,
    user_id     BINARY(16)   NULL COMMENT 'null when the email is unknown',
    tenant_id   BINARY(16)   NULL,
    email_hash  CHAR(64)     NOT NULL,
    outcome     VARCHAR(32)  NOT NULL,
    ip          VARCHAR(45)  NULL,
    user_agent  VARCHAR(300) NULL,
    occurred_at DATETIME(6)  NOT NULL,
    PRIMARY KEY (id),
    KEY ix_sign_in_event_user (user_id, occurred_at),
    KEY ix_sign_in_event_tenant (tenant_id, occurred_at)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci;
