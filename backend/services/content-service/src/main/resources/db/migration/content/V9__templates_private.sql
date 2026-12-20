-- Templates made before per-user data isolation were all shared, because that was the default; nobody chose it.
-- They become private ("Only me") like new templates; their makers can share them again.
UPDATE email_template SET shared = false WHERE shared = true AND deleted_at IS NULL;
ALTER TABLE email_template ALTER COLUMN shared SET DEFAULT false;
