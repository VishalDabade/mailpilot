package com.mailpilot.common.security.autoconfigure;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.KeyFactory;
import java.security.interfaces.RSAPublicKey;
import java.security.spec.X509EncodedKeySpec;
import java.util.Base64;
import org.springframework.core.io.Resource;

/** Reads a PEM ({@code -----BEGIN PUBLIC KEY-----}) RSA public key. */
final class PemKeys {

    private PemKeys() {}

    static RSAPublicKey readRsaPublicKey(Resource resource) {
        if (resource == null || !resource.exists()) {
            throw new IllegalStateException("JWT public key not found at " + resource
                    + ". Locally, create it with: java tools/dev-token/DevToken.java --init");
        }
        try (InputStream in = resource.getInputStream()) {
            return parse(new String(in.readAllBytes(), StandardCharsets.US_ASCII));
        } catch (IOException e) {
            throw new IllegalStateException("Cannot read JWT public key " + resource, e);
        }
    }

    static RSAPublicKey parse(String pem) {
        String base64 = pem.replace("-----BEGIN PUBLIC KEY-----", "")
                .replace("-----END PUBLIC KEY-----", "")
                .replaceAll("\\s", "");
        try {
            byte[] der = Base64.getDecoder().decode(base64);
            return (RSAPublicKey) KeyFactory.getInstance("RSA").generatePublic(new X509EncodedKeySpec(der));
        } catch (GeneralSecurityException | IllegalArgumentException e) {
            throw new IllegalStateException("Not a PEM RSA public key", e);
        }
    }
}
