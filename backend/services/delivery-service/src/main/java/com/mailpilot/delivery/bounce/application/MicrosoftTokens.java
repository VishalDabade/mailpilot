package com.mailpilot.delivery.bounce.application;

import com.mailpilot.delivery.bounce.application.MailboxReader.MailboxFailure;

/**
 * Access tokens from Microsoft Entra for reading Microsoft 365 mailboxes over IMAP (app-only, OAuth 2.0 client
 * credentials, scope {@code https://outlook.office365.com/.default}). Tokens are reused until shortly before
 * they expire.
 */
public interface MicrosoftTokens {

    /**
     * @param tenant the Directory (tenant) id, or a domain such as contoso.onmicrosoft.com
     * @param clientId the Application (client) id
     * @param secret the client secret's value
     * @throws MailboxFailure Microsoft refused or could not be reached; the message says why, for people
     */
    String token(String tenant, String clientId, String secret) throws MailboxFailure;
}
