package com.mailpilot.delivery.bounce.application;

import com.mailpilot.delivery.bounce.domain.BounceKind;
import jakarta.mail.BodyPart;
import jakarta.mail.MessagingException;
import jakarta.mail.Multipart;
import jakarta.mail.Part;
import jakarta.mail.Session;
import jakarta.mail.internet.ContentType;
import jakarta.mail.internet.MimeMessage;
import jakarta.mail.internet.MimeUtility;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Properties;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Reads an email from a bounce mailbox (T-01) and says whether it is a bounce or a spam complaint, about
 * whom, and which MailPilot email it is about. Understands delivery status notifications (RFC 3464) and
 * abuse reports (ARF, RFC 5965), and, for servers that send neither, "Undeliverable" emails that quote one
 * of MailPilot's emails. Anything else (people's mail, out-of-office replies, delay warnings) is not a report.
 */
public final class ReportParser {

    public enum Type {
        BOUNCE,
        COMPLAINT
    }

    /** One address the report is about. {@code kind} null: the address was not refused (delayed, delivered). */
    public record Recipient(String email, String status, String diagnostic, BounceKind kind) {}

    /**
     * @param reportId the report's own Message-ID (or null)
     * @param messageId the MailPilot email it is about ({@code X-MailPilot-Message}), or null when unknown
     */
    public record Report(Type type, String reportId, List<Recipient> recipients, UUID messageId) {}

    static final int MAX_BYTES = 2_000_000;

    private static final Pattern OUR_HEADER = Pattern.compile(
            "(?im)^X-MailPilot-Message:\\s*([0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12})");
    private static final Pattern OUR_MESSAGE_ID =
            Pattern.compile("(?im)^Message-ID:\\s*<([0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12})@");
    private static final Pattern BOUNCE_SUBJECT =
            Pattern.compile("(?i)undeliver|delivery status notification|delivery failure|failure notice|returned mail"
                    + "|mail delivery (failed|subsystem)|could not be delivered|delivery has failed"
                    + "|message not delivered|non.?delivery");
    private static final Pattern DAEMON = Pattern.compile("(?i)mailer-daemon|postmaster|mail delivery");
    private static final Pattern ADDRESS = Pattern.compile("[^\\s<>\"';:(),]+@[A-Za-z0-9-]+(?:\\.[A-Za-z0-9-]+)+");
    private static final Pattern CODE_LINE = Pattern.compile("(?m)^.*\\b[45]\\d\\d\\b.*$");
    private static final Session SESSION = Session.getInstance(new Properties());

    private ReportParser() {}

    public static Optional<Report> parse(byte[] raw) {
        if (raw == null || raw.length == 0 || raw.length > MAX_BYTES) {
            return Optional.empty();
        }
        try {
            MimeMessage m = new MimeMessage(SESSION, new ByteArrayInputStream(raw));
            String reportId = m.getMessageID();
            Map<String, String> parts = new LinkedHashMap<>();
            collect(m, parts, 0);
            String all = new String(raw, StandardCharsets.ISO_8859_1) + "\n" + String.join("\n", parts.values());
            UUID ours = ours(all);
            ContentType type = new ContentType(m.getContentType());
            String reportType = type.getParameter("report-type");
            if (type.match("multipart/report") && reportType != null) {
                if (reportType.equalsIgnoreCase("delivery-status")) {
                    String dsn = parts.get("message/delivery-status");
                    if (dsn == null) {
                        dsn = parts.get("message/global-delivery-status");
                    }
                    return dsn == null ? Optional.empty() : bounce(reportId, dsn, ours);
                }
                if (reportType.equalsIgnoreCase("feedback-report")) {
                    return complaint(reportId, parts, ours);
                }
            }
            return looseBounce(m, reportId, parts, ours);
        } catch (MessagingException | IOException | RuntimeException e) {
            return Optional.empty();
        }
    }

    // ---- RFC 3464

    private static Optional<Report> bounce(String reportId, String dsn, UUID ours) {
        List<Recipient> out = new ArrayList<>();
        String[] blocks = dsn.replace("\r\n", "\n").split("\n\\s*\n");
        // the first block is about the message; the others each about one recipient
        for (int i = 1; i < blocks.length; i++) {
            Map<String, String> f = fields(blocks[i]);
            String email = address(f.getOrDefault("final-recipient", f.get("original-recipient")));
            if (email == null) {
                continue;
            }
            String action = f.getOrDefault("action", "").trim().toLowerCase(Locale.ROOT);
            String status = f.getOrDefault("status", "").trim();
            String diagnostic = afterType(f.get("diagnostic-code"));
            boolean failed = action.equals("failed") || action.isEmpty() && status.startsWith("5");
            BounceKind kind = failed ? BounceClassifier.classify(status, diagnostic) : null;
            if (failed && kind == null) {
                kind = BounceKind.SOFT;
            }
            out.add(new Recipient(email, status.isEmpty() ? null : status, cut(diagnostic), kind));
        }
        if (out.stream().noneMatch(r -> r.kind() != null)) {
            return Optional.empty(); // delay warnings and delivery receipts
        }
        return Optional.of(new Report(Type.BOUNCE, reportId, out, ours));
    }

    // ---- RFC 5965

    private static Optional<Report> complaint(String reportId, Map<String, String> parts, UUID ours) {
        String feedback = parts.get("message/feedback-report");
        if (feedback == null) {
            return Optional.empty();
        }
        Map<String, String> f = fields(feedback);
        String feedbackType = f.getOrDefault("feedback-type", "abuse").trim().toLowerCase(Locale.ROOT);
        if (!feedbackType.equals("abuse") && !feedbackType.equals("fraud")) {
            return Optional.empty();
        }
        String email = address(f.get("original-rcpt-to"));
        if (email == null) {
            String original = parts.getOrDefault("message/rfc822", parts.get("text/rfc822-headers"));
            if (original != null) {
                email = address(fields(original.split("\\r?\\n\\r?\\n", 2)[0]).get("to"));
            }
        }
        if (email == null && ours == null) {
            return Optional.empty();
        }
        return Optional.of(new Report(
                Type.COMPLAINT,
                reportId,
                List.of(new Recipient(email, null, "Marked as spam (" + feedbackType + ")", BounceKind.COMPLAINT)),
                ours));
    }

    // ---- servers that send neither: only when they quote one of MailPilot's emails

    private static Optional<Report> looseBounce(MimeMessage m, String reportId, Map<String, String> parts, UUID ours)
            throws MessagingException {
        if (ours == null) {
            return Optional.empty();
        }
        String subject = m.getSubject() == null ? "" : m.getSubject();
        String from = m.getHeader("From", ",");
        if (!BOUNCE_SUBJECT.matcher(subject).find()
                && (from == null || !DAEMON.matcher(from).find())) {
            return Optional.empty();
        }
        String text = parts.getOrDefault("text/plain", String.join("\n", parts.values()));
        Matcher line = CODE_LINE.matcher(text);
        String diagnostic = line.find() ? line.group().trim() : null;
        BounceKind kind = BounceClassifier.classify(null, diagnostic == null ? text : diagnostic);
        if (kind == null) {
            return Optional.empty();
        }
        // whom it is about is known from MailPilot's own email; the address here is only a hint
        Matcher a = ADDRESS.matcher(diagnostic == null ? "" : diagnostic);
        String email = a.find() ? a.group().toLowerCase(Locale.ROOT) : null;
        return Optional.of(new Report(
                Type.BOUNCE,
                reportId,
                List.of(new Recipient(email, BounceClassifier.code(diagnostic), cut(diagnostic), kind)),
                ours));
    }

    // ---- helpers

    /** The text of each part by content type (the first of each), transfer encoding undone. */
    private static void collect(Part p, Map<String, String> out, int depth) throws MessagingException, IOException {
        if (depth > 6) {
            return;
        }
        ContentType type = new ContentType(p.getContentType());
        String base = type.getBaseType().toLowerCase(Locale.ROOT);
        if (base.startsWith("multipart/")) {
            Object content = p.getContent();
            if (content instanceof Multipart mp) {
                for (int i = 0; i < mp.getCount(); i++) {
                    BodyPart child = mp.getBodyPart(i);
                    collect(child, out, depth + 1);
                }
            }
            return;
        }
        if (base.startsWith("image/") || base.startsWith("audio/") || base.startsWith("video/")) {
            return;
        }
        String charset = type.getParameter("charset");
        try (InputStream in = p.getInputStream()) {
            byte[] bytes = in.readNBytes(MAX_BYTES);
            String text = new String(bytes, charset(charset));
            out.putIfAbsent(base, text);
        }
    }

    private static java.nio.charset.Charset charset(String name) {
        try {
            return name == null
                    ? StandardCharsets.ISO_8859_1
                    : java.nio.charset.Charset.forName(MimeUtility.javaCharset(name));
        } catch (IllegalArgumentException unknownCharset) {
            // reports come from any mail server: a charset Java does not know is read as Latin-1
            return StandardCharsets.ISO_8859_1;
        }
    }

    /** Header-style fields (lower-case names; folded lines joined; the first of each kept). */
    static Map<String, String> fields(String block) {
        Map<String, String> out = new LinkedHashMap<>();
        String last = null;
        for (String line : block.replace("\r\n", "\n").split("\n")) {
            if (!line.isEmpty() && Character.isWhitespace(line.charAt(0)) && last != null) {
                out.computeIfPresent(last, (k, v) -> v + " " + line.trim());
                continue;
            }
            int colon = line.indexOf(':');
            if (colon <= 0) {
                last = null;
                continue;
            }
            String name = line.substring(0, colon).trim().toLowerCase(Locale.ROOT);
            if (out.containsKey(name)) {
                last = null;
                continue;
            }
            out.put(name, line.substring(colon + 1).trim());
            last = name;
        }
        return out;
    }

    /** "rfc822; a@b.c" → "a@b.c" (lower case), or null. */
    static String address(String value) {
        if (value == null) {
            return null;
        }
        Matcher m = ADDRESS.matcher(afterType(value));
        return m.find() ? m.group().toLowerCase(Locale.ROOT) : null;
    }

    /** "smtp; 550 5.1.1 …" → "550 5.1.1 …". */
    private static String afterType(String value) {
        if (value == null) {
            return null;
        }
        int semi = value.indexOf(';');
        return (semi >= 0 && semi < 20 ? value.substring(semi + 1) : value).trim();
    }

    private static UUID ours(String text) {
        Matcher m = OUR_HEADER.matcher(text);
        if (!m.find()) {
            m = OUR_MESSAGE_ID.matcher(text);
            if (!m.find()) {
                return null;
            }
        }
        try {
            return UUID.fromString(m.group(1));
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    private static String cut(String s) {
        if (s == null) {
            return null;
        }
        String t = s.replaceAll("\\s+", " ").trim();
        return t.length() > 1000 ? t.substring(0, 1000) : t;
    }
}
