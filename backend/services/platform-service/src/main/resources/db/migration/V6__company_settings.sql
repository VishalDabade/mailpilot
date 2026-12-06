-- Module 2.3: a company's own settings: regional defaults, default sender, email footer, brand colour.
-- The sender address is used only once its domain is verified (Sender Domains, F-01). The logo comes
-- with the media library (E-01).
CREATE TABLE company_settings (
    tenant_id            BINARY(16)    NOT NULL,
    time_zone            VARCHAR(64)   NOT NULL,
    locale               VARCHAR(16)   NOT NULL,
    currency             CHAR(3)       NOT NULL,
    date_format          VARCHAR(16)   NOT NULL,
    default_sender_name  VARCHAR(100)  NULL,
    default_sender_email VARCHAR(254)  NULL,
    default_reply_to     VARCHAR(254)  NULL,
    footer_text          VARCHAR(2000) NULL,
    postal_address       VARCHAR(500)  NULL COMMENT 'required in marketing email footers (CAN-SPAM, DPDP)',
    compliance_email     VARCHAR(254)  NULL,
    brand_color          CHAR(7)       NULL,
    updated_at           DATETIME(6)   NULL,
    updated_by           BINARY(16)    NULL,
    version              BIGINT        NOT NULL DEFAULT 0,
    PRIMARY KEY (tenant_id),
    CONSTRAINT fk_company_settings_tenant FOREIGN KEY (tenant_id) REFERENCES tenant (id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci;

-- Existing companies start from their default workspace and the platform defaults.
INSERT INTO company_settings (tenant_id, time_zone, locale, currency, date_format)
SELECT t.id,
       COALESCE(w.time_zone, s.default_time_zone),
       COALESCE(w.locale, s.default_locale),
       s.default_currency,
       'DD/MM/YYYY'
FROM tenant t
JOIN platform_setting s ON s.id = 1
LEFT JOIN workspace w ON w.tenant_id = t.id AND w.is_default = TRUE AND w.deleted_at IS NULL;
