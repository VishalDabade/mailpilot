-- F-06: the inviter is told once when an invitation runs out unused.
ALTER TABLE user_invitation ADD COLUMN expiry_notified_at timestamptz;

CREATE INDEX ix_user_invitation_unnotified_expiry ON user_invitation (expires_at)
    WHERE accepted_at IS NULL AND revoked_at IS NULL AND expiry_notified_at IS NULL;
