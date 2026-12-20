-- Answers written in the full editor: several To addresses, Cc and Bcc, formatted text (cleaned HTML).
ALTER TABLE reply_answer ALTER COLUMN to_email TYPE text;
ALTER TABLE reply_answer ADD COLUMN cc_emails text;
ALTER TABLE reply_answer ADD COLUMN bcc_emails text;
ALTER TABLE reply_answer ADD COLUMN html_body text;
