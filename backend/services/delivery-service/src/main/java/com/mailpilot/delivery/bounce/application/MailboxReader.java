package com.mailpilot.delivery.bounce.application;

import com.mailpilot.delivery.provider.domain.SmtpSecurity;
import java.time.Instant;
import java.util.List;

/** Reads new emails from a mailbox, read-only: nothing in it is marked, moved or deleted (T-01). */
public interface MailboxReader {

    record Settings(String host, int port, SmtpSecurity security, String username, String password, String folder) {}

    /** One email: its IMAP UID, its bytes (null when too large to be a report) and when it arrived. */
    record Fetched(long uid, byte[] raw, Instant receivedAt) {}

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
