package com.mailpilot.delivery;

import java.nio.charset.StandardCharsets;
import java.security.KeyFactory;
import java.security.MessageDigest;
import java.security.PublicKey;
import java.security.Signature;
import java.security.spec.X509EncodedKeySpec;
import java.util.ArrayList;
import java.util.Base64;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * A small DKIM verifier for tests (relaxed/relaxed, rsa-sha256), written apart from the signer, the way a
 * receiver checks: the body hash, then the signature over the headers named in h=.
 */
public final class DkimVerifier {

    private DkimVerifier() {}

    /** The public key of a DKIM DNS record ({@code v=DKIM1; k=rsa; p=...}). */
    public static PublicKey keyOf(String record) throws Exception {
        String p = tags(record).get("p");
        return KeyFactory.getInstance("RSA")
                .generatePublic(new X509EncodedKeySpec(Base64.getDecoder().decode(p.replaceAll("\\s", ""))));
    }

    /** What the fake SMTP server kept (lines joined with LF, dot-stuffed) as the message on the wire. */
    public static String fromSmtpData(String data) {
        StringBuilder sb = new StringBuilder();
        for (String line : data.split("\n", -1)) {
            sb.append(line.startsWith("..") ? line.substring(1) : line).append("\r\n");
        }
        // the split adds one line end too many after the last line
        return sb.substring(0, sb.length() - 2);
    }

    public static Map<String, String> signatureTags(String message) {
        for (String[] h : headers(message.substring(0, message.indexOf("\r\n\r\n") + 2))) {
            if (h[0].equalsIgnoreCase("DKIM-Signature")) {
                return tags(h[1]);
            }
        }
        return Map.of();
    }

    public static boolean verify(String message, PublicKey key) throws Exception {
        int split = message.indexOf("\r\n\r\n");
        List<String[]> headers = headers(message.substring(0, split + 2));
        String body = message.substring(split + 4);
        String[] sig = null;
        for (String[] h : headers) {
            if (h[0].equalsIgnoreCase("DKIM-Signature")) {
                sig = h;
                break;
            }
        }
        if (sig == null) {
            return false;
        }
        Map<String, String> t = tags(sig[1]);
        String bh = Base64.getEncoder()
                .encodeToString(
                        MessageDigest.getInstance("SHA-256").digest(body(body).getBytes(StandardCharsets.ISO_8859_1)));
        if (!bh.equals(t.get("bh"))) {
            return false;
        }
        StringBuilder data = new StringBuilder();
        Map<String, Integer> used = new HashMap<>();
        for (String name : t.get("h").split(":")) {
            String n = name.trim().toLowerCase(Locale.ROOT);
            int skip = used.merge(n, 1, Integer::sum) - 1;
            int seen = 0;
            for (int i = headers.size() - 1; i >= 0; i--) {
                if (headers.get(i)[0].trim().equalsIgnoreCase(n)) {
                    if (seen++ == skip) {
                        data.append(header(headers.get(i))).append("\r\n");
                        break;
                    }
                }
            }
        }
        String withoutB = sig[1].replaceAll("(^|;)(\\s*)b=[^;]*", "$1$2b=");
        data.append(header(new String[] {sig[0], withoutB}));
        Signature rsa = Signature.getInstance("SHA256withRSA");
        rsa.initVerify(key);
        rsa.update(data.toString().getBytes(StandardCharsets.ISO_8859_1));
        return rsa.verify(Base64.getDecoder().decode(t.get("b").replaceAll("\\s", "")));
    }

    private static String header(String[] h) {
        String value =
                h[1].replaceAll("\r\n(?=[ \t])", "").replaceAll("[ \t]+", " ").strip();
        return h[0].strip().toLowerCase(Locale.ROOT) + ":" + value;
    }

    private static String body(String body) {
        List<String> lines = new ArrayList<>();
        for (String line : body.split("\r\n", -1)) {
            lines.add(line.replaceAll("[ \t]+", " ").replaceAll(" $", ""));
        }
        while (!lines.isEmpty() && lines.get(lines.size() - 1).isEmpty()) {
            lines.remove(lines.size() - 1);
        }
        return lines.isEmpty() ? "" : String.join("\r\n", lines) + "\r\n";
    }

    private static List<String[]> headers(String head) {
        List<String[]> out = new ArrayList<>();
        for (String field : head.split("\r\n(?![ \t])")) {
            if (!field.isEmpty()) {
                int c = field.indexOf(':');
                out.add(new String[] {field.substring(0, c), field.substring(c + 1)});
            }
        }
        return out;
    }

    private static Map<String, String> tags(String value) {
        Map<String, String> out = new LinkedHashMap<>();
        for (String part : value.replaceAll("\r\n", "").split(";")) {
            int eq = part.indexOf('=');
            if (eq > 0) {
                out.put(part.substring(0, eq).trim(), part.substring(eq + 1).trim());
            }
        }
        return out;
    }
}
