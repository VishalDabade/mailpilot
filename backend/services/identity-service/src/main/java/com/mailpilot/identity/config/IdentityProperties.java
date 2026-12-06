package com.mailpilot.identity.config;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.core.io.Resource;

/**
 * {@code mailpilot.identity.*}.
 *
 * @param issuer          {@code iss} of every token; also the base URL browsers use for /login and /oauth2/*
 * @param webOrigin       origin of the web app (redirect URIs, CORS)
 * @param accessTokenTtl  access token lifetime (short; the browser renews silently)
 */
@ConfigurationProperties("mailpilot.identity")
public record IdentityProperties(
        String issuer,
        Signing signing,
        Duration accessTokenTtl,
        String webOrigin,
        Lockout lockout,
        Duration sessionMaxAge,
        Duration emailVerificationTtl,
        Duration invitationTtl,
        Duration passwordResetTtl,
        BootstrapAdmin bootstrapAdmin,
        DevSeed devSeed,
        boolean mfaEnabled) {

    public IdentityProperties {
        signing = signing == null ? new Signing(null, null, null, null) : signing;
        accessTokenTtl = accessTokenTtl == null ? Duration.ofMinutes(10) : accessTokenTtl;
        lockout = lockout == null ? new Lockout(null, null) : lockout;
        sessionMaxAge = sessionMaxAge == null ? Duration.ofDays(30) : sessionMaxAge;
        emailVerificationTtl = emailVerificationTtl == null ? Duration.ofHours(24) : emailVerificationTtl;
        invitationTtl = invitationTtl == null ? Duration.ofDays(7) : invitationTtl;
        passwordResetTtl = passwordResetTtl == null ? Duration.ofHours(1) : passwordResetTtl;
        bootstrapAdmin = bootstrapAdmin == null ? new BootstrapAdmin(null, null) : bootstrapAdmin;
        devSeed = devSeed == null ? new DevSeed(null) : devSeed;
    }

    /**
     * RS256 signing key (PKCS#8 / X.509 PEM). Production: from the secret store; rotation publishes old
     * and new keys in the JWKS (plan 9.7).
     *
     * @param allowEphemeral tests only: generate an in-memory key when no files are configured
     */
    public record Signing(
            Resource privateKeyLocation, Resource publicKeyLocation, String keyId, Boolean allowEphemeral) {
        public Signing {
            keyId = keyId == null || keyId.isBlank() ? "mp-1" : keyId;
            allowEphemeral = allowEphemeral != null && allowEphemeral;
        }
    }

    public record Lockout(Integer maxAttempts, Duration duration) {
        public Lockout {
            maxAttempts = maxAttempts == null ? 5 : maxAttempts;
            duration = duration == null ? Duration.ofMinutes(15) : duration;
        }
    }

    /** First platform operator, created once when no user has this email. */
    public record BootstrapAdmin(String email, String password) {
        public boolean configured() {
            return email != null && !email.isBlank() && password != null && !password.isBlank();
        }
    }

    /** Local development: demo tenant owner and workspace. Never enabled outside the local profile. */
    public record DevSeed(Boolean enabled) {
        public DevSeed {
            enabled = enabled != null && enabled;
        }
    }
}
