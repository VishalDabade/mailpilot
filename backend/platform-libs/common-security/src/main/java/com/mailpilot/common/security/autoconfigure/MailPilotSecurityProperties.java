package com.mailpilot.common.security.autoconfigure;

import java.util.List;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;
import org.springframework.core.io.Resource;

/**
 * {@code mailpilot.security.*}
 *
 * @param jwt how access tokens are verified
 * @param publicPaths paths reachable without a token (in addition to health/info/prometheus)
 * @param permitApiDocs whether /swagger-ui and /v3/api-docs are open (true locally, false in prod)
 */
@ConfigurationProperties("mailpilot.security")
public record MailPilotSecurityProperties(
        @DefaultValue Jwt jwt,
        @DefaultValue({}) List<String> publicPaths,
        @DefaultValue("true") boolean permitApiDocs) {

    /**
     * Exactly one key source must be set.
     *
     * @param issuer expected {@code iss}; tokens from anyone else are rejected
     * @param jwksUri identity-service's JWKS endpoint (shared environments)
     * @param publicKeyLocation PEM RSA public key, e.g. {@code file:../.tools/dev-keys/jwt-public.pem} (local)
     */
    public record Jwt(String issuer, String jwksUri, Resource publicKeyLocation) {}
}
