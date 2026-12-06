-- Module 5.6: identity's copy of what each company's plan allows (from platform-service
-- EntitlementsChanged). Used for the users limit and the plan/features token claims.
CREATE TABLE tenant_entitlement (
    tenant_id     BINARY(16)  NOT NULL,
    plan_code     VARCHAR(32) NOT NULL,
    status        VARCHAR(32) NOT NULL,
    period_end    DATETIME(6) NULL,
    limits_json   JSON        NOT NULL,
    features_json JSON        NOT NULL,
    updated_at    DATETIME(6) NOT NULL,
    PRIMARY KEY (tenant_id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci;
