package com.mailpilot.delivery.bounce.application;

import com.mailpilot.delivery.bounce.application.MailboxReader.MailboxFailure;

/**
 * Access tokens from Microsoft Entra for reading Microsoft 365 mailboxes (app-only, OAuth 2.0 client
 * credentials). Tokens are reused until shortly before they expire.
 */
public interface MicrosoftTokens {

    /** What the token is for; a token for one is refused by the other. */
    enum Resource {
        IMAP("https://outlook.office365.com/.default"),
        GRAPH("https://graph.microsoft.com/.default");

        private final String scope;

        Resource(String scope) {
            this.scope = scope;
        }

        public String scope() {
            return scope;
        }
    }

    /**
     * @param tenant the Directory (tenant) id, or a domain such as contoso.onmicrosoft.com
     * @param clientId the Application (client) id
     * @param secret the client secret's value
     * @throws MailboxFailure Microsoft refused or could not be reached; the message says why, for people
     */
    String token(String tenant, String clientId, String secret, Resource resource) throws MailboxFailure;

    /**
     * Drops the kept token, so the next one is new. A token carries the permissions the app had when it was
     * made: after a refusal the old one would hide a permission granted since.
     */
    default void forget(String tenant, String clientId, String secret, Resource resource) {}
}
