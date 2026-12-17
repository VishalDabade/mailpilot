-- Scheduling and control (D-06). A scheduled campaign is sent by campaign-service's own timer at its time;
-- own_contacts_of keeps the OWN contact scope of the person who scheduled it (null: all contacts).
ALTER TABLE campaign ADD COLUMN own_contacts_of uuid;
CREATE INDEX ix_campaign_due ON campaign (scheduled_at) WHERE status = 'SCHEDULED';
