-- Contact, list and group reports (T-03).
CREATE INDEX ix_audience_activity_email ON audience_activity (occurred_at, subject_id)
    WHERE subject_type = 'CONTACT' AND type IN ('EMAIL_OPENED', 'EMAIL_CLICKED');
CREATE INDEX ix_contact_status_change_to ON contact_status_change (to_status, changed_at);
CREATE INDEX ix_contact_created_all ON contact (created_at);
