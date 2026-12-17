-- A configurable contact form: two more standard attributes (job title, state), and for every field of
-- the Add / Edit contact form whether it is shown, whether it is required, and its place. Built-in fields
-- are rows of contact_form_field; custom fields keep their settings on custom_field. Email is always
-- shown and required, so it has no row. Both tables share one order (position).

ALTER TABLE contact ADD COLUMN job_title varchar(100);
ALTER TABLE contact ADD COLUMN state varchar(100);

CREATE TABLE contact_form_field (
    field_key  varchar(20)  NOT NULL PRIMARY KEY
        CHECK (field_key IN ('firstName', 'lastName', 'phone', 'company', 'jobTitle', 'country', 'state', 'city',
                             'dateOfBirth')),
    shown      boolean      NOT NULL,
    required   boolean      NOT NULL,
    position   integer      NOT NULL,
    updated_at timestamptz  NOT NULL,
    updated_by uuid         NOT NULL,
    CHECK (shown OR NOT required)                   -- a hidden field cannot be required
);

-- The defaults: everything shown, only the first name required (email always is).
INSERT INTO contact_form_field (field_key, shown, required, position, updated_at, updated_by) VALUES
    ('firstName',   true, true,  1, now(), '00000000-0000-0000-0000-000000000001'),
    ('lastName',    true, false, 2, now(), '00000000-0000-0000-0000-000000000001'),
    ('phone',       true, false, 3, now(), '00000000-0000-0000-0000-000000000001'),
    ('company',     true, false, 4, now(), '00000000-0000-0000-0000-000000000001'),
    ('jobTitle',    true, false, 5, now(), '00000000-0000-0000-0000-000000000001'),
    ('country',     true, false, 6, now(), '00000000-0000-0000-0000-000000000001'),
    ('state',       true, false, 7, now(), '00000000-0000-0000-0000-000000000001'),
    ('city',        true, false, 8, now(), '00000000-0000-0000-0000-000000000001'),
    ('dateOfBirth', true, false, 9, now(), '00000000-0000-0000-0000-000000000001');

-- Custom fields come after the built-in ones, in their present order.
ALTER TABLE custom_field ADD COLUMN shown boolean NOT NULL DEFAULT true;
UPDATE custom_field SET position = position + 100;
ALTER TABLE custom_field ADD CONSTRAINT ck_custom_field_shown CHECK (shown OR NOT required);
