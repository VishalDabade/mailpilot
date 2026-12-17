package com.mailpilot.gateway;

import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.RSASSASigner;
import com.nimbusds.jose.jwk.RSAKey;
import com.nimbusds.jose.jwk.gen.RSAKeyGenerator;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.Base64;
import java.util.Date;
import java.util.UUID;

/**
 * Test tokens for the gateway (it cannot use common-test, which is servlet-based). The public key is
 * written as PEM so the gateway's real {@code public-key-location} path is exercised.
 */
final class GatewayTokens {

    static final String ISSUER = "http://localhost:9081";
    private static final RSAKey KEY = generate();
    private static final RSAKey STRANGER = generate();
    private static Path pem;

    private GatewayTokens() {}

    static synchronized String publicKeyLocation() {
        try {
            if (pem == null) {
                pem = Files.createTempFile("gateway-test-jwt", ".pem");
                pem.toFile().deleteOnExit();
                String body = Base64.getMimeEncoder(64, "\n".getBytes())
                        .encodeToString(KEY.toRSAPublicKey().getEncoded());
                Files.writeString(pem, "-----BEGIN PUBLIC KEY-----\n" + body + "\n-----END PUBLIC KEY-----\n");
            }
            return "file:" + pem.toAbsolutePath();
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    static String user(UUID user) {
        return sign(KEY, user, ISSUER, Instant.now().plusSeconds(600));
    }

    static String expired(UUID user) {
        return sign(KEY, user, ISSUER, Instant.now().minusSeconds(600));
    }

    static String forged(UUID user) {
        return sign(STRANGER, user, ISSUER, Instant.now().plusSeconds(600));
    }

    private static String sign(RSAKey key, UUID user, String issuer, Instant expires) {
        try {
            JWTClaimsSet claims = new JWTClaimsSet.Builder()
                    .subject(user.toString())
                    .issuer(issuer)
                    .issueTime(new Date())
                    .expirationTime(Date.from(expires))
                    .claim("name", "Test User")
                    .build();
            SignedJWT jwt = new SignedJWT(
                    new JWSHeader.Builder(JWSAlgorithm.RS256)
                            .keyID(key.getKeyID())
                            .build(),
                    claims);
            jwt.sign(new RSASSASigner(key));
            return "Bearer " + jwt.serialize();
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    private static RSAKey generate() {
        try {
            return new RSAKeyGenerator(2048).keyID(UUID.randomUUID().toString()).generate();
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }
}
