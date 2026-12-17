-- Pause, resume and cancel (D-06): a send can be PAUSED; emails a cancelled send never sent are CANCELLED.
ALTER TABLE send_job DROP CONSTRAINT send_job_status_check;
ALTER TABLE send_job ADD CONSTRAINT send_job_status_check
    CHECK (status IN ('WAITING', 'READY', 'SENDING', 'PAUSED', 'SENT', 'FAILED', 'CANCELLED'));
ALTER TABLE send_message DROP CONSTRAINT send_message_status_check;
ALTER TABLE send_message ADD CONSTRAINT send_message_status_check
    CHECK (status IN ('QUEUED', 'SENDING', 'SENT', 'DEFERRED', 'FAILED', 'BOUNCED', 'CANCELLED'));
