package com.mailpilot.common.crypto;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.util.Arrays;
import java.util.Base64;
import java.util.Optional;
import java.util.UUID;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

/**
 * The token in each email's unsubscribe link (D-04): which contact, from which campaign, signed so it can
 * be neither guessed nor changed. delivery-service makes it, audience-service reads it; both are given the
 * same secret. Form: {@code base64url(contact id, campaign id).base64url(first 16 bytes of HMAC-SHA256)}.
 */
public final class UnsubscribeTokens {

    /** Who unsubscribes, and from which campaign's email. */
    public record Unsubscribe(UUID contactId, UUID campaignId) {}

    private static final Base64.Encoder ENC = Base64.getUrlEncoder().withoutPadding();
    private static final Base64.Decoder DEC = Base64.getUrlDecoder();
    private static final int MAC_BYTES = 16;

    private final SecretKeySpec key;

    public UnsubscribeTokens(String secret) {
        if (secret == null || secret.length() < 16) {
            throw new IllegalArgumentException("The unsubscribe link secret needs at least 16 characters");
        }
        this.key = new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256");
    }

    public String create(UUID contactId, UUID campaignId) {
        byte[] ids = ByteBuffer.allocate(32)
                .putLong(contactId.getMostSignificantBits())
                .putLong(contactId.getLeastSignificantBits())
                .putLong(campaignId.getMostSignificantBits())
                .putLong(campaignId.getLeastSignificantBits())
                .array();
        return ENC.encodeToString(ids) + "." + ENC.encodeToString(mac(ids));
    }

    /** Empty when the token is malformed or its signature does not match. */
    public Optional<Unsubscribe> read(String token) {
        if (token == null || token.length() > 200) {
            return Optional.empty();
        }
        int dot = token.indexOf('.');
        if (dot <= 0) {
            return Optional.empty();
        }
        try {
            byte[] ids = DEC.decode(token.substring(0, dot));
            byte[] given = DEC.decode(token.substring(dot + 1));
            if (ids.length != 32 || !MessageDigest.isEqual(mac(ids), given)) {
                return Optional.empty();
            }
            ByteBuffer b = ByteBuffer.wrap(ids);
            return Optional.of(new Unsubscribe(new UUID(b.getLong(), b.getLong()), new UUID(b.getLong(), b.getLong())));
        } catch (IllegalArgumentException e) {
            return Optional.empty();
        }
    }

    private byte[] mac(byte[] ids) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(key);
            return Arrays.copyOf(mac.doFinal(ids), MAC_BYTES);
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("HmacSHA256 is not available", e);
        }
    }
}
