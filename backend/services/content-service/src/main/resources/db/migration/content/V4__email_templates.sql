-- Email builder part 1 (C-02): saved email templates and their earlier versions.

CREATE TABLE email_template (
    id         uuid         NOT NULL PRIMARY KEY,
    name       varchar(200) NOT NULL,
    -- BUILDER: drag and drop (GrapesJS + MJML); CODE: own HTML. A CODE template never becomes BUILDER.
    editor     varchar(10)  NOT NULL CHECK (editor IN ('BUILDER', 'CODE')),
    -- the builder's own project data (JSON), only for BUILDER
    project    text,
    -- the MJML the builder produced, only for BUILDER
    mjml       text,
    -- what is sent: HTML made from the MJML, or the own HTML
    html       text         NOT NULL DEFAULT '',
    html_bytes integer      NOT NULL DEFAULT 0,
    owner_name varchar(200) NOT NULL,
    updated_by_name varchar(200) NOT NULL,
    created_at timestamptz  NOT NULL,
    created_by uuid         NOT NULL,
    updated_at timestamptz  NOT NULL,
    updated_by uuid         NOT NULL,
    version    bigint       NOT NULL,
    deleted_at timestamptz,
    CHECK (editor = 'BUILDER' OR project IS NULL)
);
CREATE INDEX ix_email_template_updated ON email_template (updated_at DESC, id DESC);
CREATE INDEX ix_email_template_name ON email_template USING gin (lower(name) gin_trgm_ops);

-- Earlier versions: one at most every few minutes while editing, and one at each "Save"; the latest 30 are kept.
CREATE TABLE email_template_revision (
    id            uuid         NOT NULL PRIMARY KEY,
    template_id   uuid         NOT NULL REFERENCES email_template (id) ON DELETE CASCADE,
    number        integer      NOT NULL,
    project       text,
    mjml          text,
    html          text         NOT NULL,
    html_bytes    integer      NOT NULL,
    saved_at      timestamptz  NOT NULL,
    saved_by      uuid         NOT NULL,
    saved_by_name varchar(200) NOT NULL,
    UNIQUE (template_id, number)
);
