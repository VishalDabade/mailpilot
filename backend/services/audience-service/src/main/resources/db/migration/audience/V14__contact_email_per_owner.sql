-- A contact's address is unique per owner (created_by), no longer across the company: people limited to their
-- own contacts (OWN scope) may add an address someone else already has, so another person's contacts are never
-- revealed. People who see every contact (ALL) still keep addresses unique across the company (checked by the
-- service). Sending, the recipient count and preview take each address once; suppression is by address already.
DROP INDEX IF EXISTS ux_contact_email;
CREATE UNIQUE INDEX ux_contact_email ON contact (created_by, lower(email)) WHERE deleted_at IS NULL;
CREATE INDEX IF NOT EXISTS ix_contact_email ON contact (lower(email)) WHERE deleted_at IS NULL;
