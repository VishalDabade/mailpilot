-- The media library (C-01): images for emails, kept on the server's local disk.

CREATE EXTENSION IF NOT EXISTS pg_trgm;

CREATE TABLE media_asset (
    id           uuid         NOT NULL PRIMARY KEY,
    name         varchar(200) NOT NULL,
    alt_text     varchar(500),
    content_type varchar(20)  NOT NULL
        CHECK (content_type IN ('image/jpeg', 'image/png', 'image/gif', 'image/webp')),
    -- storage keys (common-storage), never paths
    file_key     varchar(120) NOT NULL,
    thumb_key    varchar(120),
    size_bytes   bigint       NOT NULL,
    width        integer      NOT NULL,
    height       integer      NOT NULL,
    animated     boolean      NOT NULL DEFAULT false,
    sha256       varchar(64)  NOT NULL,
    -- the image a resized copy was made from
    resized_from uuid REFERENCES media_asset (id) ON DELETE SET NULL,
    owner_name   varchar(200) NOT NULL,
    created_at   timestamptz  NOT NULL,
    created_by   uuid         NOT NULL,
    updated_at   timestamptz  NOT NULL,
    updated_by   uuid         NOT NULL,
    version      bigint       NOT NULL,
    deleted_at   timestamptz
);
CREATE INDEX ix_media_asset_created ON media_asset (created_at DESC, id DESC) WHERE deleted_at IS NULL;
CREATE INDEX ix_media_asset_name ON media_asset USING gin (lower(name) gin_trgm_ops);
CREATE INDEX ix_media_asset_deleted ON media_asset (deleted_at) WHERE deleted_at IS NOT NULL;
