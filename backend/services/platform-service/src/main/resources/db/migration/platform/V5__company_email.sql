-- Company email (Company Settings): the address and SMTP server the company's own emails to its people go
-- out through (invitations, password resets, notifications). One row; when it is off, MailPilot's own
-- mail server is used. The password is stored encrypted (common-crypto, context "company_smtp_password").
CREATE TABLE company_email (
    id                uuid         NOT NULL PRIMARY KEY,
    enabled           boolean      NOT NULL DEFAULT false,
    from_email        varchar(320),
    from_name         varchar(100),
    reply_to          varchar(320),
    host              varchar(255),
    port              integer CHECK (port BETWEEN 1 AND 65535),
    security          varchar(10)  CHECK (security IN ('NONE', 'STARTTLS', 'SSL')),
    username          varchar(320),
    password_enc      text,
    last_test_at      timestamptz,
    last_test_ok      boolean,
    last_test_message varchar(500),
    created_at        timestamptz  NOT NULL,
    created_by        uuid         NOT NULL,
    updated_at        timestamptz  NOT NULL,
    updated_by        uuid         NOT NULL,
    version           bigint       NOT NULL,
    deleted_at        timestamptz
);
