-- identity-service: the sign-in process. Accounts, plus Spring Authorization Server's tables.

CREATE TABLE user_account (
    id               BINARY(16)   NOT NULL,
    tenant_id        BINARY(16)   NULL COMMENT 'company of the account; null for MailPilot staff',
    user_type        VARCHAR(16)  NOT NULL COMMENT 'TENANT or PLATFORM',
    email            VARCHAR(254) NOT NULL,
    email_normalized VARCHAR(254) NOT NULL,
    name             VARCHAR(200) NOT NULL,
    password_hash    VARCHAR(255) NOT NULL,
    status           VARCHAR(16)  NOT NULL COMMENT 'ACTIVE or DISABLED',
    failed_attempts  INT          NOT NULL DEFAULT 0,
    locked_until     DATETIME(6)  NULL,
    last_login_at    DATETIME(6)  NULL,
    created_at       DATETIME(6)  NOT NULL,
    updated_at       DATETIME(6)  NOT NULL,
    version          BIGINT       NOT NULL DEFAULT 0,
    PRIMARY KEY (id),
    UNIQUE KEY ux_user_account_email (email_normalized),
    KEY ix_user_account_tenant (tenant_id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci;

-- Spring Authorization Server 1.5 schema adapted to MySQL (plan 11.4, T-03): DATETIME instead of
-- TIMESTAMP (no 2038 limit), MEDIUMBLOB for serialized attributes, prefix indexes for lookups.

CREATE TABLE oauth2_registered_client (
    id                            VARCHAR(100)  NOT NULL,
    client_id                     VARCHAR(100)  NOT NULL,
    client_id_issued_at           DATETIME      NOT NULL DEFAULT CURRENT_TIMESTAMP,
    client_secret                 VARCHAR(200)  NULL,
    client_secret_expires_at      DATETIME      NULL,
    client_name                   VARCHAR(200)  NOT NULL,
    client_authentication_methods VARCHAR(1000) NOT NULL,
    authorization_grant_types     VARCHAR(1000) NOT NULL,
    redirect_uris                 VARCHAR(1000) NULL,
    post_logout_redirect_uris     VARCHAR(1000) NULL,
    scopes                        VARCHAR(1000) NOT NULL,
    client_settings               VARCHAR(2000) NOT NULL,
    token_settings                VARCHAR(2000) NOT NULL,
    PRIMARY KEY (id),
    UNIQUE KEY ux_oauth2_registered_client_client_id (client_id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci;

CREATE TABLE oauth2_authorization_consent (
    registered_client_id VARCHAR(100)  NOT NULL,
    principal_name       VARCHAR(200)  NOT NULL,
    authorities          VARCHAR(1000) NOT NULL,
    PRIMARY KEY (registered_client_id, principal_name)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci;

CREATE TABLE oauth2_authorization (
    id                            VARCHAR(100)  NOT NULL,
    registered_client_id          VARCHAR(100)  NOT NULL,
    principal_name                VARCHAR(200)  NOT NULL,
    authorization_grant_type      VARCHAR(100)  NOT NULL,
    authorized_scopes             VARCHAR(1000) NULL,
    attributes                    MEDIUMBLOB    NULL,
    state                         VARCHAR(500)  NULL,
    authorization_code_value      BLOB          NULL,
    authorization_code_issued_at  DATETIME      NULL,
    authorization_code_expires_at DATETIME      NULL,
    authorization_code_metadata   BLOB          NULL,
    access_token_value            BLOB          NULL,
    access_token_issued_at        DATETIME      NULL,
    access_token_expires_at       DATETIME      NULL,
    access_token_metadata         BLOB          NULL,
    access_token_type             VARCHAR(100)  NULL,
    access_token_scopes           VARCHAR(1000) NULL,
    oidc_id_token_value           BLOB          NULL,
    oidc_id_token_issued_at       DATETIME      NULL,
    oidc_id_token_expires_at      DATETIME      NULL,
    oidc_id_token_metadata        BLOB          NULL,
    refresh_token_value           BLOB          NULL,
    refresh_token_issued_at       DATETIME      NULL,
    refresh_token_expires_at      DATETIME      NULL,
    refresh_token_metadata        BLOB          NULL,
    user_code_value               BLOB          NULL,
    user_code_issued_at           DATETIME      NULL,
    user_code_expires_at          DATETIME      NULL,
    user_code_metadata            BLOB          NULL,
    device_code_value             BLOB          NULL,
    device_code_issued_at         DATETIME      NULL,
    device_code_expires_at        DATETIME      NULL,
    device_code_metadata          BLOB          NULL,
    PRIMARY KEY (id),
    KEY ix_oauth2_authorization_principal (principal_name),
    KEY ix_oauth2_authorization_state (state(100)),
    KEY ix_oauth2_authorization_code (authorization_code_value(64))
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci;
