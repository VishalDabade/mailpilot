-- Contact exports (Audience part 5): which contacts (the contact list's filters, or chosen contacts),
-- which columns, CSV or Excel. Up to 1,000 contacts are written at once; larger exports run in the
-- background. Files stay in local storage for 7 days, then are removed and the export is EXPIRED.

CREATE TABLE contact_export (
    id           uuid         NOT NULL PRIMARY KEY,
    file_name    varchar(255) NOT NULL,                  -- the name the download gets
    format       varchar(4)   NOT NULL CHECK (format IN ('CSV', 'XLSX')),
    columns      jsonb        NOT NULL,                  -- "email", "tags", "custom:plan" ...
    criteria     jsonb        NOT NULL,                  -- filters, search, custom conditions or chosen ids
    description  varchar(300) NOT NULL,                  -- "All contacts", "List: Leads", "12 chosen contacts"
    status       varchar(8)   NOT NULL CHECK (status IN ('QUEUED', 'RUNNING', 'DONE', 'FAILED', 'EXPIRED')),
    total_rows   integer,
    written_rows integer      NOT NULL DEFAULT 0,
    file_key     varchar(300),
    file_size    bigint,
    message      varchar(500),                           -- why it failed
    owner_name   varchar(200) NOT NULL,
    owner_email  varchar(254),
    notify       boolean      NOT NULL,                  -- background exports tell their owner when done
    created_at   timestamptz  NOT NULL,
    created_by   uuid         NOT NULL,
    started_at   timestamptz,
    finished_at  timestamptz,
    expires_at   timestamptz,
    version      bigint       NOT NULL
);
CREATE INDEX ix_contact_export_created ON contact_export (created_by, created_at DESC);
CREATE INDEX ix_contact_export_queued ON contact_export (created_at) WHERE status IN ('QUEUED', 'RUNNING');
CREATE INDEX ix_contact_export_expiry ON contact_export (expires_at) WHERE file_key IS NOT NULL;
