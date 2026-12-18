-- Open and click tracking (T-02).

-- The company switches: an email is tracked only when these and the campaign's own switches are on.
ALTER TABLE delivery_setting ADD COLUMN track_opens boolean NOT NULL DEFAULT true;
ALTER TABLE delivery_setting ADD COLUMN track_clicks boolean NOT NULL DEFAULT true;

-- What a send tracks, fixed when it is made (sends made before T-02 track nothing).
ALTER TABLE send_job ADD COLUMN track_opens boolean NOT NULL DEFAULT false;
ALTER TABLE send_job ADD COLUMN track_clicks boolean NOT NULL DEFAULT false;

-- Per recipient: first open and click by a person (not a machine), and how many.
ALTER TABLE send_message ADD COLUMN opened_at timestamptz;
ALTER TABLE send_message ADD COLUMN opens integer NOT NULL DEFAULT 0;
ALTER TABLE send_message ADD COLUMN clicked_at timestamptz;
ALTER TABLE send_message ADD COLUMN clicks integer NOT NULL DEFAULT 0;

-- The links of a send's email, numbered; a click link names one of them, so it can only lead there.
-- The address may hold {{variables}}, filled in for the recipient when clicked.
CREATE TABLE track_link (
    job_id uuid    NOT NULL REFERENCES send_job (id) ON DELETE CASCADE,
    idx    integer NOT NULL,
    url    text    NOT NULL,
    PRIMARY KEY (job_id, idx)
);

-- Each open and click. machine: an image proxy loading it ahead, a security scanner or another program,
-- counted apart from people. No IP address is kept: only the country and city worked out from it.
CREATE TABLE track_event (
    id          uuid         PRIMARY KEY,
    kind        varchar(10)  NOT NULL CHECK (kind IN ('OPEN', 'CLICK')),
    message_id  uuid         NOT NULL REFERENCES send_message (id) ON DELETE CASCADE,
    job_id      uuid         NOT NULL,
    campaign_id uuid         NOT NULL,
    contact_id  uuid,
    link_idx    integer,
    url         text,
    machine     boolean      NOT NULL,
    device      varchar(20),
    os          varchar(40),
    browser     varchar(40),
    country     varchar(2),
    city        varchar(100),
    occurred_at timestamptz  NOT NULL
);
CREATE INDEX ix_track_event_message ON track_event (message_id);
CREATE INDEX ix_track_event_job ON track_event (job_id, kind, link_idx);
CREATE INDEX ix_track_event_campaign ON track_event (campaign_id, occurred_at);
CREATE INDEX ix_track_event_contact ON track_event (contact_id, occurred_at DESC);

-- A domain's own tracking host (for example track.example.com, a CNAME to MailPilot's tracking address):
-- tracking links then carry the From domain. Used only once the CNAME is found.
ALTER TABLE sending_domain ADD COLUMN tracking_host varchar(253);
ALTER TABLE sending_domain ADD COLUMN tracking_ok boolean;
