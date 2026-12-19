package com.mailpilot.delivery.bounce.application;

import com.mailpilot.delivery.provider.domain.SmtpSecurity;
import java.time.Instant;
import java.util.List;

/** Reads new emails from a mailbox, read-only: nothing in it is marked, moved or deleted (T-01). */
public interface MailboxReader {

    /**
     * @param password the password, or with {@code xoauth2} a Microsoft access token
     * @param xoauth2 sign in with an OAuth 2.0 token (XOAUTH2) instead of a password
     */
    record Settings(
            String host,
            int port,
            SmtpSecurity security,
            String username,
            String password,
            String folder,
            boolean xoauth2) {

        public Settings(String host, int port, SmtpSecurity security, String username, String password, String folder) {
            this(host, port, security, username, password, folder, false);
        }
    }

    /**
     * One email: its IMAP UID, its bytes and when it arrived. {@code headersOnly}: it was too large to read
     * whole, so {@code raw} holds only its headers (enough to tell a reply, never a report).
     */
    record Fetched(long uid, byte[] raw, Instant receivedAt, boolean headersOnly) {
        public Fetched(long uid, byte[] raw, Instant receivedAt) {
            this(uid, raw, receivedAt, false);
        }
    }

    /**
     * @param uidValidity the folder's UIDVALIDITY now
     * @param lastUid the last UID read now (where the next read starts)
     * @param more there are more new emails than were read
     */
    record Batch(long uidValidity, long lastUid, List<Fetched> emails, boolean more) {}

    /** Could not connect, sign in or read; the message says why, in words for people. */
    class MailboxFailure extends Exception {
        public MailboxFailure(String message, Throwable cause) {
            super(message, cause);
        }
    }

    /**
     * The emails after {@code lastUid}, at most {@code max}. On a first read (no lastUid, or the folder was
     * renewed: another UIDVALIDITY) the emails of the last {@code firstDays} days.
     */
    Batch read(Settings s, Long uidValidity, Long lastUid, int max, int firstDays) throws MailboxFailure;
}
