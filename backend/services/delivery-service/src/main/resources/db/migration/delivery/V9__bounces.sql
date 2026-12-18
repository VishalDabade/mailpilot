-- T-01 Bounces and complaints.
--
-- bounce_mailbox: mailboxes that receive bounce reports and spam complaints (each email's bounces go back to
-- its From address). MailPilot reads them over IMAP, read-only: nothing in them is marked, moved or deleted.
-- Only messages it has not seen are read, by IMAP UID.
CREATE TABLE bounce_mailbox (
    id                uuid         NOT NULL PRIMARY KEY,
    name              varchar(100) NOT NULL,
    host              varchar(255) NOT NULL,
    port              integer      NOT NULL CHECK (port BETWEEN 1 AND 65535),
    security          varchar(10)  NOT NULL CHECK (security IN ('NONE', 'STARTTLS', 'SSL')),
    username          varchar(320) NOT NULL,
    -- encrypted (common-crypto EnvelopeEncryptor, context "bounce_mailbox:<id>"); never sent to the browser
    password_enc      text,
    folder            varchar(200) NOT NULL DEFAULT 'INBOX',
    enabled           boolean      NOT NULL DEFAULT true,
    -- where reading got to: the folder's UIDVALIDITY and the last UID read (both reset when the folder is renewed)
    uid_validity      bigint,
    last_uid          bigint,
    -- the last read
    checked_at        timestamptz,
    check_ok          boolean,
    check_message     varchar(500),
    reports_found     integer      NOT NULL DEFAULT 0,
    created_at        timestamptz  NOT NULL,
    created_by        uuid         NOT NULL,
    updated_at        timestamptz  NOT NULL,
    updated_by        uuid         NOT NULL,
    version           bigint       NOT NULL,
    deleted_at        timestamptz
);
CREATE UNIQUE INDEX ux_bounce_mailbox_name ON bounce_mailbox (lower(name)) WHERE deleted_at IS NULL;

-- A bounce or complaint about one email: refused by the server while sending (SMTP), reported later by
-- the receiving server (MAILBOX), or by the provider (WEBHOOK, later).
--   HARD: the address does not exist; SOFT: for now (mailbox full, server busy); BLOCKED: refused as spam or
--   by policy (about the sender, not the address); COMPLAINT: the person marked it as spam.
CREATE TABLE bounce_event (
    id           uuid          NOT NULL PRIMARY KEY,
    kind         varchar(9)    NOT NULL CHECK (kind IN ('HARD', 'SOFT', 'BLOCKED', 'COMPLAINT')),
    email        varchar(320)  NOT NULL,                 -- lower case
    message_id   uuid          REFERENCES send_message (id) ON DELETE SET NULL,
    job_id       uuid,
    campaign_id  uuid,
    provider_id  uuid,
    from_domain  varchar(253),                           -- the From address's domain, for its rates
    status_code  varchar(12),                            -- 5.1.1, 550…
    diagnostic   varchar(1000),
    source       varchar(7)    NOT NULL CHECK (source IN ('SMTP', 'MAILBOX', 'WEBHOOK')),
    -- what it came from, once: smtp:<message id>, imap:<mailbox id>:<report Message-ID or UID>:<address>
    source_ref   varchar(400)  NOT NULL UNIQUE,
    -- the address was put on the suppression list because of it
    suppressed   boolean       NOT NULL DEFAULT false,
    occurred_at  timestamptz   NOT NULL,
    created_at   timestamptz   NOT NULL
);
CREATE INDEX ix_bounce_event_time ON bounce_event (occurred_at DESC);
CREATE INDEX ix_bounce_event_email ON bounce_event (email, occurred_at DESC);
CREATE INDEX ix_bounce_event_domain ON bounce_event (from_domain, occurred_at DESC);
CREATE INDEX ix_bounce_event_campaign ON bounce_event (campaign_id);

-- A sent email can now turn out bounced later, or be marked as spam.
ALTER TABLE send_message DROP CONSTRAINT send_message_status_check;
ALTER TABLE send_message ADD CONSTRAINT send_message_status_check
    CHECK (status IN ('QUEUED', 'SENDING', 'SENT', 'DEFERRED', 'FAILED', 'BOUNCED', 'COMPLAINED', 'CANCELLED'));
-- the rates per From domain count what was sent in the last 30 days
CREATE INDEX ix_send_message_sent_at ON send_message (sent_at) WHERE sent_at IS NOT NULL;
-- a bounce report that does not say which email it was about is matched by address
CREATE INDEX ix_send_message_email ON send_message (lower(email), sent_at DESC);
