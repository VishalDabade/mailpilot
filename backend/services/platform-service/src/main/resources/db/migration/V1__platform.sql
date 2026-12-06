-- platform database (plan 11.5), Phase 1 part: tenants, organisation, workspaces, brands (table only,
-- Phase 11), plans, subscriptions. Billing, usage and risk tables arrive with their slices.

CREATE TABLE tenant (
    id            BINARY(16)   NOT NULL COMMENT 'created by identity-service at sign-up',
    code          VARCHAR(64)  NOT NULL,
    name          VARCHAR(200) NOT NULL,
    status        VARCHAR(32)  NOT NULL,
    region        VARCHAR(16)  NOT NULL DEFAULT 'in',
    risk_level    VARCHAR(16)  NOT NULL DEFAULT 'NORMAL',
    probation     BOOLEAN      NOT NULL DEFAULT TRUE,
    trial_ends_at DATETIME(6)  NULL,
    closed_at     DATETIME(6)  NULL,
    created_at    DATETIME(6)  NOT NULL,
    created_by    BINARY(16)   NULL,
    updated_at    DATETIME(6)  NULL,
    updated_by    BINARY(16)   NULL,
    version       BIGINT       NOT NULL DEFAULT 0,
    PRIMARY KEY (id),
    UNIQUE KEY ux_tenant_code (code),
    KEY ix_tenant_status (status)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci;

CREATE TABLE organization_profile (
    tenant_id     BINARY(16)   NOT NULL,
    legal_name    VARCHAR(200) NULL,
    display_name  VARCHAR(200) NOT NULL,
    industry      VARCHAR(100) NULL,
    website       VARCHAR(300) NULL,
    address       JSON         NULL,
    tax_id        VARCHAR(32)  NULL,
    logo_asset_id BINARY(16)   NULL,
    created_at    DATETIME(6)  NOT NULL,
    created_by    BINARY(16)   NULL,
    updated_at    DATETIME(6)  NULL,
    updated_by    BINARY(16)   NULL,
    version       BIGINT       NOT NULL DEFAULT 0,
    PRIMARY KEY (tenant_id),
    CONSTRAINT fk_organization_profile_tenant FOREIGN KEY (tenant_id) REFERENCES tenant (id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci;

CREATE TABLE workspace (
    id          BINARY(16)   NOT NULL,
    tenant_id   BINARY(16)   NOT NULL,
    name        VARCHAR(100) NOT NULL,
    slug        VARCHAR(64)  NOT NULL,
    is_default  BOOLEAN      NOT NULL DEFAULT FALSE,
    time_zone   VARCHAR(64)  NOT NULL,
    locale      VARCHAR(16)  NOT NULL,
    settings    JSON         NULL,
    deleted_at  DATETIME(6)  NULL,
    created_at  DATETIME(6)  NOT NULL,
    created_by  BINARY(16)   NULL,
    updated_at  DATETIME(6)  NULL,
    updated_by  BINARY(16)   NULL,
    version     BIGINT       NOT NULL DEFAULT 0,
    active_slug VARCHAR(64)  AS (CASE WHEN deleted_at IS NULL THEN slug END) STORED,
    default_key TINYINT      AS (CASE WHEN is_default AND deleted_at IS NULL THEN 1 END) STORED,
    PRIMARY KEY (id),
    UNIQUE KEY ux_workspace_slug (tenant_id, active_slug),
    UNIQUE KEY ux_workspace_default (tenant_id, default_key),
    CONSTRAINT fk_workspace_tenant FOREIGN KEY (tenant_id) REFERENCES tenant (id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci;

-- Module 2.6 (Phase 11); created now so brand_id columns can reference it.
CREATE TABLE brand (
    id                        BINARY(16)   NOT NULL,
    tenant_id                 BINARY(16)   NOT NULL,
    name                      VARCHAR(100) NOT NULL,
    logo_asset_id             BINARY(16)   NULL,
    colors                    JSON         NULL,
    default_sender_profile_id BINARY(16)   NULL,
    created_at                DATETIME(6)  NOT NULL,
    created_by                BINARY(16)   NULL,
    updated_at                DATETIME(6)  NULL,
    updated_by                BINARY(16)   NULL,
    version                   BIGINT       NOT NULL DEFAULT 0,
    PRIMARY KEY (id),
    KEY ix_brand_tenant (tenant_id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci;

CREATE TABLE plan (
    id                 BINARY(16)    NOT NULL,
    code               VARCHAR(64)   NOT NULL,
    name               VARCHAR(100)  NOT NULL,
    tier               VARCHAR(16)   NOT NULL,
    status             VARCHAR(16)   NOT NULL,
    billing_interval   VARCHAR(16)   NULL,
    price              DECIMAL(12,2) NOT NULL DEFAULT 0,
    currency           CHAR(3)       NOT NULL DEFAULT 'INR',
    trial_length_value INT           NULL COMMENT 'days',
    public             BOOLEAN       NOT NULL DEFAULT TRUE,
    created_at         DATETIME(6)   NOT NULL,
    created_by         BINARY(16)    NULL,
    updated_at         DATETIME(6)   NULL,
    updated_by         BINARY(16)    NULL,
    version            BIGINT        NOT NULL DEFAULT 0,
    PRIMARY KEY (id),
    UNIQUE KEY ux_plan_code (code)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci;

CREATE TABLE plan_limit (
    plan_id     BINARY(16)  NOT NULL,
    metric      VARCHAR(32) NOT NULL,
    limit_value BIGINT      NOT NULL,
    enforcement VARCHAR(8)  NOT NULL,
    PRIMARY KEY (plan_id, metric),
    CONSTRAINT fk_plan_limit_plan FOREIGN KEY (plan_id) REFERENCES plan (id) ON DELETE CASCADE
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci;

CREATE TABLE plan_feature (
    plan_id      BINARY(16)  NOT NULL,
    feature_code VARCHAR(64) NOT NULL,
    enabled      BOOLEAN     NOT NULL,
    PRIMARY KEY (plan_id, feature_code),
    CONSTRAINT fk_plan_feature_plan FOREIGN KEY (plan_id) REFERENCES plan (id) ON DELETE CASCADE
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci;

CREATE TABLE subscription (
    id                       BINARY(16)  NOT NULL,
    tenant_id                BINARY(16)  NOT NULL,
    plan_id                  BINARY(16)  NOT NULL,
    status                   VARCHAR(16) NOT NULL,
    current_period_start     DATETIME(6) NOT NULL,
    current_period_end       DATETIME(6) NOT NULL,
    cancel_at_period_end     BOOLEAN     NOT NULL DEFAULT FALSE,
    auto_renew               BOOLEAN     NOT NULL DEFAULT FALSE,
    gateway                  VARCHAR(32) NULL,
    gateway_subscription_ref VARCHAR(100) NULL,
    created_at               DATETIME(6) NOT NULL,
    created_by               BINARY(16)  NULL,
    updated_at               DATETIME(6) NULL,
    updated_by               BINARY(16)  NULL,
    version                  BIGINT      NOT NULL DEFAULT 0,
    open_key TINYINT AS (CASE WHEN status IN ('TRIALING', 'ACTIVE', 'PAST_DUE', 'GRACE') THEN 1 END) STORED,
    PRIMARY KEY (id),
    UNIQUE KEY ux_subscription_open (tenant_id, open_key),
    CONSTRAINT fk_subscription_tenant FOREIGN KEY (tenant_id) REFERENCES tenant (id),
    CONSTRAINT fk_subscription_plan FOREIGN KEY (plan_id) REFERENCES plan (id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci;

CREATE TABLE subscription_history (
    id              BINARY(16)  NOT NULL,
    tenant_id       BINARY(16)  NOT NULL,
    subscription_id BINARY(16)  NOT NULL,
    event           VARCHAR(32) NOT NULL,
    from_plan_id    BINARY(16)  NULL,
    to_plan_id      BINARY(16)  NULL,
    occurred_at     DATETIME(6) NOT NULL,
    actor           BINARY(16)  NULL,
    PRIMARY KEY (id),
    KEY ix_subscription_history (tenant_id, subscription_id, occurred_at)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci;
