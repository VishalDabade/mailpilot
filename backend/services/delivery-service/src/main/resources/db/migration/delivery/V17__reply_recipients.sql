-- Reply all: who else a reply was addressed to (addresses separated by commas; null: not read yet).
ALTER TABLE reply ADD COLUMN to_emails text;
ALTER TABLE reply ADD COLUMN cc_emails text;
-- read the last days of each mailbox once more, to fill these in for the replies already kept (a reply or a
-- bounce read twice is kept once)
UPDATE bounce_mailbox SET uid_validity = NULL, last_uid = NULL, graph_cursor = NULL;
