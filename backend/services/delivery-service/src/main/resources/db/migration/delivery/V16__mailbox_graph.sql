-- Microsoft 365 mailboxes can be read through Microsoft Graph (GRAPH, application permission Mail.Read) as well as
-- over IMAP (MICROSOFT). Both use the same app sign-in (ms_tenant, ms_client_id, client secret in password_enc).
ALTER TABLE bounce_mailbox DROP CONSTRAINT bounce_mailbox_auth_method_check;
ALTER TABLE bounce_mailbox ADD CONSTRAINT bounce_mailbox_auth_method_check
    CHECK (auth_method IN ('PASSWORD', 'MICROSOFT', 'GRAPH'));
-- with GRAPH: where reading got to, the delta link Graph gave last (IMAP uses uid_validity and last_uid)
ALTER TABLE bounce_mailbox ADD COLUMN graph_cursor text;
