package com.mailpilot.common.crypto;

import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * Master keys held in configuration (development, tests, or a secret store mounted as config).
 * Rotation: add a new key, make it active, keep the old one until {@link EnvelopeEncryptor#needsRewrap}
 * reports no values left under it.
 */
public class LocalKeyEncryptionKeys implements KeyEncryptionKeys {

    private static final Pattern KEY_ID = Pattern.compile("[A-Za-z0-9_-]{1,32}");

    private final Map<String, byte[]> keys;
    private final String activeKeyId;

    /** @param base64Keys key id → base64 of a 32-byte AES key */
    public LocalKeyEncryptionKeys(Map<String, String> base64Keys, String activeKeyId) {
        if (base64Keys == null || base64Keys.isEmpty()) {
            throw new CryptoException("At least one master key is required");
        }
        Map<String, byte[]> decoded = new java.util.HashMap<>();
        base64Keys.forEach((id, value) -> {
            if (!KEY_ID.matcher(id).matches()) {
                throw new CryptoException("Invalid master key id: " + id);
            }
            byte[] key = Base64.getDecoder().decode(value.strip());
            if (key.length != AesGcm.KEY_BYTES) {
                throw new CryptoException("Master key " + id + " must be 32 bytes (base64 of 256 random bits)");
            }
            decoded.put(id, key);
        });
        if (!decoded.containsKey(activeKeyId)) {
            throw new CryptoException("Active master key " + activeKeyId + " is not configured");
        }
        this.keys = Map.copyOf(decoded);
        this.activeKeyId = activeKeyId;
    }

    @Override
    public Wrapped wrap(byte[] dataKey) {
        return new Wrapped(activeKeyId, AesGcm.encrypt(keys.get(activeKeyId), dataKey, aad(activeKeyId)));
    }

    @Override
    public byte[] unwrap(String keyId, byte[] wrappedKey) {
        byte[] kek = keys.get(keyId);
        if (kek == null) {
            throw new CryptoException("Unknown master key " + keyId);
        }
        return AesGcm.decrypt(kek, wrappedKey, aad(keyId));
    }

    @Override
    public String activeKeyId() {
        return activeKeyId;
    }

    private static byte[] aad(String keyId) {
        return ("mp-kek:" + keyId).getBytes(StandardCharsets.UTF_8);
    }
}
