package com.mailpilot.common.crypto;

import java.nio.ByteBuffer;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.util.Arrays;
import java.util.Base64;
import java.util.Map;
import java.util.Optional;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

/**
 * Compact signed tokens for tracking links, unsubscribe links and similar URLs (plan 9.7). The first
 * byte is the key version, so keys can rotate without breaking links already in inboxes.
 *
 * <p>Token: base64url( keyVersion(1) | payload | HMAC-SHA256(keyVersion | payload) truncated to 16 bytes ).
 * The payload is signed, not encrypted: never put personal data in it, only ids.
 */
public class TokenSigner {

    private static final int MAC_BYTES = 16;
    private static final int MAX_PAYLOAD = 512;
    private static final Base64.Encoder B64 = Base64.getUrlEncoder().withoutPadding();
    private static final Base64.Decoder B64D = Base64.getUrlDecoder();

    private final Map<Integer, byte[]> keys;
    private final int activeVersion;

    /** @param keys key version (0–255) → secret of at least 32 bytes */
    public TokenSigner(Map<Integer, byte[]> keys, int activeVersion) {
        keys.forEach((version, secret) -> {
            if (version < 0 || version > 255) {
                throw new CryptoException("Key version must fit in one byte");
            }
            if (secret.length < 32) {
                throw new CryptoException("Signing key " + version + " must be at least 32 bytes");
            }
        });
        if (!keys.containsKey(activeVersion)) {
            throw new CryptoException("Active signing key " + activeVersion + " is not configured");
        }
        this.keys = Map.copyOf(keys);
        this.activeVersion = activeVersion;
    }

    public String sign(byte[] payload) {
        if (payload.length > MAX_PAYLOAD) {
            throw new CryptoException("Token payload is too large");
        }
        ByteBuffer signed = ByteBuffer.allocate(1 + payload.length)
                .put((byte) activeVersion)
                .put(payload);
        byte[] mac = mac(keys.get(activeVersion), signed.array());
        return B64.encodeToString(ByteBuffer.allocate(signed.capacity() + MAC_BYTES)
                .put(signed.array())
                .put(mac, 0, MAC_BYTES)
                .array());
    }

    /** The payload if the token is intact and signed with a known key; empty otherwise (never throws on bad input). */
    public Optional<byte[]> verify(String token) {
        byte[] raw;
        try {
            raw = B64D.decode(token);
        } catch (IllegalArgumentException | NullPointerException e) {
            return Optional.empty();
        }
        if (raw.length < 1 + MAC_BYTES) {
            return Optional.empty();
        }
        byte[] key = keys.get(raw[0] & 0xFF);
        if (key == null) {
            return Optional.empty();
        }
        byte[] signed = Arrays.copyOfRange(raw, 0, raw.length - MAC_BYTES);
        byte[] expected = Arrays.copyOf(mac(key, signed), MAC_BYTES);
        byte[] actual = Arrays.copyOfRange(raw, raw.length - MAC_BYTES, raw.length);
        if (!MessageDigest.isEqual(expected, actual)) {
            return Optional.empty();
        }
        return Optional.of(Arrays.copyOfRange(signed, 1, signed.length));
    }

    private static byte[] mac(byte[] key, byte[] data) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(key, "HmacSHA256"));
            return mac.doFinal(data);
        } catch (GeneralSecurityException e) {
            throw new CryptoException("Signing failed", e);
        }
    }
}
