-- Sending rules (D-01 follow-up): whether senders need a verified domain is a setting, optional by default.
-- A sender may then be on a domain that is not added; it is linked when its domain is added later.

CREATE TABLE delivery_setting (
    id                      uuid        NOT NULL PRIMARY KEY,
    -- true: only senders on verified domains can be added and can send
    require_verified_domain boolean     NOT NULL DEFAULT false,
    created_at              timestamptz NOT NULL,
    created_by              uuid        NOT NULL,
    updated_at              timestamptz NOT NULL,
    updated_by              uuid        NOT NULL,
    version                 bigint      NOT NULL,
    deleted_at              timestamptz
);

ALTER TABLE sender ALTER COLUMN domain_id DROP NOT NULL;
