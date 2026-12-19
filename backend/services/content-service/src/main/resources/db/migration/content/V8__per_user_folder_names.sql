-- User-level data isolation: each person names their own folders, so a folder name is used once per person and
-- parent folder (case ignored), not once for everybody. Someone limited to their own images never meets another
-- person's folder names.
DROP INDEX ux_media_folder_name;
CREATE UNIQUE INDEX ux_media_folder_name
    ON media_folder (created_by, coalesce(parent_id, '00000000-0000-0000-0000-000000000000'::uuid), lower(name));
