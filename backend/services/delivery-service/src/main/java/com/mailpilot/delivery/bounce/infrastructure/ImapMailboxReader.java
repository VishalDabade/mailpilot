package com.mailpilot.delivery.bounce.infrastructure;

import com.mailpilot.delivery.bounce.application.MailboxReader;
import com.mailpilot.delivery.provider.domain.SmtpSecurity;
import jakarta.mail.AuthenticationFailedException;
import jakarta.mail.FetchProfile;
import jakarta.mail.Folder;
import jakarta.mail.Message;
import jakarta.mail.MessagingException;
import jakarta.mail.Session;
import jakarta.mail.Store;
import jakarta.mail.UIDFolder;
import jakarta.mail.internet.MimeMessage;
import jakarta.mail.search.ComparisonTerm;
import jakarta.mail.search.ReceivedDateTerm;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.Date;
import java.util.Enumeration;
import java.util.List;
import java.util.Properties;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * Reads a mailbox over IMAP with Jakarta Mail. The folder is opened read-only (EXAMINE), so reading marks
 * nothing as read. Of emails over {@link #MAX_BYTES} only the headers are read: reports are small, and a
 * large reply is shown with a note to open it in the mailbox.
 */
@Component
public class ImapMailboxReader implements MailboxReader {

    static final int MAX_BYTES = 2_000_000;

    private final Duration timeout;

    public ImapMailboxReader(@Value("${mailpilot.delivery.bounces.timeout:20s}") Duration timeout) {
        this.timeout = timeout;
    }

    @Override
    public Batch read(Settings s, Long uidValidity, Long lastUid, int max, int firstDays) throws MailboxFailure {
        String protocol = s.security() == SmtpSecurity.SSL ? "imaps" : "imap";
        Session session = Session.getInstance(properties(s, protocol));
        Store store = null;
        Folder folder = null;
        try {
            store = session.getStore(protocol);
            store.connect(s.host(), s.port(), s.username(), s.password());
            folder = store.getFolder(s.folder());
            if (!folder.exists()) {
                throw new MailboxFailure("There is no folder named " + s.folder() + " in this mailbox", null);
            }
            folder.open(Folder.READ_ONLY);
            UIDFolder uids = (UIDFolder) folder;
            long validity = uids.getUIDValidity();
            boolean first = lastUid == null || uidValidity == null || uidValidity != validity;
            Message[] found;
            if (first) {
                Date since = Date.from(Instant.now().minus(Duration.ofDays(firstDays)));
                found = folder.search(new ReceivedDateTerm(ComparisonTerm.GE, since));
            } else {
                found = uids.getMessagesByUID(lastUid + 1, UIDFolder.LASTUID);
            }
            FetchProfile fp = new FetchProfile();
            fp.add(UIDFolder.FetchProfileItem.UID);
            fp.add(FetchProfile.Item.SIZE);
            folder.fetch(found, fp);
            long from = first ? -1 : lastUid;
            List<Message> fresh = new ArrayList<>(Arrays.stream(found)
                    .filter(m -> uid(uids, m) > from) // IMAP gives the last email even when it is not new
                    .sorted(Comparator.comparingLong(m -> uid(uids, m)))
                    .toList());
            boolean more = fresh.size() > max;
            List<Message> now = more ? fresh.subList(0, max) : fresh;
            List<Fetched> out = new ArrayList<>();
            long last = first ? 0 : lastUid;
            for (Message m : now) {
                long uid = uids.getUID(m);
                out.add(fetched(m, uid));
                last = Math.max(last, uid);
            }
            if (first && !more) {
                // nothing read on a first look still starts after what is there now
                long next = uids.getUIDNext();
                last = Math.max(last, next > 0 ? next - 1 : last);
            }
            return new Batch(validity, last, out, more);
        } catch (AuthenticationFailedException e) {
            if (s.xoauth2()) {
                throw new MailboxFailure(
                        "Microsoft gave MailPilot a token, but the mailbox refused it. In Exchange Online the app needs"
                                + " access to this mailbox: register its service principal (New-ServicePrincipal) and"
                                + " give it FullAccess to the mailbox (Add-MailboxPermission). Check too that the"
                                + " username is the mailbox's address and that IMAP is on for it.",
                        e);
            }
            throw new MailboxFailure(
                    "The mailbox refused the sign-in. Check the username and password (Microsoft 365 and Gmail may"
                            + " need an app password, or do not allow IMAP sign-in with a password).",
                    e);
        } catch (MessagingException | IOException e) {
            throw new MailboxFailure("The mailbox could not be read: " + reason(e), e);
        } finally {
            close(folder, store);
        }
    }

    /** How to connect: server, timeouts, TLS and, for Microsoft 365, XOAUTH2. */
    private Properties properties(Settings s, String protocol) {
        Properties p = new Properties();
        String k = "mail." + protocol + ".";
        p.put(k + "host", s.host());
        p.put(k + "port", String.valueOf(s.port()));
        p.put(k + "connectiontimeout", String.valueOf(timeout.toMillis()));
        p.put(k + "timeout", String.valueOf(timeout.toMillis()));
        p.put(k + "writetimeout", String.valueOf(timeout.toMillis()));
        if (s.security() == SmtpSecurity.STARTTLS) {
            p.put(k + "starttls.enable", "true");
            p.put(k + "starttls.required", "true");
        }
        if (s.security() != SmtpSecurity.NONE) {
            p.put(k + "ssl.checkserveridentity", "true");
        }
        if (s.xoauth2()) {
            // Microsoft 365: the "password" is an access token, sent with SASL XOAUTH2
            p.put(k + "auth.mechanisms", "XOAUTH2");
        }
        return p;
    }

    /** The whole email, or only its headers when it is over {@link #MAX_BYTES}. */
    private static Fetched fetched(Message m, long uid) throws MessagingException, IOException {
        byte[] raw;
        boolean headersOnly = m.getSize() < 0 || m.getSize() > MAX_BYTES;
        if (headersOnly) {
            raw = headers(m);
        } else {
            ByteArrayOutputStream bytes = new ByteArrayOutputStream(Math.max(m.getSize(), 1024));
            m.writeTo(bytes);
            raw = bytes.toByteArray();
        }
        Date received = m.getReceivedDate();
        return new Fetched(uid, raw, received == null ? null : received.toInstant(), headersOnly);
    }

    /** Only the headers of an email too large to read whole. */
    private static byte[] headers(Message m) throws MessagingException {
        if (!(m instanceof MimeMessage mime)) {
            return null;
        }
        StringBuilder b = new StringBuilder();
        Enumeration<String> lines = mime.getAllHeaderLines();
        while (lines.hasMoreElements()) {
            b.append(lines.nextElement()).append("\r\n");
        }
        return b.append("\r\n").toString().getBytes(StandardCharsets.ISO_8859_1);
    }

    private static long uid(UIDFolder uids, Message m) {
        try {
            return uids.getUID(m);
        } catch (MessagingException e) {
            return -1;
        }
    }

    private static String reason(Exception e) {
        Throwable t = e;
        while (t.getCause() != null && t.getCause() != t) {
            t = t.getCause();
        }
        String m = t.getMessage() == null ? t.getClass().getSimpleName() : t.getMessage();
        return m.length() > 300 ? m.substring(0, 300) : m;
    }

    private static void close(Folder folder, Store store) {
        try {
            if (folder != null && folder.isOpen()) {
                folder.close(false);
            }
        } catch (MessagingException e) {
            // closing only
        }
        try {
            if (store != null) {
                store.close();
            }
        } catch (MessagingException e) {
            // closing only
        }
    }
}
