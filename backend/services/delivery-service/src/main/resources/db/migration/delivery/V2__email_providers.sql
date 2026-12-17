-- Email providers (D-02): the SMTP servers campaigns are sent through. Amazon SES is used through its
-- SMTP interface, so both kinds keep the same settings.

CREATE TABLE email_provider (
    id                uuid         NOT NULL PRIMARY KEY,
    name              varchar(100) NOT NULL,
    kind              varchar(12)  NOT NULL CHECK (kind IN ('SMTP', 'AMAZON_SES')),
    host              varchar(255) NOT NULL,
    port              integer      NOT NULL CHECK (port BETWEEN 1 AND 65535),
    security          varchar(10)  NOT NULL CHECK (security IN ('NONE', 'STARTTLS', 'SSL')),
    -- Amazon SES only: the region its SMTP host belongs to
    region            varchar(30),
    username          varchar(320),
    -- encrypted (common-crypto EnvelopeEncryptor, context "smtp_password:<id>"); never sent to the browser
    password_enc      text,
    -- sending limits the sending engine (D-04) keeps to; null: no limit
    per_second        integer CHECK (per_second > 0),
    per_hour          integer CHECK (per_hour > 0),
    per_day           integer CHECK (per_day > 0),
    enabled           boolean      NOT NULL DEFAULT true,
    is_default        boolean      NOT NULL DEFAULT false,
    -- the last connection test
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
CREATE UNIQUE INDEX ux_email_provider_name ON email_provider (lower(name));
-- at most one default
CREATE UNIQUE INDEX ux_email_provider_default ON email_provider (is_default) WHERE is_default;

-- Test emails sent (from the builder or the providers page): who, to whom, through which provider and
-- whether it worked. Also counts each person's test emails per hour.
CREATE TABLE test_email (
    id          uuid          NOT NULL PRIMARY KEY,
    sent_by     uuid          NOT NULL,
    sent_at     timestamptz   NOT NULL,
    provider_id uuid          REFERENCES email_provider (id) ON DELETE SET NULL,
    recipients  varchar(2000) NOT NULL,
    subject     varchar(300)  NOT NULL,
    ok          boolean       NOT NULL,
    error       varchar(500)
);
CREATE INDEX ix_test_email_sender ON test_email (sent_by, sent_at DESC);
