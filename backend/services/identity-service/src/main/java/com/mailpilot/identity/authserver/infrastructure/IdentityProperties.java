package com.mailpilot.identity.authserver.infrastructure;

import java.time.Duration;
import java.util.List;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;
import org.springframework.core.io.Resource;

/**
 * {@code mailpilot.identity.*}
 *
 * @param issuer token issuer URL; every service validates it (mailpilot.security.jwt.issuer)
 * @param accessTokenTtl lifetime of access tokens (15 minutes)
 * @param sessionMaxAge longest a sign-in session may live, however active (30 days); the idle limit
 *     is spring.session.timeout (8 hours)
 * @param signingKey RSA key pair in PEM files (local: the DevToken keys, so every service trusts them)
 * @param clients browser apps allowed to sign people in (public clients, PKCE required)
 * @param allowedOrigins origins allowed to call /oauth2/token and /userinfo from the browser
 * @param lockout wrong-password protection (5 attempts, 15 minutes)
 * @param bootstrap first-start accounts
 */
@ConfigurationProperties("mailpilot.identity")
public record IdentityProperties(
        String issuer,
        @DefaultValue("15m") Duration accessTokenTtl,
        @DefaultValue("30d") Duration sessionMaxAge,
        SigningKey signingKey,
        List<Client> clients,
        @DefaultValue("http://localhost:5173") List<String> allowedOrigins,
        @DefaultValue Lockout lockout,
        @DefaultValue Bootstrap bootstrap) {

    public IdentityProperties {
        clients = clients == null ? List.of() : List.copyOf(clients);
        allowedOrigins = List.copyOf(allowedOrigins);
    }

    public record SigningKey(Resource privateKeyLocation, Resource publicKeyLocation) {}

    public record Client(
            String clientId, String name, List<String> redirectUris, List<String> postLogoutRedirectUris) {}

    public record Lockout(@DefaultValue("5") int maxAttempts, @DefaultValue("15m") Duration duration) {}

    /**
     * @param enabled create the first Super Admin when there is no user yet
     * @param admin the first Super Admin; must change the password at the first sign-in
     */
    public record Bootstrap(@DefaultValue("false") boolean enabled, Admin admin) {}

    public record Admin(String email, String name, String password) {}
}
