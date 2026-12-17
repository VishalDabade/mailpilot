package com.mailpilot.common.crypto;

/** Encryption, decryption or verification failed. The message never contains key material or plaintext. */
public class CryptoException extends RuntimeException {

    private static final long serialVersionUID = 1L;

    public CryptoException(String message) {
        super(message);
    }

    public CryptoException(String message, Throwable cause) {
        super(message, cause);
    }
}
