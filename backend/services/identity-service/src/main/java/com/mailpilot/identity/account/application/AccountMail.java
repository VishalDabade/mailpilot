package com.mailpilot.identity.account.application;

import java.net.URI;
import java.time.Instant;

/**
 * Emails about a person's own account. Called only after the change is committed. Links contain a
 * one-time token: a credential, never to be logged or stored.
 */
public interface AccountMail {

    void invitation(String email, String name, URI link, Instant expiresAt);

    void passwordReset(String email, String name, URI link, Instant expiresAt);

    /** Tells the person their password changed, so they notice if it was not them. */
    void passwordChanged(String email, String name, Instant when);
}
