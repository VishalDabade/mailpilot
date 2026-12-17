-- Bulk actions on contacts (Audience part 6): one change (status, tags, a field, the owner, delete, or
-- adding to / taking off / moving between lists and groups) for many contacts: chosen ones, or every
-- contact the contact list's filters find, up to 100,000. Up to 1,000 contacts are changed at once;
-- larger actions run in the background, 1,000 contacts per transaction.

CREATE TABLE contact_bulk_action (
    id              uuid         NOT NULL PRIMARY KEY,
    action          varchar(20)  NOT NULL CHECK (action IN ('STATUS', 'ADD_TAGS', 'REMOVE_TAGS', 'SET_FIELD',
                                                            'OWNER', 'DELETE', 'ADD_TO_LIST', 'REMOVE_FROM_LIST',
                                                            'MOVE_TO_LIST', 'ADD_TO_GROUP', 'REMOVE_FROM_GROUP',
                                                            'MOVE_TO_GROUP')),
    params          jsonb        NOT NULL,                  -- what exactly: the status, tag ids, field and value ...
    description     varchar(500) NOT NULL,                  -- "Add tags VIP, Lead"
    selection       varchar(300) NOT NULL,                  -- "All contacts", "List: Leads, filtered", "12 chosen contacts"
    status          varchar(9)   NOT NULL CHECK (status IN ('QUEUED', 'RUNNING', 'DONE', 'FAILED', 'CANCELLED')),
    total_count     integer      NOT NULL,
    next_position   integer      NOT NULL DEFAULT 0,        -- contacts handled so far
    changed_count   integer      NOT NULL DEFAULT 0,
    skipped_count   integer      NOT NULL DEFAULT 0,        -- already so, or out of reach
    message         varchar(500),                           -- why it failed
    cancel_requested boolean     NOT NULL DEFAULT false,
    actor           jsonb        NOT NULL,                  -- the starter's access, which the run acts with
    owner_name      varchar(200) NOT NULL,
    owner_email     varchar(254),
    notify          boolean      NOT NULL,                  -- background actions tell their owner when done
    created_at      timestamptz  NOT NULL,
    created_by      uuid         NOT NULL,
    started_at      timestamptz,
    finished_at     timestamptz,
    version         bigint       NOT NULL
);
CREATE INDEX ix_contact_bulk_action_created ON contact_bulk_action (created_by, created_at DESC);
CREATE INDEX ix_contact_bulk_action_queued ON contact_bulk_action (created_at) WHERE status IN ('QUEUED', 'RUNNING');
-- one waiting or running bulk action per person, so two cannot work on the same contacts at once
CREATE UNIQUE INDEX ux_contact_bulk_action_one_open ON contact_bulk_action (created_by)
    WHERE status IN ('QUEUED', 'RUNNING');

-- The contacts an action works on, fixed when it starts; removed when it ends.
CREATE TABLE contact_bulk_target (
    bulk_id    uuid    NOT NULL REFERENCES contact_bulk_action (id) ON DELETE CASCADE,
    position   integer NOT NULL,
    contact_id uuid    NOT NULL,
    PRIMARY KEY (bulk_id, position)
);
