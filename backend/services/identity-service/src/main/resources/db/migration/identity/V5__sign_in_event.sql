-- Sign-in history: every attempt on a known account, and sign-outs. Kept 180 days.
-- Unknown email addresses are never stored.

CREATE TABLE sign_in_event (
    id          uuid         NOT NULL PRIMARY KEY,
    user_id     uuid         NOT NULL REFERENCES user_account (id) ON DELETE CASCADE,
    occurred_at timestamptz  NOT NULL,
    outcome     varchar(20)  NOT NULL,
    ip          varchar(45),
    user_agent  varchar(300),
    CONSTRAINT ck_sign_in_event_outcome
        CHECK (outcome IN ('SUCCESS', 'WRONG_PASSWORD', 'LOCKED', 'DISABLED', 'SIGN_OUT'))
);

CREATE INDEX ix_sign_in_event_user ON sign_in_event (user_id, occurred_at DESC);
CREATE INDEX ix_sign_in_event_time ON sign_in_event (occurred_at);
