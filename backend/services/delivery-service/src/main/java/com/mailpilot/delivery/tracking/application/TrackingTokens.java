package com.mailpilot.delivery.tracking.application;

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
 * The signed part of open and click links (T-02): which email and, for a click, which of its links.
 * 16 bytes of the message id, 2 of the link number (65535 for the open image) and 12 of HMAC-SHA256, in
 * URL-safe Base64 (40 characters). A changed or made-up token is refused.
 */
public final class TrackingTokens {

    /** What a token names; {@code link} is null for the open image. */
    public record Tracked(UUID messageId, Integer link) {}

    private static final int OPEN = 0xFFFF;
    private static final int MAC_BYTES = 12;
    private static final Base64.Encoder ENC = Base64.getUrlEncoder().withoutPadding();
    private static final Base64.Decoder DEC = Base64.getUrlDecoder();

    private final byte[] key;

    public TrackingTokens(String secret) {
        if (secret == null || secret.length() < 16) {
            throw new IllegalArgumentException("The tracking secret needs at least 16 characters");
        }
        this.key = ("mailpilot-tracking:" + secret).getBytes(StandardCharsets.UTF_8);
    }

    public String open(UUID messageId) {
        return create(messageId, OPEN);
    }

    public String click(UUID messageId, int link) {
        if (link < 0 || link >= OPEN) {
            throw new IllegalArgumentException("link number out of range");
        }
        return create(messageId, link);
    }

    public Optional<Tracked> read(String token) {
        if (token == null || token.length() != 40) {
            return Optional.empty();
        }
        byte[] raw;
        try {
            raw = DEC.decode(token);
        } catch (IllegalArgumentException e) {
            return Optional.empty();
        }
        if (raw.length != 18 + MAC_BYTES) {
            return Optional.empty();
        }
        byte[] body = Arrays.copyOf(raw, 18);
        byte[] mac = Arrays.copyOfRange(raw, 18, raw.length);
        if (!MessageDigest.isEqual(mac, mac(body))) {
            return Optional.empty();
        }
        ByteBuffer b = ByteBuffer.wrap(body);
        UUID id = new UUID(b.getLong(), b.getLong());
        int link = b.getShort() & 0xFFFF;
        return Optional.of(new Tracked(id, link == OPEN ? null : link));
    }

    private String create(UUID messageId, int link) {
        ByteBuffer b = ByteBuffer.allocate(18 + MAC_BYTES);
        b.putLong(messageId.getMostSignificantBits()).putLong(messageId.getLeastSignificantBits());
        b.putShort((short) link);
        byte[] body = Arrays.copyOf(b.array(), 18);
        b.put(mac(body));
        return ENC.encodeToString(b.array());
    }

    private byte[] mac(byte[] body) {
        try {
            Mac m = Mac.getInstance("HmacSHA256");
            m.init(new SecretKeySpec(key, "HmacSHA256"));
            return Arrays.copyOf(m.doFinal(body), MAC_BYTES);
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException(e);
        }
    }
}
