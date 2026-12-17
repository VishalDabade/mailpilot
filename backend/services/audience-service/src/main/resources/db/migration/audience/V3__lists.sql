-- Lists (Audience part 2): subscription-style audiences, with who is in them and how they joined.

CREATE TABLE contact_list (
    id          uuid         NOT NULL PRIMARY KEY,
    name        varchar(100) NOT NULL,
    description varchar(500),
    owner_name  varchar(200) NOT NULL,
    created_at  timestamptz  NOT NULL,
    created_by  uuid         NOT NULL,
    updated_at  timestamptz  NOT NULL,
    updated_by  uuid         NOT NULL,
    version     bigint       NOT NULL,
    deleted_at  timestamptz
);
-- one live list per name, case ignored
CREATE UNIQUE INDEX ux_contact_list_name ON contact_list (lower(name)) WHERE deleted_at IS NULL;
CREATE INDEX ix_contact_list_deleted ON contact_list (deleted_at) WHERE deleted_at IS NOT NULL;

CREATE TABLE list_member (
    list_id    uuid        NOT NULL REFERENCES contact_list (id) ON DELETE CASCADE,
    contact_id uuid        NOT NULL REFERENCES contact (id) ON DELETE CASCADE,
    added_at   timestamptz NOT NULL,
    added_by   uuid        NOT NULL,
    source     varchar(10) NOT NULL CHECK (source IN ('MANUAL', 'MOVE', 'IMPORT', 'FORM', 'API')),
    PRIMARY KEY (list_id, contact_id)
);
CREATE INDEX ix_list_member_contact ON list_member (contact_id);
