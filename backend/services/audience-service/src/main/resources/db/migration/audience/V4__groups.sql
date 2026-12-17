-- Groups (Audience part 3): labelled audiences with a category, colour and status.

-- A time-ordered UUID (version 7), for rows the database writes in bulk, such as timeline entries for
-- thousands of contacts at once. Ids written by the application come from UuidV7 in common-web.
CREATE FUNCTION audience_uuid_v7() RETURNS uuid
    LANGUAGE sql VOLATILE PARALLEL SAFE AS
$$
SELECT encode(
           set_bit(
               set_bit(
                   overlay(uuid_send(gen_random_uuid())
                           PLACING substring(int8send(floor(extract(epoch FROM clock_timestamp()) * 1000)::bigint) FROM 3)
                           FROM 1 FOR 6),
                   52, 1),
               53, 1),
           'hex')::uuid
$$;

CREATE TABLE contact_group (
    id          uuid         NOT NULL PRIMARY KEY,
    name        varchar(100) NOT NULL,
    description varchar(500),
    category    varchar(60),
    color       varchar(20)  NOT NULL,
    status      varchar(10)  NOT NULL CHECK (status IN ('ACTIVE', 'INACTIVE')),
    owner_name  varchar(200) NOT NULL,
    created_at  timestamptz  NOT NULL,
    created_by  uuid         NOT NULL,
    updated_at  timestamptz  NOT NULL,
    updated_by  uuid         NOT NULL,
    version     bigint       NOT NULL,
    deleted_at  timestamptz
);
-- one live group per name, case ignored
CREATE UNIQUE INDEX ux_contact_group_name ON contact_group (lower(name)) WHERE deleted_at IS NULL;
CREATE INDEX ix_contact_group_category ON contact_group (lower(category)) WHERE deleted_at IS NULL;
CREATE INDEX ix_contact_group_deleted ON contact_group (deleted_at) WHERE deleted_at IS NOT NULL;

CREATE TABLE group_member (
    group_id   uuid        NOT NULL REFERENCES contact_group (id) ON DELETE CASCADE,
    contact_id uuid        NOT NULL REFERENCES contact (id) ON DELETE CASCADE,
    added_at   timestamptz NOT NULL,
    added_by   uuid        NOT NULL,
    source     varchar(10) NOT NULL CHECK (source IN ('MANUAL', 'LIST', 'COPY', 'MOVE', 'IMPORT', 'API')),
    PRIMARY KEY (group_id, contact_id)
);
CREATE INDEX ix_group_member_contact ON group_member (contact_id);
