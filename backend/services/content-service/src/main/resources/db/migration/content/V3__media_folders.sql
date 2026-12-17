-- Media library part 2 (C-01): folders, and pins each person keeps for themselves.

CREATE TABLE media_folder (
    id         uuid         NOT NULL PRIMARY KEY,
    name       varchar(100) NOT NULL,
    -- null: at the top; at most 3 levels (checked by the service)
    parent_id  uuid REFERENCES media_folder (id),
    created_at timestamptz  NOT NULL,
    created_by uuid         NOT NULL,
    updated_at timestamptz  NOT NULL,
    updated_by uuid         NOT NULL,
    version    bigint       NOT NULL,
    deleted_at timestamptz,
    CHECK (parent_id IS NULL OR parent_id <> id)
);
-- a name is used once per parent folder, case ignored
CREATE UNIQUE INDEX ux_media_folder_name
    ON media_folder (coalesce(parent_id, '00000000-0000-0000-0000-000000000000'::uuid), lower(name));
CREATE INDEX ix_media_folder_parent ON media_folder (parent_id);

-- Deleted images keep their folder too, so a restored image goes back where it was.
ALTER TABLE media_asset ADD COLUMN folder_id uuid REFERENCES media_folder (id) ON DELETE SET NULL;
CREATE INDEX ix_media_asset_folder ON media_asset (folder_id, created_at DESC, id DESC) WHERE deleted_at IS NULL;

CREATE TABLE media_folder_pin (
    user_id   uuid        NOT NULL,
    folder_id uuid        NOT NULL REFERENCES media_folder (id) ON DELETE CASCADE,
    pinned_at timestamptz NOT NULL,
    PRIMARY KEY (user_id, folder_id)
);

CREATE TABLE media_asset_pin (
    user_id   uuid        NOT NULL,
    asset_id  uuid        NOT NULL REFERENCES media_asset (id) ON DELETE CASCADE,
    pinned_at timestamptz NOT NULL,
    PRIMARY KEY (user_id, asset_id)
);
CREATE INDEX ix_media_asset_pin_asset ON media_asset_pin (asset_id);
