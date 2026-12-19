-- Replies to campaign emails, read from the same mailboxes as bounce reports (replies, like bounces, go back to
-- an email's From address). Only emails that answer an email MailPilot sent are kept: matched by their
-- In-Reply-To / References headers (our Message-ID is <send_message.id@domain>), or else by the address the
-- email was sent to (index ix_send_message_email, V9). Everything else in the mailbox is left alone and never copied.
CREATE TABLE reply (
    id                uuid          NOT NULL PRIMARY KEY,
    mailbox_id        uuid          NOT NULL REFERENCES bounce_mailbox (id) ON DELETE CASCADE,
    uid               bigint        NOT NULL,
    -- the reply's own Message-ID header, so reading the mailbox again never keeps it twice
    header_id         varchar(300)  NOT NULL,
    -- the email it answers, and so its send, campaign and the campaign's owner (OWN scope)
    message_id        uuid          NOT NULL REFERENCES send_message (id) ON DELETE CASCADE,
    job_id            uuid          NOT NULL,
    campaign_id       uuid          NOT NULL,
    owner_id          uuid,
    contact_id        uuid          NOT NULL,
    -- how it was matched: HEADER (In-Reply-To / References) or ADDRESS (the address it came from)
    matched_by        varchar(10)   NOT NULL CHECK (matched_by IN ('HEADER', 'ADDRESS')),
    from_email        varchar(320)  NOT NULL,
    from_name         varchar(200),
    subject           varchar(500),
    snippet           varchar(300),
    text_body         text,
    -- shown only in a sandboxed frame: no scripts, remote images only when asked
    html_body         text,
    -- [{"name": "...", "size": 123}]
    attachments       jsonb         NOT NULL DEFAULT '[]',
    -- out-of-office and other automatic answers (Auto-Submitted, X-Autoreply, ...)
    auto_reply        boolean       NOT NULL DEFAULT false,
    -- too large to keep: only its headers were read; open it in the mailbox
    too_large         boolean       NOT NULL DEFAULT false,
    received_at       timestamptz   NOT NULL,
    read_at           timestamptz,
    read_by           uuid,
    created_at        timestamptz   NOT NULL
);
CREATE UNIQUE INDEX ux_reply_header ON reply (mailbox_id, header_id);
CREATE INDEX ix_reply_received ON reply (received_at DESC, id DESC);
CREATE INDEX ix_reply_owner ON reply (owner_id, received_at DESC);
CREATE INDEX ix_reply_campaign ON reply (campaign_id, received_at DESC);

ALTER TABLE bounce_mailbox ADD COLUMN replies_found integer NOT NULL DEFAULT 0;
