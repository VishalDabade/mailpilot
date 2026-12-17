-- Contacts, custom fields, tags and the activity timeline (Audience part 1).
-- pg_trgm makes "contains" searches fast on large contact tables; it is a trusted extension, so the
-- database owner may create it.
CREATE EXTENSION IF NOT EXISTS pg_trgm;

CREATE TABLE contact (
    id                uuid         NOT NULL PRIMARY KEY,
    email             varchar(254) NOT NULL,
    first_name        varchar(100),
    last_name         varchar(100),
    phone             varchar(40),
    company           varchar(200),
    country           varchar(2),
    city              varchar(100),
    date_of_birth     date,
    status            varchar(16)  NOT NULL
        CHECK (status IN ('SUBSCRIBED', 'UNSUBSCRIBED', 'PENDING', 'BOUNCED', 'COMPLAINED', 'SUPPRESSED')),
    status_changed_at timestamptz  NOT NULL,
    source            varchar(10)  NOT NULL CHECK (source IN ('MANUAL', 'IMPORT', 'FORM', 'API')),
    consent_at        timestamptz,
    custom            jsonb        NOT NULL DEFAULT '{}'::jsonb,
    owner_name        varchar(200) NOT NULL,
    -- what the search box looks in, kept by the database
    search_text       text GENERATED ALWAYS AS (
        lower(email || ' ' || coalesce(first_name, '') || ' ' || coalesce(last_name, '') || ' '
              || coalesce(company, ''))) STORED,
    created_at        timestamptz  NOT NULL,
    created_by        uuid         NOT NULL,
    updated_at        timestamptz  NOT NULL,
    updated_by        uuid         NOT NULL,
    version           bigint       NOT NULL,
    deleted_at        timestamptz
);
-- one live contact per address, case ignored; a deleted contact keeps its address until it is restored or purged
CREATE UNIQUE INDEX ux_contact_email ON contact (lower(email)) WHERE deleted_at IS NULL;
CREATE INDEX ix_contact_search ON contact USING gin (search_text gin_trgm_ops);
CREATE INDEX ix_contact_created ON contact (created_at DESC, id DESC) WHERE deleted_at IS NULL;
CREATE INDEX ix_contact_status ON contact (status) WHERE deleted_at IS NULL;
CREATE INDEX ix_contact_owner ON contact (created_by) WHERE deleted_at IS NULL;
CREATE INDEX ix_contact_country ON contact (country) WHERE deleted_at IS NULL;
CREATE INDEX ix_contact_custom ON contact USING gin (custom jsonb_path_ops);
CREATE INDEX ix_contact_deleted ON contact (deleted_at) WHERE deleted_at IS NOT NULL;

CREATE TABLE contact_status_change (
    id              uuid         NOT NULL PRIMARY KEY,
    contact_id      uuid         NOT NULL REFERENCES contact (id) ON DELETE CASCADE,
    from_status     varchar(16),
    to_status       varchar(16)  NOT NULL,
    reason          varchar(500) NOT NULL,
    changed_at      timestamptz  NOT NULL,
    changed_by      uuid         NOT NULL,
    changed_by_name varchar(200) NOT NULL
);
CREATE INDEX ix_contact_status_change ON contact_status_change (contact_id, changed_at DESC);

CREATE TABLE custom_field (
    id         uuid         NOT NULL PRIMARY KEY,
    field_key  varchar(40)  NOT NULL,
    label      varchar(100) NOT NULL,
    type       varchar(10)  NOT NULL CHECK (type IN ('TEXT', 'NUMBER', 'DATE', 'BOOLEAN', 'CHOICE')),
    choices    jsonb        NOT NULL DEFAULT '[]'::jsonb,
    required   boolean      NOT NULL DEFAULT false,
    position   integer      NOT NULL,
    created_at timestamptz  NOT NULL,
    created_by uuid         NOT NULL,
    updated_at timestamptz  NOT NULL,
    updated_by uuid         NOT NULL,
    version    bigint       NOT NULL,
    deleted_at timestamptz
);
CREATE UNIQUE INDEX ux_custom_field_key ON custom_field (field_key);
CREATE UNIQUE INDEX ux_custom_field_label ON custom_field (lower(label));

CREATE TABLE tag (
    id         uuid        NOT NULL PRIMARY KEY,
    name       varchar(50) NOT NULL,
    color      varchar(20) NOT NULL,
    created_at timestamptz NOT NULL,
    created_by uuid        NOT NULL,
    updated_at timestamptz NOT NULL,
    updated_by uuid        NOT NULL,
    version    bigint      NOT NULL,
    deleted_at timestamptz
);
CREATE UNIQUE INDEX ux_tag_name ON tag (lower(name));

CREATE TABLE contact_tag (
    contact_id uuid        NOT NULL REFERENCES contact (id) ON DELETE CASCADE,
    tag_id     uuid        NOT NULL REFERENCES tag (id) ON DELETE CASCADE,
    added_at   timestamptz NOT NULL,
    added_by   uuid        NOT NULL,
    PRIMARY KEY (contact_id, tag_id)
);
CREATE INDEX ix_contact_tag_tag ON contact_tag (tag_id);

-- One timeline for contacts (later also lists and groups); append-only
CREATE TABLE audience_activity (
    id           uuid         NOT NULL PRIMARY KEY,
    subject_type varchar(10)  NOT NULL CHECK (subject_type IN ('CONTACT', 'LIST', 'GROUP')),
    subject_id   uuid         NOT NULL,
    type         varchar(40)  NOT NULL,
    occurred_at  timestamptz  NOT NULL,
    actor_id     uuid,
    actor_name   varchar(200),
    details      jsonb        NOT NULL DEFAULT '{}'::jsonb
);
CREATE INDEX ix_audience_activity_subject ON audience_activity (subject_type, subject_id, id DESC);
