-- Platform console (modules 1.2, 1.3, 1.5).

ALTER TABLE tenant
    ADD COLUMN status_reason     VARCHAR(500) NULL COMMENT 'why an operator suspended or closed it',
    ADD COLUMN status_changed_at DATETIME(6)  NULL;

ALTER TABLE plan
    ADD COLUMN description VARCHAR(500) NULL;

-- One row: platform-wide settings an operator edits in the console.
CREATE TABLE platform_setting (
    id                TINYINT      NOT NULL DEFAULT 1,
    platform_name     VARCHAR(100) NOT NULL,
    support_email     VARCHAR(254) NULL,
    default_currency  CHAR(3)      NOT NULL,
    default_time_zone VARCHAR(64)  NOT NULL,
    default_locale    VARCHAR(16)  NOT NULL,
    updated_at        DATETIME(6)  NULL,
    updated_by        BINARY(16)   NULL,
    version           BIGINT       NOT NULL DEFAULT 0,
    PRIMARY KEY (id),
    CONSTRAINT ck_platform_setting_single CHECK (id = 1)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci;

INSERT INTO platform_setting (id, platform_name, default_currency, default_time_zone, default_locale)
VALUES (1, 'MailPilot', 'INR', 'Asia/Kolkata', 'en');
