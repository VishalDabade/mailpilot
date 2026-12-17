package com.mailpilot.identity.authserver.infrastructure;

import com.nimbusds.jose.JOSEException;
import com.nimbusds.jose.jwk.RSAKey;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.KeyFactory;
import java.security.interfaces.RSAPrivateKey;
import java.security.interfaces.RSAPublicKey;
import java.security.spec.PKCS8EncodedKeySpec;
import java.security.spec.X509EncodedKeySpec;
import java.util.Base64;
import org.springframework.core.io.Resource;

/**
 * Loads the token signing key pair from PEM files. The key id is the RFC 7638 thumbprint, so it
 * changes automatically when the key is rotated. Rotation with overlap (old + new key in JWKS) is a
 * later story.
 */
final class SigningKeys {

    private SigningKeys() {}

    static RSAKey load(IdentityProperties.SigningKey config) {
        if (config == null || config.privateKeyLocation() == null || config.publicKeyLocation() == null) {
            throw new IllegalStateException(
                    "Set mailpilot.identity.signing-key.private-key-location and public-key-location");
        }
        RSAPublicKey publicKey = (RSAPublicKey) readKey(config.publicKeyLocation(), "PUBLIC KEY");
        RSAPrivateKey privateKey = (RSAPrivateKey) readKey(config.privateKeyLocation(), "PRIVATE KEY");
        try {
            RSAKey withoutId =
                    new RSAKey.Builder(publicKey).privateKey(privateKey).build();
            return new RSAKey.Builder(withoutId)
                    .keyID(withoutId.computeThumbprint().toString())
                    .build();
        } catch (JOSEException e) {
            throw new IllegalStateException("Cannot build signing key", e);
        }
    }

    private static Object readKey(Resource resource, String type) {
        if (!resource.exists()) {
            throw new IllegalStateException("Signing key not found at " + resource
                    + ". Locally, create it with: java tools/dev-token/DevToken.java --init");
        }
        try (InputStream in = resource.getInputStream()) {
            String base64 = new String(in.readAllBytes(), StandardCharsets.US_ASCII)
                    .replace("-----BEGIN " + type + "-----", "")
                    .replace("-----END " + type + "-----", "")
                    .replaceAll("\\s", "");
            byte[] der = Base64.getDecoder().decode(base64);
            KeyFactory rsa = KeyFactory.getInstance("RSA");
            return type.startsWith("PUBLIC")
                    ? rsa.generatePublic(new X509EncodedKeySpec(der))
                    : rsa.generatePrivate(new PKCS8EncodedKeySpec(der));
        } catch (IOException | GeneralSecurityException | IllegalArgumentException e) {
            throw new IllegalStateException("Cannot read " + type + " from " + resource, e);
        }
    }
}
