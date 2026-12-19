-- Reports (T-03).

-- Unsubscribes by the link in a campaign email, as audience-service reports them: once per campaign and contact.
CREATE TABLE campaign_unsubscribe (
    campaign_id uuid        NOT NULL,
    contact_id  uuid        NOT NULL,
    occurred_at timestamptz NOT NULL,
    PRIMARY KEY (campaign_id, contact_id)
);
CREATE INDEX ix_campaign_unsubscribe_time ON campaign_unsubscribe (occurred_at);

-- Sends by when they started, and opens and clicks by people over time.
CREATE INDEX ix_send_job_started ON send_job ((coalesce(started_at, created_at)));
CREATE INDEX ix_track_event_time ON track_event (occurred_at) WHERE NOT machine;
