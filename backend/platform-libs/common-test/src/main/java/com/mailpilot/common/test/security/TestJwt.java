package com.mailpilot.common.test.security;

import com.nimbusds.jose.JOSEException;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.RSASSASigner;
import com.nimbusds.jose.jwk.RSAKey;
import com.nimbusds.jose.jwk.gen.RSAKeyGenerator;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import java.time.Duration;
import java.time.Instant;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtValidators;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;

/**
 * Signed access tokens for tests, shaped like identity-service's. The signing key is generated once
 * per JVM; {@link TestJwtConfiguration} makes the service under test trust it.
 *
 * <pre>
 * String token = TestJwt.user().perms("audience.contact.view").sign();
 * mvc.perform(get("/api/v1/contacts").header("Authorization", "Bearer " + token));
 * </pre>
 */
public final class TestJwt {

    public static final String ISSUER = "mailpilot-test";

    private static final RSAKey KEY = generate();
    private static final RSAKey OTHER_KEY = generate();

    private TestJwt() {}

    public static JwtDecoder decoder() {
        try {
            NimbusJwtDecoder decoder =
                    NimbusJwtDecoder.withPublicKey(KEY.toRSAPublicKey()).build();
            decoder.setJwtValidator(JwtValidators.createDefaultWithIssuer(ISSUER));
            return decoder;
        } catch (JOSEException e) {
            throw new IllegalStateException(e);
        }
    }

    /** A signed-in user with no roles or permissions until added. */
    public static Builder user() {
        return new Builder();
    }

    /** Token builder; defaults: random user, 15 minutes valid, issuer {@link #ISSUER}, no permissions. */
    public static final class Builder {
        private final Map<String, Object> claims = new LinkedHashMap<>();
        private UUID user = UUID.randomUUID();
        private String issuer = ISSUER;
        private Instant expiresAt = Instant.now().plus(Duration.ofMinutes(15));
        private RSAKey signingKey = KEY;

        public Builder user(UUID userId) {
            this.user = userId;
            return this;
        }

        public Builder perms(String... permissions) {
            return claim("perms", List.of(permissions));
        }

        /** Limits permissions to the user's own records: {@code "campaign.campaign.view@OWN"}. */
        public Builder scopes(String... entries) {
            return claim("perm_scopes", List.of(entries));
        }

        public Builder name(String name) {
            return claim("name", name);
        }

        public Builder email(String email) {
            return claim("email", email);
        }

        public Builder roles(String... roles) {
            return claim("roles", List.of(roles));
        }

        public Builder claim(String name, Object value) {
            if (value == null) {
                claims.remove(name);
            } else {
                claims.put(name, value);
            }
            return this;
        }

        public Builder issuer(String issuer) {
            this.issuer = issuer;
            return this;
        }

        public Builder expired() {
            this.expiresAt = Instant.now().minus(Duration.ofMinutes(5));
            return this;
        }

        /** Signed with a key the service does not trust. */
        public Builder signedByStranger() {
            this.signingKey = OTHER_KEY;
            return this;
        }

        public UUID userId() {
            return user;
        }

        public String sign() {
            JWTClaimsSet.Builder set = new JWTClaimsSet.Builder()
                    .subject(user.toString())
                    .issuer(issuer)
                    .issueTime(Date.from(Instant.now().minusSeconds(5)))
                    .expirationTime(Date.from(expiresAt))
                    .jwtID(UUID.randomUUID().toString());
            claims.forEach(set::claim);
            try {
                SignedJWT jwt = new SignedJWT(
                        new JWSHeader.Builder(JWSAlgorithm.RS256)
                                .keyID(signingKey.getKeyID())
                                .build(),
                        set.build());
                jwt.sign(new RSASSASigner(signingKey));
                return jwt.serialize();
            } catch (JOSEException e) {
                throw new IllegalStateException(e);
            }
        }

        public String bearer() {
            return "Bearer " + sign();
        }
    }

    private static RSAKey generate() {
        try {
            return new RSAKeyGenerator(2048).keyID(UUID.randomUUID().toString()).generate();
        } catch (JOSEException e) {
            throw new IllegalStateException(e);
        }
    }
}
