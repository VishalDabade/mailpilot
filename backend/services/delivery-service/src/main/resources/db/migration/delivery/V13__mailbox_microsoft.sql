-- Mailboxes can sign in with Microsoft (OAuth 2.0, app-only "client credentials") instead of a password:
-- Microsoft 365 / Office 365 no longer allows IMAP sign-in with a password. MailPilot asks Microsoft Entra for
-- a token with the app's tenant, client id and client secret, and signs in to IMAP with it (XOAUTH2).
-- With MICROSOFT, password_enc holds the app's client secret (encrypted the same way, never sent back).
ALTER TABLE bounce_mailbox ADD COLUMN auth_method varchar(10) NOT NULL DEFAULT 'PASSWORD'
    CHECK (auth_method IN ('PASSWORD', 'MICROSOFT'));
-- the Directory (tenant) id, or a domain such as contoso.onmicrosoft.com
ALTER TABLE bounce_mailbox ADD COLUMN ms_tenant varchar(100);
-- the Application (client) id of the app registered in Microsoft Entra
ALTER TABLE bounce_mailbox ADD COLUMN ms_client_id varchar(100);
