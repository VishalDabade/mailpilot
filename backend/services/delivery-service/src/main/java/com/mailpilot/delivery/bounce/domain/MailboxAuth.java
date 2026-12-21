package com.mailpilot.delivery.bounce.domain;

/** How MailPilot signs in to a mailbox. */
public enum MailboxAuth {
    /** The mailbox's password (or an app password). */
    PASSWORD,
    /**
     * Microsoft 365 / Office 365: an app registered in Microsoft Entra (OAuth 2.0 client credentials) and an IMAP
     * sign-in with its token (XOAUTH2). The saved secret is the app's client secret.
     */
    MICROSOFT,
    /** Microsoft 365 through Microsoft Graph instead of IMAP: the same app sign-in, permission Mail.Read. */
    GRAPH;

    /** Signs in as an app registered in Microsoft Entra; the saved secret is its client secret. */
    public boolean viaMicrosoft() {
        return this != PASSWORD;
    }
}
