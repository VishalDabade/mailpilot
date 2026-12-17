-- Segments (A-06): saved rules that pick contacts. A dynamic segment is worked out each time it is used;
-- a static one keeps the contacts that matched when its snapshot was taken.

CREATE TABLE segment (
    id          uuid         NOT NULL PRIMARY KEY,
    name        varchar(100) NOT NULL,
    description varchar(500),
    kind        varchar(10)  NOT NULL CHECK (kind IN ('DYNAMIC', 'STATIC')),
    -- the rules: {"match": "ALL"|"ANY", "conditions": [...]}, nested groups inside
    definition  jsonb        NOT NULL,
    snapshot_at timestamptz,
    owner_name  varchar(200) NOT NULL,
    created_at  timestamptz  NOT NULL,
    created_by  uuid         NOT NULL,
    updated_at  timestamptz  NOT NULL,
    updated_by  uuid         NOT NULL,
    version     bigint       NOT NULL,
    deleted_at  timestamptz,
    CHECK (kind = 'DYNAMIC' OR snapshot_at IS NOT NULL)
);
-- one segment per name, case ignored
CREATE UNIQUE INDEX ux_segment_name ON segment (lower(name));

-- the contacts of a static segment, as of its snapshot
CREATE TABLE segment_member (
    segment_id uuid        NOT NULL REFERENCES segment (id) ON DELETE CASCADE,
    contact_id uuid        NOT NULL REFERENCES contact (id) ON DELETE CASCADE,
    added_at   timestamptz NOT NULL,
    PRIMARY KEY (segment_id, contact_id)
);
CREATE INDEX ix_segment_member_contact ON segment_member (contact_id);

-- segments have a timeline too
ALTER TABLE audience_activity DROP CONSTRAINT audience_activity_subject_type_check;
ALTER TABLE audience_activity ADD CONSTRAINT audience_activity_subject_type_check
    CHECK (subject_type IN ('CONTACT', 'LIST', 'GROUP', 'SEGMENT'));
