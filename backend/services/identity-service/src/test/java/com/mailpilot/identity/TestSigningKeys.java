package com.mailpilot.identity;

import com.nimbusds.jose.jwk.RSAKey;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.interfaces.RSAPrivateKey;
import java.security.interfaces.RSAPublicKey;
import java.util.Base64;

/** A throw-away RSA key pair written as PEM files, so tests use the real key-loading path. */
final class TestSigningKeys {

    private static KeyPair pair;
    private static Path privatePem;
    private static Path publicPem;

    private TestSigningKeys() {}

    static synchronized String privateLocation() {
        create();
        return "file:" + privatePem.toAbsolutePath();
    }

    static synchronized String publicLocation() {
        create();
        return "file:" + publicPem.toAbsolutePath();
    }

    /** The same key identity-service signs with, to make tokens for API tests. */
    static synchronized RSAKey rsaKey() {
        create();
        return new RSAKey.Builder((RSAPublicKey) pair.getPublic())
                .privateKey((RSAPrivateKey) pair.getPrivate())
                .build();
    }

    private static void create() {
        if (pair != null) {
            return;
        }
        try {
            KeyPairGenerator gen = KeyPairGenerator.getInstance("RSA");
            gen.initialize(2048);
            pair = gen.generateKeyPair();
            privatePem = Files.createTempFile("identity-test-private", ".pem");
            publicPem = Files.createTempFile("identity-test-public", ".pem");
            privatePem.toFile().deleteOnExit();
            publicPem.toFile().deleteOnExit();
            Files.writeString(privatePem, pem("PRIVATE KEY", pair.getPrivate().getEncoded()));
            Files.writeString(publicPem, pem("PUBLIC KEY", pair.getPublic().getEncoded()));
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    private static String pem(String type, byte[] der) {
        return "-----BEGIN " + type + "-----\n"
                + Base64.getMimeEncoder(64, "\n".getBytes()).encodeToString(der)
                + "\n-----END " + type + "-----\n";
    }
}
