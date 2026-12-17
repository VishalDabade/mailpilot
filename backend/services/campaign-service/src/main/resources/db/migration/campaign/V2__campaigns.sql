-- Campaigns (D-03): one email to lists, groups and segments. Built as a draft section by section (To, From,
-- Subject, Send time, Content); sending comes with D-04, scheduling with D-06.

CREATE TABLE campaign (
    id                  uuid          NOT NULL PRIMARY KEY,
    name                varchar(200)  NOT NULL,
    description         varchar(1000),
    -- REGULAR for now (A/B comes with X-01)
    type                varchar(20)   NOT NULL DEFAULT 'REGULAR' CHECK (type IN ('REGULAR')),
    status              varchar(20)   NOT NULL DEFAULT 'DRAFT'
                        CHECK (status IN ('DRAFT', 'SCHEDULED', 'PROCESSING', 'SENDING', 'SENT', 'PAUSED',
                                          'CANCELLED', 'FAILED')),
    -- {"lists":[],"groups":[],"segments":[],"excludeLists":[],"excludeGroups":[],"excludeSegments":[]}
    -- (ids of audience-service records; counted again when sending)
    recipients          jsonb         NOT NULL DEFAULT '{}'::jsonb,
    -- the count when the recipients were last saved, for the list; the real count is taken when sending
    recipients_estimate integer,
    recipients_summary  varchar(300),
    -- a delivery-service sender; its address and name as shown when chosen
    sender_id           uuid,
    from_name           varchar(100),
    from_email          varchar(320),
    reply_to            varchar(320),
    subject             varchar(300),
    preview_text        varchar(300),
    send_mode           varchar(10)   NOT NULL DEFAULT 'NOW' CHECK (send_mode IN ('NOW', 'SCHEDULED')),
    scheduled_at        timestamptz,
    time_zone           varchar(64),
    -- the campaign's own email in content-service (a template that belongs to this campaign)
    content_id          uuid,
    owner_name          varchar(200)  NOT NULL,
    updated_by_name     varchar(200)  NOT NULL,
    archived_at         timestamptz,
    created_at          timestamptz   NOT NULL,
    created_by          uuid          NOT NULL,
    updated_at          timestamptz   NOT NULL,
    updated_by          uuid          NOT NULL,
    version             bigint        NOT NULL,
    deleted_at          timestamptz,
    CHECK (send_mode = 'NOW' OR scheduled_at IS NOT NULL)
);
CREATE INDEX ix_campaign_updated ON campaign (updated_at DESC, id DESC);
CREATE INDEX ix_campaign_owner ON campaign (created_by);
CREATE INDEX ix_campaign_status ON campaign (status);
