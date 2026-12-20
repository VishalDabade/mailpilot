-- Replies, part 2: each person's own read state, more ways a reply is matched, and answers sent from MailPilot.

-- Read is per person: one row when someone opened the reply (or marked it read).
CREATE TABLE reply_read (
    reply_id  uuid        NOT NULL REFERENCES reply (id) ON DELETE CASCADE,
    user_id   uuid        NOT NULL,
    read_at   timestamptz NOT NULL,
    PRIMARY KEY (reply_id, user_id)
);
INSERT INTO reply_read (reply_id, user_id, read_at)
SELECT id, read_by, read_at FROM reply WHERE read_at IS NOT NULL AND read_by IS NOT NULL;
ALTER TABLE reply DROP COLUMN read_at;
ALTER TABLE reply DROP COLUMN read_by;

-- HEADER: it names our email; SUBJECT: by address, the email whose subject it answers; ADDRESS: by address,
-- the last email sent there; MANUAL: someone chose the campaign it answers.
ALTER TABLE reply DROP CONSTRAINT reply_matched_by_check;
ALTER TABLE reply ADD CONSTRAINT reply_matched_by_check
    CHECK (matched_by IN ('HEADER', 'SUBJECT', 'ADDRESS', 'MANUAL'));

-- Answers written in MailPilot and sent to the person who replied, through the email provider of the
-- campaign's sender, as a reply (In-Reply-To / References) so it joins their conversation.
CREATE TABLE reply_answer (
    id            uuid         NOT NULL PRIMARY KEY,
    reply_id      uuid         NOT NULL REFERENCES reply (id) ON DELETE CASCADE,
    from_email    varchar(320) NOT NULL,
    from_name     varchar(100),
    to_email      varchar(320) NOT NULL,
    subject       varchar(500) NOT NULL,
    text_body     text         NOT NULL,
    header_id     varchar(300) NOT NULL,
    provider_id   uuid,
    status        varchar(10)  NOT NULL CHECK (status IN ('SENT', 'FAILED')),
    error         varchar(500),
    sent_by       uuid         NOT NULL,
    sent_by_name  varchar(200),
    sent_at       timestamptz  NOT NULL
);
CREATE INDEX ix_reply_answer_reply ON reply_answer (reply_id, sent_at);
