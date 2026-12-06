-- Platform emails (module 28.2): verification, invitations, password reset, alerts. Written by event
-- handlers, sent by PlatformEmailSender with retries. Separate from tenant campaign sending.
CREATE TABLE platform_email (
    id              BINARY(16)   NOT NULL,
    tenant_id       BINARY(16)   NULL COMMENT 'null for emails before a company exists',
    template        VARCHAR(64)  NOT NULL,
    recipient       VARCHAR(254) NOT NULL,
    subject         VARCHAR(200) NOT NULL,
    body_text       MEDIUMTEXT   NOT NULL,
    body_html       MEDIUMTEXT   NOT NULL,
    status          VARCHAR(16)  NOT NULL COMMENT 'PENDING, SENT, FAILED',
    attempts        INT          NOT NULL DEFAULT 0,
    next_attempt_at DATETIME(6)  NOT NULL,
    last_error      VARCHAR(500) NULL,
    sent_at         DATETIME(6)  NULL,
    source_event_id BINARY(16)   NULL,
    created_at      DATETIME(6)  NOT NULL,
    PRIMARY KEY (id),
    KEY ix_platform_email_due (status, next_attempt_at)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci;
