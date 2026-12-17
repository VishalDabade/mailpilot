-- Templates part 3 (C-03): categories, sharing and each person's favorites.

-- A flat list shared by everyone; at most 50 (checked by the service). Deleted for good: its templates
-- stay, without a category.
CREATE TABLE template_category (
    id         uuid        NOT NULL PRIMARY KEY,
    name       varchar(60) NOT NULL,
    created_at timestamptz NOT NULL,
    created_by uuid        NOT NULL,
    updated_at timestamptz NOT NULL,
    updated_by uuid        NOT NULL,
    version    bigint      NOT NULL,
    deleted_at timestamptz
);
-- a name is used once, case ignored
CREATE UNIQUE INDEX ux_template_category_name ON template_category (lower(name));

-- At most one category per template. shared = false: only the person who made it (and a Super Admin) sees it.
ALTER TABLE email_template
    ADD COLUMN category_id uuid REFERENCES template_category (id) ON DELETE SET NULL,
    ADD COLUMN shared      boolean NOT NULL DEFAULT true;
CREATE INDEX ix_email_template_category ON email_template (category_id);

CREATE TABLE email_template_favorite (
    user_id      uuid        NOT NULL,
    template_id  uuid        NOT NULL REFERENCES email_template (id) ON DELETE CASCADE,
    favorited_at timestamptz NOT NULL,
    PRIMARY KEY (user_id, template_id)
);
CREATE INDEX ix_email_template_favorite_template ON email_template_favorite (template_id);
