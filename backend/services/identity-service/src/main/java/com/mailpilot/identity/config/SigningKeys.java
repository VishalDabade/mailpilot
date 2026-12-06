package com.mailpilot.identity.config;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.KeyFactory;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.interfaces.RSAPrivateKey;
import java.security.interfaces.RSAPublicKey;
import java.security.spec.PKCS8EncodedKeySpec;
import java.security.spec.X509EncodedKeySpec;
import java.util.Base64;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.io.Resource;

/** Loads the RS256 token signing key pair. */
public record SigningKeys(RSAPublicKey publicKey, RSAPrivateKey privateKey, String keyId) {

    private static final Logger log = LoggerFactory.getLogger(SigningKeys.class);

    public static SigningKeys load(IdentityProperties.Signing settings) {
        Resource privateLocation = settings.privateKeyLocation();
        Resource publicLocation = settings.publicKeyLocation();
        if (privateLocation == null || publicLocation == null) {
            if (!settings.allowEphemeral()) {
                throw new IllegalStateException("Token signing keys are not configured: set "
                        + "mailpilot.identity.signing.private-key-location and public-key-location.");
            }
            log.warn("Using an in-memory signing key: tokens become invalid on restart (tests only).");
            return ephemeral(settings.keyId());
        }
        try {
            KeyFactory rsa = KeyFactory.getInstance("RSA");
            RSAPrivateKey privateKey =
                    (RSAPrivateKey) rsa.generatePrivate(new PKCS8EncodedKeySpec(pem(privateLocation)));
            RSAPublicKey publicKey = (RSAPublicKey) rsa.generatePublic(new X509EncodedKeySpec(pem(publicLocation)));
            if (!publicKey.getModulus().equals(privateKey.getModulus())) {
                throw new IllegalStateException("The configured public and private signing keys do not match.");
            }
            return new SigningKeys(publicKey, privateKey, settings.keyId());
        } catch (IOException | GeneralSecurityException e) {
            throw new IllegalStateException("Cannot read the token signing keys", e);
        }
    }

    private static SigningKeys ephemeral(String keyId) {
        try {
            KeyPairGenerator generator = KeyPairGenerator.getInstance("RSA");
            generator.initialize(2048);
            KeyPair pair = generator.generateKeyPair();
            return new SigningKeys((RSAPublicKey) pair.getPublic(), (RSAPrivateKey) pair.getPrivate(), keyId);
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException(e);
        }
    }

    private static byte[] pem(Resource resource) throws IOException {
        try (InputStream in = resource.getInputStream()) {
            String body = new String(in.readAllBytes(), StandardCharsets.US_ASCII)
                    .replaceAll("-----(BEGIN|END) [A-Z ]+-----", "")
                    .replaceAll("\\s", "");
            return Base64.getDecoder().decode(body);
        }
    }
}
