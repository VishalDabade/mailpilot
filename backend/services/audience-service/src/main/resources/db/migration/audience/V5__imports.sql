-- Contact imports (Audience part 4): an uploaded .csv or .xlsx file, how its columns map to contact
-- fields, and the progress of the background run. Rows are processed 1,000 at a time; next_row is
-- saved with each batch, so a run stopped by a restart carries on where it was.

CREATE TABLE contact_import (
    id               uuid         NOT NULL PRIMARY KEY,
    file_name        varchar(255) NOT NULL,
    file_key         varchar(300),                         -- in local storage; removed once finished
    file_type        varchar(4)   NOT NULL CHECK (file_type IN ('CSV', 'XLSX')),
    file_size        bigint       NOT NULL,
    columns          jsonb        NOT NULL,                -- the header row
    sample           jsonb        NOT NULL,                -- the first rows, for matching columns
    status           varchar(10)  NOT NULL
        CHECK (status IN ('UPLOADED', 'QUEUED', 'RUNNING', 'DONE', 'FAILED', 'CANCELLED')),
    mapping          jsonb,                                -- column index -> target ("email", "custom:plan", "tags")
    duplicates       varchar(6)   CHECK (duplicates IN ('SKIP', 'UPDATE')),
    contact_status   varchar(16)  CHECK (contact_status IN ('SUBSCRIBED', 'UNSUBSCRIBED')),
    consent_at       timestamptz,                          -- when the importer confirmed consent
    list_id          uuid,
    group_id         uuid,
    tag_ids          jsonb        NOT NULL DEFAULT '[]',
    plan             jsonb,                                -- what the importer may do, fixed when the run was started
    total_rows       integer,
    next_row         integer      NOT NULL DEFAULT 0,      -- data rows done (the header not counted)
    created_count    integer      NOT NULL DEFAULT 0,
    updated_count    integer      NOT NULL DEFAULT 0,
    skipped_count    integer      NOT NULL DEFAULT 0,
    failed_count     integer      NOT NULL DEFAULT 0,
    cancel_requested boolean      NOT NULL DEFAULT false,
    message          varchar(500),                         -- why a run failed
    owner_name       varchar(200) NOT NULL,
    owner_email      varchar(254),
    created_at       timestamptz  NOT NULL,
    created_by       uuid         NOT NULL,
    queued_at        timestamptz,
    started_at       timestamptz,
    finished_at      timestamptz,
    version          bigint       NOT NULL
);
CREATE INDEX ix_contact_import_created ON contact_import (created_by, created_at DESC);
CREATE INDEX ix_contact_import_queued ON contact_import (queued_at) WHERE status IN ('QUEUED', 'RUNNING');

-- Rows that could not be imported, for the error report (the first 10,000 of each import).
CREATE TABLE contact_import_error (
    import_id  uuid         NOT NULL REFERENCES contact_import (id) ON DELETE CASCADE,
    row_number integer      NOT NULL,
    email      varchar(254),
    message    varchar(500) NOT NULL,
    PRIMARY KEY (import_id, row_number)
);
