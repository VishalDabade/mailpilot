package com.mailpilot.common.crypto;

import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Base64;

/**
 * Field-level envelope encryption (plan 9.6) for ESP credentials, SMTP passwords, DKIM keys, TOTP
 * secrets, OAuth tokens and webhook secrets. Every value gets its own random data key; the data key is
 * wrapped by a master key from {@link KeyEncryptionKeys}.
 *
 * <p>The {@code context} is bound as associated data, so a value copied to another row or tenant does
 * not decrypt. Use something like {@code "esp_credential:" + tenantId + ":" + id}.
 *
 * <p>Stored form (ASCII, fits a VARCHAR/TEXT column): {@code v1.<masterKeyId>.<wrappedKey>.<ciphertext>}.
 */
public class EnvelopeEncryptor {

    private static final String VERSION = "v1";
    private static final Base64.Encoder B64 = Base64.getUrlEncoder().withoutPadding();
    private static final Base64.Decoder B64D = Base64.getUrlDecoder();

    private final KeyEncryptionKeys keys;

    public EnvelopeEncryptor(KeyEncryptionKeys keys) {
        this.keys = keys;
    }

    public String encrypt(String plaintext, String context) {
        return encrypt(plaintext.getBytes(StandardCharsets.UTF_8), context);
    }

    public String encrypt(byte[] plaintext, String context) {
        requireContext(context);
        byte[] dataKey = AesGcm.newKey();
        try {
            KeyEncryptionKeys.Wrapped wrapped = keys.wrap(dataKey);
            byte[] ct = AesGcm.encrypt(dataKey, plaintext, aad(context));
            return VERSION + "." + wrapped.keyId() + "." + B64.encodeToString(wrapped.wrappedKey()) + "."
                    + B64.encodeToString(ct);
        } finally {
            Arrays.fill(dataKey, (byte) 0);
        }
    }

    public String decryptToString(String stored, String context) {
        return new String(decrypt(stored, context), StandardCharsets.UTF_8);
    }

    public byte[] decrypt(String stored, String context) {
        requireContext(context);
        Parts parts = parse(stored);
        byte[] dataKey = keys.unwrap(parts.keyId(), parts.wrappedKey());
        try {
            return AesGcm.decrypt(dataKey, parts.ciphertext(), aad(context));
        } finally {
            Arrays.fill(dataKey, (byte) 0);
        }
    }

    /** True when the value is wrapped by a master key other than the active one (rotation job). */
    public boolean needsRewrap(String stored) {
        return !parse(stored).keyId().equals(keys.activeKeyId());
    }

    /** Re-encrypts under the active master key. */
    public String rewrap(String stored, String context) {
        return encrypt(decrypt(stored, context), context);
    }

    private record Parts(String keyId, byte[] wrappedKey, byte[] ciphertext) {}

    private static Parts parse(String stored) {
        String[] parts = stored == null ? new String[0] : stored.split("\\.");
        if (parts.length != 4 || !VERSION.equals(parts[0])) {
            throw new CryptoException("Not an encrypted value of a supported version");
        }
        try {
            return new Parts(parts[1], B64D.decode(parts[2]), B64D.decode(parts[3]));
        } catch (IllegalArgumentException e) {
            throw new CryptoException("Encrypted value is malformed", e);
        }
    }

    private static void requireContext(String context) {
        if (context == null || context.isBlank()) {
            throw new CryptoException("An encryption context is required");
        }
    }

    private static byte[] aad(String context) {
        return ("mp-field:" + context).getBytes(StandardCharsets.UTF_8);
    }
}
