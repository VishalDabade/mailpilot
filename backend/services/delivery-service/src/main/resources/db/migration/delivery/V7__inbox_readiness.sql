-- Inbox readiness of sending domains: the DKIM selectors of email providers found by the last check (for
-- example selector1 of Microsoft 365), and a selector name typed for providers whose names differ per
-- account (Amazon SES, Mailgun).
ALTER TABLE sending_domain
    ADD COLUMN provider_dkim_found  varchar(500),
    ADD COLUMN dkim_custom_selector varchar(63);
