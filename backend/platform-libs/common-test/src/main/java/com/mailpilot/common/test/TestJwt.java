package com.mailpilot.common.test;

import com.nimbusds.jose.JOSEException;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.RSASSASigner;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.NoSuchAlgorithmException;
import java.security.interfaces.RSAPublicKey;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.UUID;

/**
 * Signs test access tokens with a per-JVM RSA key that {@link TestSecurityConfiguration} trusts
 * (reference {@code TestJwt}). Claims follow the contract in plan section 9.2.
 */
public final class TestJwt {

    public static final String ISSUER = "http://localhost/test-issuer";

    private static final KeyPair KEYS = generate();

    private TestJwt() {}

    public static RSAPublicKey publicKey() {
        return (RSAPublicKey) KEYS.getPublic();
    }

    /** Starts a tenant user token with a random user id. */
    public static Builder tenantUser(UUID tenantId) {
        return new Builder(UUID.randomUUID(), "TENANT", tenantId);
    }

    /** A tenant user token for an existing user, for APIs that act on the caller's own account. */
    public static Builder tenantUser(UUID tenantId, UUID userId) {
        return new Builder(userId, "TENANT", tenantId);
    }

    public static Builder platformUser() {
        return platformUser(UUID.randomUUID());
    }

    public static Builder platformUser(UUID userId) {
        return new Builder(userId, "PLATFORM", null);
    }

    /** A MailPilot service acting for one company (user_type SERVICE), e.g. campaign-service sending. */
    public static Builder service(UUID tenantId) {
        return new Builder(UUID.randomUUID(), "SERVICE", tenantId);
    }

    public static final class Builder {
        private final UUID userId;
        private final String userType;
        private final UUID tenantId;
        private final List<String> perms = new ArrayList<>();
        private final List<String> scopes = new ArrayList<>();
        private final List<String> roles = new ArrayList<>();
        private final List<String> workspaces = new ArrayList<>();
        private Instant expiresAt = Instant.now().plusSeconds(900);
        private String plan;
        private List<String> features;
        private final java.util.Map<String, Object> extra = new java.util.LinkedHashMap<>();

        private Builder(UUID userId, String userType, UUID tenantId) {
            this.userId = userId;
            this.userType = userType;
            this.tenantId = tenantId;
        }

        public Builder perms(String... values) {
            perms.addAll(List.of(values));
            return this;
        }

        public Builder permScopes(String... values) {
            scopes.addAll(List.of(values));
            return this;
        }

        public Builder roles(String... values) {
            roles.addAll(List.of(values));
            return this;
        }

        public Builder workspaces(UUID... ids) {
            for (UUID id : ids) {
                workspaces.add(id.toString());
            }
            return this;
        }

        /** The company's plan claims ({@code plan}, {@code features}), as identity-service adds them. */
        public Builder plan(String code, String... featureCodes) {
            plan = code;
            features = List.of(featureCodes);
            return this;
        }

        /** Any other claim, e.g. {@code sid}. */
        public Builder claim(String name, Object value) {
            extra.put(name, value);
            return this;
        }

        public Builder expiresAt(Instant value) {
            expiresAt = value;
            return this;
        }

        public UUID userId() {
            return userId;
        }

        /** The signed token, ready for {@code Authorization: Bearer}. */
        public String sign() {
            JWTClaimsSet.Builder claims = new JWTClaimsSet.Builder()
                    .issuer(ISSUER)
                    .subject(userId.toString())
                    .jwtID(UUID.randomUUID().toString())
                    .issueTime(new Date())
                    .expirationTime(Date.from(expiresAt))
                    .claim("user_type", userType)
                    .claim("name", "Test User")
                    .claim("roles", roles)
                    .claim("perms", perms)
                    .claim("perm_scopes", scopes)
                    .claim("ws", workspaces);
            if (tenantId != null) {
                claims.claim("tenant_id", tenantId.toString());
            }
            extra.forEach(claims::claim);
            if (plan != null) {
                claims.claim("plan", plan);
                claims.claim("features", features);
            }
            try {
                SignedJWT jwt = new SignedJWT(new JWSHeader(JWSAlgorithm.RS256), claims.build());
                jwt.sign(new RSASSASigner(KEYS.getPrivate()));
                return jwt.serialize();
            } catch (JOSEException e) {
                throw new IllegalStateException(e);
            }
        }

        public String bearer() {
            return "Bearer " + sign();
        }
    }

    private static KeyPair generate() {
        try {
            KeyPairGenerator generator = KeyPairGenerator.getInstance("RSA");
            generator.initialize(2048);
            return generator.generateKeyPair();
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
