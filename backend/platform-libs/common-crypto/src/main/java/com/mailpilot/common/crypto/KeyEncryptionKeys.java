package com.mailpilot.common.crypto;

/**
 * Master keys (KEKs) that wrap per-value data keys. Production: an external key store where available (keys never
 * leave the KMS). Development and tests: {@link LocalKeyEncryptionKeys}.
 */
public interface KeyEncryptionKeys {

    /** A data key wrapped by the master key {@code keyId}. */
    record Wrapped(String keyId, byte[] wrappedKey) {}

    /** Wraps a data key with the current master key. */
    Wrapped wrap(byte[] dataKey);

    /** Unwraps a data key; {@code keyId} may be an older, rotated-out master key. */
    byte[] unwrap(String keyId, byte[] wrappedKey);

    /** Id of the master key new values are wrapped with. */
    String activeKeyId();
}
