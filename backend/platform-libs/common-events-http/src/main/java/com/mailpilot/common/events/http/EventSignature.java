package com.mailpilot.common.events.http;

import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.time.Duration;
import java.time.Instant;
import java.util.HexFormat;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

/** HMAC-SHA256 over {@code <unix seconds>.<body>}, hex encoded; the timestamp limits replays. */
public final class EventSignature {

    public static final String SOURCE_HEADER = "X-Event-Source";
    public static final String TIMESTAMP_HEADER = "X-Event-Timestamp";
    public static final String SIGNATURE_HEADER = "X-Event-Signature";

    static final int MIN_SECRET_LENGTH = 32;

    private EventSignature() {}

    public static String sign(String secret, long epochSeconds, String body) {
        if (secret == null || secret.length() < MIN_SECRET_LENGTH) {
            throw new IllegalStateException("Event signing secrets need at least " + MIN_SECRET_LENGTH + " characters");
        }
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
            byte[] digest = mac.doFinal((epochSeconds + "." + body).getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException(e);
        }
    }

    /** Constant-time check; false for a missing secret, a malformed or stale timestamp, or a mismatch. */
    public static boolean verify(
            String secret, String timestamp, String signature, String body, Instant now, Duration maxSkew) {
        if (secret == null || timestamp == null || signature == null || body == null) {
            return false;
        }
        long seconds;
        try {
            seconds = Long.parseLong(timestamp);
        } catch (NumberFormatException e) {
            return false;
        }
        if (Math.abs(now.getEpochSecond() - seconds) > maxSkew.toSeconds()) {
            return false;
        }
        String expected;
        try {
            expected = sign(secret, seconds, body);
        } catch (IllegalStateException e) {
            return false;
        }
        return MessageDigest.isEqual(
                expected.getBytes(StandardCharsets.US_ASCII), signature.getBytes(StandardCharsets.US_ASCII));
    }
}
