-- Email builder part 2 (C-02): reusable sections. A row saved from one email to add to others; each email
-- gets its own copy, so changing or deleting a saved section never changes emails that already use it.

CREATE TABLE email_section (
    id          uuid         NOT NULL PRIMARY KEY,
    name        varchar(200) NOT NULL,
    -- one <mj-section> as MJML
    mjml        text         NOT NULL,
    mjml_bytes  integer      NOT NULL,
    owner_name  varchar(200) NOT NULL,
    created_at  timestamptz  NOT NULL,
    created_by  uuid         NOT NULL,
    updated_at  timestamptz  NOT NULL,
    updated_by  uuid         NOT NULL,
    version     bigint       NOT NULL,
    deleted_at  timestamptz
);
CREATE INDEX ix_email_section_name ON email_section (lower(name), id);
