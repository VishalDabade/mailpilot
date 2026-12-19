-- Engagement (T-04): which campaigns each contact was sent, opened and clicked, for segment conditions such
-- as "opened a campaign in the last 30 days" or "was sent the Sale campaign but did not open it".
-- Sends are recorded when this service works out a campaign's recipients; opens and clicks come from
-- delivery-service (delivery.contact.engaged.v1). Machines (security scanners, mail privacy proxies) are
-- left out there already.

-- The campaigns sent, with their names, to choose from in the segment editor
CREATE TABLE engagement_campaign (
    id      uuid         NOT NULL PRIMARY KEY,
    name    varchar(200) NOT NULL,
    sent_at timestamptz  NOT NULL
);
CREATE INDEX ix_engagement_campaign_sent ON engagement_campaign (sent_at DESC);

-- One row per contact and campaign sent to them: the first open and first click
CREATE TABLE contact_campaign (
    contact_id  uuid        NOT NULL REFERENCES contact (id) ON DELETE CASCADE,
    campaign_id uuid        NOT NULL,
    sent_at     timestamptz NOT NULL,
    opened_at   timestamptz,
    clicked_at  timestamptz,
    PRIMARY KEY (contact_id, campaign_id)
);
CREATE INDEX ix_contact_campaign_campaign ON contact_campaign (campaign_id);
CREATE INDEX ix_contact_campaign_sent ON contact_campaign (contact_id, sent_at DESC);

-- The links each contact clicked in each campaign (the first click on each)
CREATE TABLE contact_click (
    contact_id  uuid          NOT NULL REFERENCES contact (id) ON DELETE CASCADE,
    campaign_id uuid          NOT NULL,
    url         varchar(2000) NOT NULL,
    clicked_at  timestamptz   NOT NULL,
    PRIMARY KEY (contact_id, campaign_id, url)
);

-- Opens and clicks recorded before this step (T-02) are on the contacts' timelines; the sends themselves
-- were not kept here, so a contact counts as sent a campaign from its first open or click.
INSERT INTO engagement_campaign (id, name, sent_at)
SELECT cast(a.details ->> 'campaignId' AS uuid),
       left(coalesce(max(a.details ->> 'campaignName'), 'Campaign'), 200),
       min(a.occurred_at)
FROM audience_activity a
WHERE a.subject_type = 'CONTACT' AND a.type IN ('EMAIL_OPENED', 'EMAIL_CLICKED')
  AND a.details ->> 'campaignId' ~ '^[0-9a-fA-F-]{36}$'
GROUP BY 1;

INSERT INTO contact_campaign (contact_id, campaign_id, sent_at, opened_at, clicked_at)
SELECT a.subject_id,
       cast(a.details ->> 'campaignId' AS uuid),
       min(a.occurred_at),
       min(a.occurred_at),
       min(a.occurred_at) FILTER (WHERE a.type = 'EMAIL_CLICKED')
FROM audience_activity a
JOIN contact c ON c.id = a.subject_id
WHERE a.subject_type = 'CONTACT' AND a.type IN ('EMAIL_OPENED', 'EMAIL_CLICKED')
  AND a.details ->> 'campaignId' ~ '^[0-9a-fA-F-]{36}$'
GROUP BY 1, 2;

INSERT INTO contact_click (contact_id, campaign_id, url, clicked_at)
SELECT a.subject_id, cast(a.details ->> 'campaignId' AS uuid), left(a.details ->> 'url', 2000), min(a.occurred_at)
FROM audience_activity a
JOIN contact c ON c.id = a.subject_id
WHERE a.subject_type = 'CONTACT' AND a.type = 'EMAIL_CLICKED'
  AND a.details ->> 'campaignId' ~ '^[0-9a-fA-F-]{36}$' AND coalesce(a.details ->> 'url', '') <> ''
GROUP BY 1, 2, 3;

-- The dashboard's latest contact activity
CREATE INDEX ix_audience_activity_recent ON audience_activity (occurred_at DESC, id DESC)
    WHERE subject_type = 'CONTACT' AND type IN ('CREATED', 'STATUS_CHANGED', 'EMAIL_OPENED', 'EMAIL_CLICKED');
