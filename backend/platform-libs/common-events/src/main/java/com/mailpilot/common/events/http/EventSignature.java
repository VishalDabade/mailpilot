package com.mailpilot.common.events.http;

import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.time.Duration;
import java.time.Instant;
import java.util.HexFormat;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

/**
 * HMAC-SHA256 over {@code <unix-seconds>.<body>}. The timestamp is signed too, so an old request
 * cannot be replayed with a fresh timestamp.
 */
public final class EventSignature {

    public static final String SOURCE_HEADER = "X-MailPilot-Source";
    public static final String TIMESTAMP_HEADER = "X-MailPilot-Timestamp";
    public static final String SIGNATURE_HEADER = "X-MailPilot-Signature";

    private EventSignature() {}

    public static String sign(String secret, long timestampSeconds, String body) {
        if (secret == null || secret.length() < 16) {
            throw new IllegalStateException("Event signing secrets must be at least 16 characters");
        }
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
            byte[] digest = mac.doFinal((timestampSeconds + "." + body).getBytes(StandardCharsets.UTF_8));
            return "sha256=" + HexFormat.of().formatHex(digest);
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("HMAC-SHA256 unavailable", e);
        }
    }

    /** Constant-time comparison; false for wrong signature, missing values or a stale timestamp. */
    public static boolean verify(
            String secret, String timestampHeader, String signatureHeader, String body, Instant now, Duration maxSkew) {
        if (secret == null || timestampHeader == null || signatureHeader == null) {
            return false;
        }
        long timestamp;
        try {
            timestamp = Long.parseLong(timestampHeader.trim());
        } catch (NumberFormatException e) {
            return false;
        }
        if (Math.abs(now.getEpochSecond() - timestamp) > maxSkew.toSeconds()) {
            return false;
        }
        byte[] expected = sign(secret, timestamp, body).getBytes(StandardCharsets.US_ASCII);
        return MessageDigest.isEqual(expected, signatureHeader.trim().getBytes(StandardCharsets.US_ASCII));
    }
}
