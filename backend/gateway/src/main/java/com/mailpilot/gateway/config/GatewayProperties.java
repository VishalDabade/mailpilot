package com.mailpilot.gateway.config;

import java.time.Duration;
import java.util.List;
import java.util.Map;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;
import org.springframework.core.io.Resource;

/**
 * {@code mailpilot.gateway.*}
 *
 * @param routes path prefix → downstream base URL, e.g. {@code /api/v1/identity} → {@code http://localhost:9081}
 * @param allowedOrigins browser origins allowed by CORS
 * @param trustClientIdentityHeaders whether {@code X-User-Id} sent by a caller is kept.
 *     Always {@code false} outside tests: the gateway sets them from the validated token.
 * @param publicPaths API paths reachable without a token (everything else under /api/** needs one)
 * @param jwt how access tokens are verified
 * @param rateLimit request limits per caller
 */
@ConfigurationProperties("mailpilot.gateway")
public record GatewayProperties(
        Map<String, Route> routes,
        @DefaultValue("http://localhost:5173") List<String> allowedOrigins,
        @DefaultValue("false") boolean trustClientIdentityHeaders,
        @DefaultValue({}) List<String> publicPaths,
        @DefaultValue Jwt jwt,
        @DefaultValue RateLimit rateLimit) {

    public GatewayProperties {
        routes = routes == null ? Map.of() : Map.copyOf(routes);
        allowedOrigins = List.copyOf(allowedOrigins);
        publicPaths = List.copyOf(publicPaths);
    }

    /** One downstream service. */
    public record Route(String pathPrefix, String uri) {}

    /**
     * @param issuer expected {@code iss}
     * @param jwksUri identity-service JWKS endpoint (shared environments); wins over the PEM key
     * @param publicKeyLocation PEM RSA public key (local development)
     */
    public record Jwt(String issuer, String jwksUri, Resource publicKeyLocation) {}

    /**
     * @param requestsPerWindow allowed requests per caller per window
     * @param window window length
     * @param strictPaths public pages anyone can call (sign-in, password reset, unsubscribe): a second, stricter limit per address
     * @param strictRequestsPerWindow allowed requests per address per window on {@code strictPaths}
     */
    public record RateLimit(
            @DefaultValue("true") boolean enabled,
            @DefaultValue("300") int requestsPerWindow,
            @DefaultValue("60s") Duration window,
            @DefaultValue({"/api/v1/identity/public/", "/api/v1/public/"}) List<String> strictPaths,
            @DefaultValue("60") int strictRequestsPerWindow) {}
}
