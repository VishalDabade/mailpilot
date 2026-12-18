-- Each sending domain may send through its own email provider (for example nexvitait.com through
-- Hostinger, handt.ai through Microsoft 365); without one, the default provider is used. A provider used
-- by domains cannot be deleted (the application says which domains), the foreign key is the safety net.
ALTER TABLE sending_domain
    ADD COLUMN provider_id uuid REFERENCES email_provider (id) ON DELETE SET NULL;
CREATE INDEX ix_sending_domain_provider ON sending_domain (provider_id) WHERE provider_id IS NOT NULL;
