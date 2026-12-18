package com.mailpilot.delivery.provider.infrastructure;

import com.mailpilot.delivery.provider.application.MailGateway.DkimKey;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.Signature;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Locale;

/**
 * DKIM signing (RFC 6376): rsa-sha256 with relaxed/relaxed canonicalization, the form receivers check most
 * reliably. Works on the message exactly as it goes on the wire (CRLF line ends); the result is that
 * message with a DKIM-Signature header in front. JDK only, no library.
 */
final class DkimSigner {

    /** Signed when present: the headers receivers show or rely on. From is always signed. */
    static final List<String> HEADERS = List.of(
            "from",
            "to",
            "subject",
            "date",
            "message-id",
            "reply-to",
            "mime-version",
            "content-type",
            "list-unsubscribe",
            "list-unsubscribe-post");

    private DkimSigner() {}

    /** The message with line ends made CRLF and a DKIM-Signature header in front. */
    static byte[] sign(byte[] message, DkimKey key, Instant now) {
        String raw = crlf(new String(message, StandardCharsets.ISO_8859_1));
        int split = raw.indexOf("\r\n\r\n");
        String head = split < 0 ? raw + "\r\n" : raw.substring(0, split + 2);
        String body = split < 0 ? "" : raw.substring(split + 4);
        List<String[]> fields = fields(head);

        List<String> signed = new ArrayList<>();
        StringBuilder canonical = new StringBuilder();
        for (String name : HEADERS) {
            String[] field = last(fields, name);
            if (field != null) {
                signed.add(name);
                canonical.append(relaxedHeader(field[0], field[1])).append("\r\n");
            }
        }
        String tags = "v=1; a=rsa-sha256; c=relaxed/relaxed; d=" + key.domain() + "; s=" + key.selector() + "; t="
                + now.getEpochSecond() + "; h=" + String.join(":", signed) + "; bh=" + bodyHash(body) + "; b=";
        canonical.append(relaxedHeader("DKIM-Signature", " " + tags));
        try {
            Signature rsa = Signature.getInstance("SHA256withRSA");
            rsa.initSign(key.key());
            rsa.update(canonical.toString().getBytes(StandardCharsets.ISO_8859_1));
            String b = Base64.getEncoder().encodeToString(rsa.sign());
            ByteArrayOutputStream out = new ByteArrayOutputStream(raw.length() + 1024);
            out.writeBytes(("DKIM-Signature: " + tags + b + "\r\n").getBytes(StandardCharsets.ISO_8859_1));
            out.writeBytes(raw.getBytes(StandardCharsets.ISO_8859_1));
            return out.toByteArray();
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("The email could not be signed", e);
        }
    }

    /** Base64 SHA-256 of the relaxed body. */
    static String bodyHash(String body) {
        try {
            return Base64.getEncoder()
                    .encodeToString(MessageDigest.getInstance("SHA-256")
                            .digest(relaxedBody(body).getBytes(StandardCharsets.ISO_8859_1)));
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException(e);
        }
    }

    /** Relaxed body: whitespace runs to one space, none at line ends, no empty lines at the end. */
    static String relaxedBody(String body) {
        String[] lines = crlf(body).split("\r\n", -1);
        List<String> out = new ArrayList<>();
        for (String line : lines) {
            out.add(line.replaceAll("[ \t]+", " ").replaceAll(" +$", ""));
        }
        int end = out.size();
        while (end > 0 && out.get(end - 1).isEmpty()) {
            end--;
        }
        if (end == 0) {
            return "";
        }
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < end; i++) {
            sb.append(out.get(i)).append("\r\n");
        }
        return sb.toString();
    }

    /** Relaxed header: lower-case name, unfolded value, whitespace runs to one space, trimmed. */
    static String relaxedHeader(String name, String value) {
        String v = value.replace("\r\n", "").replaceAll("[ \t]+", " ").trim();
        return name.trim().toLowerCase(Locale.ROOT) + ":" + v;
    }

    /** Every header field as {name, value}, folded lines joined back. */
    static List<String[]> fields(String head) {
        List<String[]> out = new ArrayList<>();
        StringBuilder current = null;
        for (String line : head.split("\r\n")) {
            if (line.isEmpty()) {
                continue;
            }
            if ((line.startsWith(" ") || line.startsWith("\t")) && current != null) {
                current.append("\r\n").append(line);
            } else {
                if (current != null) {
                    out.add(split(current.toString()));
                }
                current = new StringBuilder(line);
            }
        }
        if (current != null) {
            out.add(split(current.toString()));
        }
        return out;
    }

    private static String[] split(String field) {
        int colon = field.indexOf(':');
        return colon < 0
                ? new String[] {field, ""}
                : new String[] {field.substring(0, colon), field.substring(colon + 1)};
    }

    /** The last field of a name (the one signed when a header appears twice). */
    private static String[] last(List<String[]> fields, String name) {
        String[] found = null;
        for (String[] f : fields) {
            if (f[0].trim().equalsIgnoreCase(name)) {
                found = f;
            }
        }
        return found;
    }

    /** Bare CR and LF become CRLF, as SMTP sends them. */
    static String crlf(String s) {
        return s.replace("\r\n", "\n").replace('\r', '\n').replace("\n", "\r\n");
    }
}
