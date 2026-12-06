package com.mailpilot.common.crypto;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Base64;
import java.util.HexFormat;
import java.util.Locale;

/**
 * Hashing helpers (plan 9.6). Passwords are NOT hashed here: they use Spring Security's delegating
 * BCrypt encoder. These are for high-entropy secrets and for joining/logging without the raw value.
 */
public final class Hashing {

    private static final Base64.Encoder B64 = Base64.getUrlEncoder().withoutPadding();

    private Hashing() {}

    public static String sha256Hex(String value) {
        return HexFormat.of().formatHex(sha256(value.getBytes(StandardCharsets.UTF_8)));
    }

    public static byte[] sha256(byte[] value) {
        try {
            return MessageDigest.getInstance("SHA-256").digest(value);
        } catch (NoSuchAlgorithmException e) {
            throw new CryptoException("SHA-256 is not available", e);
        }
    }

    /** {@code sha256(lower(trim(email)))}: for logs and cross-service joins without the address. */
    public static String emailHash(String email) {
        return sha256Hex(email.strip().toLowerCase(Locale.ROOT));
    }

    /** A random, URL-safe secret (API keys, invitation and reset tokens). At least 16 bytes. */
    public static String randomToken(int bytes) {
        if (bytes < 16) {
            throw new IllegalArgumentException("Secrets need at least 128 bits");
        }
        byte[] b = new byte[bytes];
        AesGcm.RANDOM.nextBytes(b);
        return B64.encodeToString(b);
    }

    /** What is stored for a random secret: its SHA-256 (the secret itself is shown once and never stored). */
    public static String tokenHash(String token) {
        return sha256Hex(token);
    }

    /** {@code j***@example.com}: for logs and support views without an approved access grant. */
    public static String maskEmail(String email) {
        if (email == null) {
            return null;
        }
        int at = email.indexOf('@');
        if (at <= 0) {
            return "***";
        }
        return email.charAt(0) + "***" + email.substring(at);
    }
}
