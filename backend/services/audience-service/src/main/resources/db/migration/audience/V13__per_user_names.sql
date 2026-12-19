-- User-level data isolation: each person names their own lists, groups and segments, so a name is used once per
-- person (case ignored), not once for everybody. Someone limited to their own records never meets another
-- person's names. Contacts stay unique by email for the whole company (one person, one contact, one consent).
DROP INDEX ux_contact_list_name;
CREATE UNIQUE INDEX ux_contact_list_name ON contact_list (created_by, lower(name)) WHERE deleted_at IS NULL;

DROP INDEX ux_contact_group_name;
CREATE UNIQUE INDEX ux_contact_group_name ON contact_group (created_by, lower(name)) WHERE deleted_at IS NULL;

DROP INDEX ux_segment_name;
CREATE UNIQUE INDEX ux_segment_name ON segment (created_by, lower(name));
