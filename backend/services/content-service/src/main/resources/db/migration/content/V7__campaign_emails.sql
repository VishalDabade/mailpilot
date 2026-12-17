-- Campaign emails (D-03): a campaign's email is a template that belongs to it, edited in the same builder.
-- Such templates stay out of the template list, its categories and counts.
ALTER TABLE email_template ADD COLUMN campaign_id uuid;
CREATE INDEX ix_email_template_campaign ON email_template (campaign_id) WHERE campaign_id IS NOT NULL;
