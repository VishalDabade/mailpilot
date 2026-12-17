-- A-02 Suppression: addresses that never get marketing email, whatever list or group they are in.
-- Kept by address (lower case), not by contact, so a deleted and re-added contact stays blocked.

CREATE TABLE suppression (
    email           varchar(254) NOT NULL PRIMARY KEY,      -- lower case
    reason          varchar(12)  NOT NULL CHECK (reason IN ('HARD_BOUNCE', 'COMPLAINT', 'INVALID', 'MANUAL')),
    source          varchar(10)  NOT NULL CHECK (source IN ('MANUAL', 'IMPORT', 'CONTACT', 'BULK', 'BOUNCE',
                                                            'COMPLAINT', 'API')),
    note            varchar(500),
    created_at      timestamptz  NOT NULL,
    created_by      uuid         NOT NULL,
    created_by_name varchar(200) NOT NULL
);
CREATE INDEX ix_suppression_created ON suppression (created_at DESC);
CREATE INDEX ix_suppression_email_trgm ON suppression USING gin (email gin_trgm_ops);

-- Every address put on the list or lifted off it, kept after a lift.
CREATE TABLE suppression_event (
    id          uuid         NOT NULL PRIMARY KEY,
    email       varchar(254) NOT NULL,
    action      varchar(6)   NOT NULL CHECK (action IN ('ADDED', 'LIFTED')),
    reason      varchar(12)  CHECK (reason IN ('HARD_BOUNCE', 'COMPLAINT', 'INVALID', 'MANUAL')),
    source      varchar(10),
    note        varchar(500),
    occurred_at timestamptz  NOT NULL,
    actor_id    uuid         NOT NULL,
    actor_name  varchar(200) NOT NULL
);
CREATE INDEX ix_suppression_event_email ON suppression_event (email, occurred_at DESC);

-- A file of addresses to suppress, read in the background.
CREATE TABLE suppression_import (
    id              uuid         NOT NULL PRIMARY KEY,
    file_name       varchar(255) NOT NULL,
    file_key        varchar(300),                           -- in local storage; removed once finished
    file_type       varchar(4)   NOT NULL CHECK (file_type IN ('CSV', 'XLSX')),
    file_size       bigint       NOT NULL,
    reason          varchar(12)  NOT NULL CHECK (reason IN ('HARD_BOUNCE', 'COMPLAINT', 'INVALID', 'MANUAL')),
    note            varchar(500),
    status          varchar(9)   NOT NULL CHECK (status IN ('QUEUED', 'RUNNING', 'DONE', 'FAILED')),
    rows_read       integer      NOT NULL DEFAULT 0,
    added_count     integer      NOT NULL DEFAULT 0,
    already_count   integer      NOT NULL DEFAULT 0,
    invalid_count   integer      NOT NULL DEFAULT 0,
    invalid_sample  jsonb        NOT NULL DEFAULT '[]',     -- the first rows that were not addresses
    message         varchar(500),
    actor           jsonb        NOT NULL,                  -- who started it, to run as them
    owner_name      varchar(200) NOT NULL,
    created_at      timestamptz  NOT NULL,
    created_by      uuid         NOT NULL,
    started_at      timestamptz,
    finished_at     timestamptz,
    version         bigint       NOT NULL DEFAULT 0
);
CREATE INDEX ix_suppression_import_created ON suppression_import (created_by, created_at DESC);
CREATE INDEX ix_suppression_import_queued ON suppression_import (created_at) WHERE status = 'QUEUED';

-- Bulk actions may now suppress contacts.
ALTER TABLE contact_bulk_action DROP CONSTRAINT contact_bulk_action_action_check;
ALTER TABLE contact_bulk_action ADD CONSTRAINT contact_bulk_action_action_check CHECK (action IN (
    'STATUS', 'ADD_TAGS', 'REMOVE_TAGS', 'SET_FIELD', 'OWNER', 'DELETE', 'ADD_TO_LIST', 'REMOVE_FROM_LIST',
    'MOVE_TO_LIST', 'ADD_TO_GROUP', 'REMOVE_FROM_GROUP', 'MOVE_TO_GROUP', 'SUPPRESS'));
