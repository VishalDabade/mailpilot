package com.mailpilot.delivery.reply.application;

import jakarta.mail.Address;
import jakarta.mail.BodyPart;
import jakarta.mail.MessagingException;
import jakarta.mail.Multipart;
import jakarta.mail.Part;
import jakarta.mail.Session;
import jakarta.mail.internet.InternetAddress;
import jakarta.mail.internet.MimeMessage;
import jakarta.mail.internet.MimeUtility;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.UnsupportedEncodingException;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Properties;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Reads an email from a mailbox as a possible reply: who sent it, what it answers (the MailPilot emails named
 * in In-Reply-To and References), its text, HTML and attachment names, and whether it was sent automatically
 * (out of office). Bodies are cut to {@link #MAX_TEXT} and {@link #MAX_HTML} characters.
 */
public final class ReplyParser {

    static final int MAX_TEXT = 200_000;
    static final int MAX_HTML = 1_000_000;
    static final int MAX_ATTACHMENTS = 50;
    static final int SNIPPET = 200;
    static final int MAX_ADDRESSES = 100;

    /** An attachment's name and size in bytes (-1 when unknown); the file itself is not kept. */
    public record Attachment(String name, long size) {}

    /**
     * @param answers MailPilot email ids named in In-Reply-To first, then References (latest first)
     * @param to the addresses in its To header; {@code cc}: in its Cc header
     * @param headerId the email's own Message-ID, or a stand-in made from its UID when it has none
     */
    public record Parsed(
            String headerId,
            List<UUID> answers,
            String fromEmail,
            String fromName,
            String subject,
            String text,
            String html,
            List<Attachment> attachments,
            boolean autoReply,
            boolean fromDaemon,
            List<String> to,
            List<String> cc) {

        /** A short preview: the first lines that are not quoted from the email answered. */
        public String snippet() {
            String source = text != null && !text.isBlank() ? text : html == null ? "" : plain(html);
            StringBuilder b = new StringBuilder();
            for (String line : source.split("\\R")) {
                String l = line.trim();
                if (l.startsWith(">")) {
                    continue;
                }
                if (QUOTE_START.matcher(l).find()) {
                    break;
                }
                if (!l.isEmpty()) {
                    b.append(b.isEmpty() ? "" : " ").append(l);
                }
                if (b.length() >= SNIPPET) {
                    break;
                }
            }
            String s = b.toString().replaceAll("\\s+", " ").trim();
            return s.length() > SNIPPET ? s.substring(0, SNIPPET - 1).trim() + "…" : s;
        }
    }

    private static final Session SESSION = Session.getInstance(new Properties());
    private static final Pattern OUR_ID =
            Pattern.compile("<([0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12})@[^>]+>");
    private static final Pattern ADDRESS = Pattern.compile("[^\\s@,;<>]+@[^\\s@,;<>]+");
    private static final Pattern DAEMON = Pattern.compile("(?i)^(mailer-daemon|postmaster)@");
    /** "On Mon, … wrote:" and Outlook's "From: … Sent: …" start the quoted email. */
    private static final Pattern QUOTE_START =
            Pattern.compile("(?i)^(on .{4,200} wrote:|-{2,} ?original message ?-{2,}|from: .+@.+|_{10,})$");

    private ReplyParser() {}

    public static Optional<Parsed> parse(byte[] raw, long uid) {
        if (raw == null || raw.length == 0) {
            return Optional.empty();
        }
        try {
            MimeMessage m = new MimeMessage(SESSION, new ByteArrayInputStream(raw));
            Address[] from = m.getFrom();
            if (from == null || from.length == 0 || !(from[0] instanceof InternetAddress sender)) {
                return Optional.empty();
            }
            String email = sender.getAddress() == null
                    ? ""
                    : sender.getAddress().trim().toLowerCase(Locale.ROOT);
            if (email.isEmpty() || !email.contains("@") || email.length() > 320) {
                return Optional.empty();
            }
            Set<UUID> answers = new LinkedHashSet<>();
            ids(m.getHeader("In-Reply-To", " "), answers, false);
            ids(m.getHeader("References", " "), answers, true);
            Body body = new Body();
            try {
                collect(m, body, 0);
            } catch (IOException | MessagingException e) {
                // headers only, or a broken body: keep what was read
            }
            String headerId = m.getMessageID();
            if (headerId == null || headerId.isBlank()) {
                headerId = "uid:" + uid + ":" + email;
            }
            return Optional.of(new Parsed(
                    cut(headerId.trim(), 300),
                    List.copyOf(answers),
                    email,
                    cut(name(sender), 200),
                    cut(decode(m.getSubject()), 500),
                    cut(body.text, MAX_TEXT),
                    cut(body.html, MAX_HTML),
                    List.copyOf(body.attachments),
                    automatic(m),
                    DAEMON.matcher(email).find(),
                    addresses(m.getHeader("To", ",")),
                    addresses(m.getHeader("Cc", ","))));
        } catch (MessagingException e) {
            return Optional.empty();
        }
    }

    /** The addresses in a To or Cc header; what is not an address is left out. */
    private static List<String> addresses(String header) {
        List<String> out = new ArrayList<>();
        if (header == null) {
            return out;
        }
        try {
            for (InternetAddress a : InternetAddress.parseHeader(header, false)) {
                String email = a.getAddress() == null ? "" : a.getAddress().trim();
                if (email.length() <= 320 && ADDRESS.matcher(email).matches() && out.size() < MAX_ADDRESSES) {
                    out.add(email);
                }
            }
        } catch (MessagingException e) {
            // a broken header: keep what was read
        }
        return out;
    }

    /** MailPilot email ids in a header; References lists the oldest first, so it is read backwards. */
    private static void ids(String header, Set<UUID> into, boolean latestLast) {
        if (header == null) {
            return;
        }
        List<UUID> found = new ArrayList<>();
        Matcher mm = OUR_ID.matcher(header);
        while (mm.find()) {
            try {
                found.add(UUID.fromString(mm.group(1)));
            } catch (IllegalArgumentException e) {
                // not one of ours
            }
        }
        if (latestLast) {
            java.util.Collections.reverse(found);
        }
        into.addAll(found);
    }

    private static boolean automatic(MimeMessage m) throws MessagingException {
        String auto = m.getHeader("Auto-Submitted", null);
        if (auto != null && !auto.trim().equalsIgnoreCase("no")) {
            return true;
        }
        if (m.getHeader("X-Autoreply", null) != null || m.getHeader("X-Autorespond", null) != null) {
            return true;
        }
        String precedence = m.getHeader("Precedence", null);
        if (precedence != null && precedence.toLowerCase(Locale.ROOT).matches(".*(auto_reply|bulk|junk).*")) {
            return true;
        }
        String subject = m.getSubject() == null ? "" : m.getSubject().toLowerCase(Locale.ROOT);
        return subject.startsWith("automatic reply")
                || subject.startsWith("out of office")
                || subject.startsWith("auto:");
    }

    private static final class Body {
        String text;
        String html;
        final List<Attachment> attachments = new ArrayList<>();
    }

    private static void collect(Part p, Body body, int depth) throws MessagingException, IOException {
        if (depth > 10) {
            return;
        }
        String disposition = p.getDisposition();
        String fileName = fileName(p);
        if (p.isMimeType("multipart/*")) {
            Object content = p.getContent();
            if (content instanceof Multipart mp) {
                for (int i = 0; i < mp.getCount(); i++) {
                    BodyPart part = mp.getBodyPart(i);
                    collect(part, body, depth + 1);
                }
            }
            return;
        }
        boolean attachment = Part.ATTACHMENT.equalsIgnoreCase(disposition) || fileName != null;
        if (!attachment && p.isMimeType("text/plain") && body.text == null) {
            body.text = text(p);
        } else if (!attachment && p.isMimeType("text/html") && body.html == null) {
            body.html = text(p);
        } else if (attachment && body.attachments.size() < MAX_ATTACHMENTS) {
            body.attachments.add(new Attachment(cut(fileName == null ? "attachment" : fileName, 200), size(p)));
        }
    }

    /**
     * The size of an attachment once decoded, roughly (base64 is a third larger); for one left in the mailbox,
     * the size there.
     */
    private static long size(Part p) throws MessagingException {
        String[] original = p.getHeader("X-MailPilot-Original-Size");
        if (original != null && original.length > 0) {
            try {
                return Long.parseLong(original[0].trim());
            } catch (NumberFormatException e) {
                return -1;
            }
        }
        return encodedSize(p, p.getSize());
    }

    private static long encodedSize(Part p, long size) throws MessagingException {
        if (size < 0) {
            return -1;
        }
        String[] encoding = p.getHeader("Content-Transfer-Encoding");
        return encoding != null && encoding.length > 0 && encoding[0].trim().equalsIgnoreCase("base64")
                ? size * 3 / 4
                : size;
    }

    private static String text(Part p) throws MessagingException, IOException {
        Object content = p.getContent();
        if (content instanceof String s) {
            return s;
        }
        if (content instanceof InputStream in) {
            try (in) {
                return new String(in.readNBytes(MAX_HTML), java.nio.charset.StandardCharsets.UTF_8);
            }
        }
        return null;
    }

    private static String fileName(Part p) {
        try {
            String n = p.getFileName();
            return n == null || n.isBlank() ? null : MimeUtility.decodeText(n).replaceAll("\\p{Cntrl}", "");
        } catch (MessagingException | UnsupportedEncodingException e) {
            return "attachment";
        }
    }

    private static String name(InternetAddress a) {
        String n = a.getPersonal();
        return n == null || n.isBlank() ? null : n.replaceAll("\\p{Cntrl}", "").trim();
    }

    private static String decode(String s) {
        if (s == null) {
            return null;
        }
        try {
            return MimeUtility.decodeText(s).replaceAll("\\p{Cntrl}", " ").trim();
        } catch (UnsupportedEncodingException e) {
            return s.trim();
        }
    }

    /** Text of an HTML body for a preview: tags, styles and scripts dropped. */
    static String plain(String html) {
        return html.replaceAll("(?is)<(style|script|head)[^>]*>.*?</\\1>", " ")
                .replaceAll("(?i)<br\\s*/?>|</p>|</div>|</tr>", "\n")
                .replaceAll("<[^>]+>", " ")
                .replace("&nbsp;", " ")
                .replace("&amp;", "&")
                .replace("&lt;", "<")
                .replace("&gt;", ">")
                .replace("&quot;", "\"")
                .replace("&#39;", "'");
    }

    private static String cut(String s, int max) {
        if (s == null) {
            return null;
        }
        return s.length() <= max ? s : s.substring(0, max);
    }
}
