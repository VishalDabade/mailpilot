-- F-06: the notification centre. Services ask for notifications (notification.user.requested.v1);
-- each person's preferences decide whether one shows in the app, is emailed, or both.

-- In-app notifications. Ids are UUIDv7, so ordering by id is ordering by time (keyset paging).
CREATE TABLE notification (
    id          uuid          PRIMARY KEY,
    user_id     uuid          NOT NULL,
    request_id  uuid          NOT NULL,              -- the request event: with user_id, a repeat is stored once
    kind        varchar(60)   NOT NULL,              -- catalog code, e.g. security.account_locked
    category    varchar(20)   NOT NULL,              -- SECURITY, TEAM, later CAMPAIGN, AUDIENCE …
    title       varchar(300)  NOT NULL,
    body        varchar(2000),
    link        varchar(500),                        -- a path in the app, e.g. /team/users/…
    created_at  timestamptz   NOT NULL,
    read_at     timestamptz,
    CONSTRAINT ux_notification_request_user UNIQUE (request_id, user_id)
);

CREATE INDEX ix_notification_user ON notification (user_id, id DESC);
CREATE INDEX ix_notification_unread ON notification (user_id, id DESC) WHERE read_at IS NULL;

-- A person's choices; a kind without a row uses the catalog's defaults.
CREATE TABLE notification_preference (
    user_id     uuid         NOT NULL,
    kind        varchar(60)  NOT NULL,
    in_app      boolean      NOT NULL,
    email       boolean      NOT NULL,
    updated_at  timestamptz  NOT NULL,
    PRIMARY KEY (user_id, kind)
);

-- Emails waiting to go out, sent by a worker with retries and backoff (no message broker).
CREATE TABLE notification_email (
    id               uuid          PRIMARY KEY,
    request_id       uuid          NOT NULL,
    user_id          uuid          NOT NULL,
    kind             varchar(60)   NOT NULL,
    to_address       varchar(254)  NOT NULL,
    to_name          varchar(200),
    subject          varchar(300)  NOT NULL,
    body             text          NOT NULL,
    link             varchar(1000),
    status           varchar(10)   NOT NULL CHECK (status IN ('PENDING', 'SENT', 'FAILED')),
    attempts         integer       NOT NULL DEFAULT 0,
    next_attempt_at  timestamptz   NOT NULL,
    last_error       varchar(500),
    created_at       timestamptz   NOT NULL,
    sent_at          timestamptz,
    CONSTRAINT ux_notification_email_request_user UNIQUE (request_id, user_id)
);

CREATE INDEX ix_notification_email_due ON notification_email (next_attempt_at) WHERE status = 'PENDING';
