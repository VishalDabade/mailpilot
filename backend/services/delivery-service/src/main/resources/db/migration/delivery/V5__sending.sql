-- The sending engine (D-04). A send (send_job) is made when a campaign is sent; the email comes from
-- content-service and the recipients from audience-service, each as events. When both are in, a worker
-- sends one message per recipient (send_message) through the provider, within its limits, retrying
-- temporary failures. send_message is also the sending log.

CREATE TABLE send_job (
    id                  uuid         NOT NULL PRIMARY KEY,   -- the send id campaign-service chose
    campaign_id         uuid         NOT NULL,
    owner_id            uuid,                                -- the campaign's owner (OWN scope)
    campaign_name       varchar(200) NOT NULL,
    subject             varchar(300) NOT NULL,
    preview_text        varchar(300),
    sender_id           uuid,
    from_email          varchar(320),
    from_name           varchar(100),
    reply_to            varchar(320),
    provider_id         uuid REFERENCES email_provider (id) ON DELETE SET NULL,
    html                text,
    html_ready          boolean      NOT NULL DEFAULT false,
    recipients_received integer      NOT NULL DEFAULT 0,
    recipients_total    integer,
    recipients_done     boolean      NOT NULL DEFAULT false,
    status              varchar(10)  NOT NULL
                        CHECK (status IN ('WAITING', 'READY', 'SENDING', 'SENT', 'FAILED', 'CANCELLED')),
    -- higher goes first (campaigns 5; later transactional and automation emails higher)
    priority            integer      NOT NULL DEFAULT 5,
    failure_reason      varchar(500),
    created_at          timestamptz  NOT NULL,
    started_at          timestamptz,
    finished_at         timestamptz,
    last_progress_at    timestamptz,
    locked_until        timestamptz
);
CREATE INDEX ix_send_job_due ON send_job (status, priority DESC, created_at);
CREATE INDEX ix_send_job_campaign ON send_job (campaign_id, created_at DESC);

CREATE TABLE send_message (
    id              uuid         NOT NULL PRIMARY KEY,
    job_id          uuid         NOT NULL REFERENCES send_job (id) ON DELETE CASCADE,
    contact_id      uuid         NOT NULL,
    email           varchar(320) NOT NULL,
    -- what personalizing needs: names, company, custom fields, tag and list ids
    data            jsonb        NOT NULL,
    -- SENT: the provider accepted it (delivery itself is reported later, T-01); BOUNCED: refused at once
    status          varchar(10)  NOT NULL
                    CHECK (status IN ('QUEUED', 'SENDING', 'SENT', 'DEFERRED', 'FAILED', 'BOUNCED')),
    attempts        integer      NOT NULL DEFAULT 0,
    next_attempt_at timestamptz  NOT NULL,
    locked_until    timestamptz,
    provider_id     uuid,
    message_id      varchar(300),
    smtp_reply      varchar(500),
    last_error      varchar(500),
    sent_at         timestamptz,
    updated_at      timestamptz  NOT NULL,
    UNIQUE (job_id, contact_id)
);
CREATE INDEX ix_send_message_due ON send_message (job_id, status, next_attempt_at);
CREATE INDEX ix_send_message_sent ON send_message (provider_id, sent_at) WHERE sent_at IS NOT NULL;
