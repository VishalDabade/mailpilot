-- Sending (D-04): a campaign is sent once. Send asks delivery-service (through the event
-- campaign.campaign.send-requested.v1) and delivery reports progress back.

ALTER TABLE campaign
    ADD COLUMN owner_email        varchar(320),
    -- the send in delivery-service; progress for another send is ignored
    ADD COLUMN send_id            uuid,
    ADD COLUMN send_requested_at  timestamptz,
    ADD COLUMN sending_started_at timestamptz,
    ADD COLUMN sent_at            timestamptz,
    ADD COLUMN recipients_total   integer,
    ADD COLUMN sent_count         integer,
    ADD COLUMN failed_count       integer,
    ADD COLUMN failure_reason     varchar(500);
