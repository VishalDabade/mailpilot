package com.mailpilot.delivery.bounce.infrastructure;

import com.mailpilot.delivery.bounce.application.MailboxReader;
import com.mailpilot.delivery.provider.domain.SmtpSecurity;
import jakarta.mail.AuthenticationFailedException;
import jakarta.mail.FetchProfile;
import jakarta.mail.Folder;
import jakarta.mail.Header;
import jakarta.mail.Message;
import jakarta.mail.MessagingException;
import jakarta.mail.Multipart;
import jakarta.mail.Part;
import jakarta.mail.Session;
import jakarta.mail.Store;
import jakarta.mail.UIDFolder;
import jakarta.mail.internet.MimeBodyPart;
import jakarta.mail.internet.MimeMessage;
import jakarta.mail.internet.MimeMultipart;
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
 * nothing as read. Of emails over {@link #MAX_BYTES} only the headers, the text and HTML parts and the
 * attachments' names and sizes are read (see {@link #slim}): reports are small, and a large reply is shown
 * whole but for its attachments, which stay in the mailbox.
 */
@Component
public class ImapMailboxReader implements MailboxReader {

    static final int MAX_BYTES = 2_000_000;

    /** Header on an attachment left in the mailbox: its size once decoded, roughly, in bytes. */
    public static final String ORIGINAL_SIZE = "X-MailPilot-Original-Size";

    private static final int MAX_TEXT_PART = 1_000_000;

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

    /** The whole email, or a slim copy of it when it is over {@link #MAX_BYTES}. */
    private static Fetched fetched(Message m, long uid) throws MessagingException, IOException {
        byte[] raw;
        boolean headersOnly = m.getSize() < 0 || m.getSize() > MAX_BYTES;
        if (headersOnly) {
            raw = slim(m);
        } else {
            ByteArrayOutputStream bytes = new ByteArrayOutputStream(Math.max(m.getSize(), 1024));
            m.writeTo(bytes);
            raw = bytes.toByteArray();
        }
        Date received = m.getReceivedDate();
        return new Fetched(uid, raw, received == null ? null : received.toInstant(), headersOnly);
    }

    /**
     * An email too large to read whole, without its attachments: its headers, its first text and HTML parts
     * (each up to {@link #MAX_TEXT_PART}) and an empty part per attachment with its name and
     * {@link #ORIGINAL_SIZE}. IMAP sends only the parts asked for. Only the headers when that fails.
     */
    static byte[] slim(Message m) throws MessagingException {
        if (!(m instanceof MimeMessage source)) {
            return null;
        }
        try {
            MimeMessage copy = new MimeMessage((Session) null);
            Enumeration<Header> all = source.getAllHeaders();
            while (all.hasMoreElements()) {
                Header h = all.nextElement();
                String name = h.getName();
                if (!name.equalsIgnoreCase("Content-Type")
                        && !name.equalsIgnoreCase("Content-Transfer-Encoding")
                        && !name.equalsIgnoreCase("MIME-Version")) {
                    copy.addHeaderLine(name + ": " + h.getValue());
                }
            }
            MimeMultipart parts = new MimeMultipart("mixed");
            String[] found = new String[2];
            keep(source, parts, found, 0);
            copy.setContent(parts);
            copy.saveChanges();
            for (String id : source.getHeader("Message-ID") == null ? new String[0] : source.getHeader("Message-ID")) {
                copy.setHeader("Message-ID", id);
            }
            ByteArrayOutputStream bytes = new ByteArrayOutputStream();
            copy.writeTo(bytes);
            return bytes.toByteArray();
        } catch (MessagingException | IOException | RuntimeException e) {
            return headers(m);
        }
    }

    /** {@code found}: the text and HTML already kept. */
    private static void keep(Part p, MimeMultipart into, String[] found, int depth)
            throws MessagingException, IOException {
        if (depth > 10) {
            return;
        }
        if (p.isMimeType("multipart/*")) {
            if (p.getContent() instanceof Multipart mp) {
                for (int i = 0; i < mp.getCount(); i++) {
                    keep(mp.getBodyPart(i), into, found, depth + 1);
                }
            }
            return;
        }
        String fileName = p.getFileName();
        boolean attachment = Part.ATTACHMENT.equalsIgnoreCase(p.getDisposition()) || fileName != null;
        int slot = p.isMimeType("text/plain") ? 0 : p.isMimeType("text/html") ? 1 : -1;
        if (!attachment && slot >= 0 && found[slot] == null) {
            Object content = p.getContent();
            String text = content instanceof String str ? str : "";
            found[slot] = text.length() > MAX_TEXT_PART ? text.substring(0, MAX_TEXT_PART) : text;
            MimeBodyPart part = new MimeBodyPart();
            part.setText(found[slot], "UTF-8", slot == 0 ? "plain" : "html");
            into.addBodyPart(part);
        } else if (attachment) {
            MimeBodyPart stub = new MimeBodyPart();
            stub.setText("", "UTF-8");
            stub.setDisposition(Part.ATTACHMENT);
            stub.setFileName(fileName == null ? "attachment" : fileName);
            String[] encoding = p.getHeader("Content-Transfer-Encoding");
            long size = Math.max(p.getSize(), 0);
            boolean base64 = encoding != null && encoding.length > 0 && "base64".equalsIgnoreCase(encoding[0].trim());
            stub.setHeader(ORIGINAL_SIZE, Long.toString(base64 ? size * 3 / 4 : size));
            into.addBodyPart(stub);
        }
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
