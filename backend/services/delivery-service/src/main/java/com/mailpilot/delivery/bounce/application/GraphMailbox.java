package com.mailpilot.delivery.bounce.application;

import com.mailpilot.delivery.bounce.application.MailboxReader.Fetched;
import com.mailpilot.delivery.bounce.application.MailboxReader.MailboxFailure;
import java.util.List;

/** Reads new emails from a Microsoft 365 mailbox through Microsoft Graph, read-only (permission Mail.Read). */
public interface GraphMailbox {

    /**
     * @param token an app-only Microsoft Graph access token
     * @param address the mailbox's email address
     * @param folder INBOX, or the folder's name; folders inside others as Parent/Child
     */
    record Box(String token, String address, String folder) {}

    /**
     * @param cursor where the next read starts
     * @param more there are more new emails than were read
     */
    record Page(String cursor, List<Fetched> emails, boolean more) {}

    /** Whether the folder can be read; reads no email. */
    void check(Box box) throws MailboxFailure;

    /**
     * The emails that arrived in the folder since {@code cursor}, at most {@code max}. Without a cursor, or when
     * Microsoft no longer knows it, the emails of the last {@code firstDays} days.
     */
    Page read(Box box, String cursor, int max, int firstDays) throws MailboxFailure;
}
