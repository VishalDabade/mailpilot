package com.mailpilot.identity.account.application;

import java.net.URI;
import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * {@code mailpilot.identity.password-reset.*}
 *
 * @param ttl how long a reset link works (1 hour)
 * @param resetUrl the choose-a-new-password page of identity-service; the token is appended as {@code ?token=}
 * @param minInterval at most one new link per account in this time (more requests are ignored silently)
 */
@ConfigurationProperties("mailpilot.identity.password-reset")
public record PasswordResetProperties(
        @DefaultValue("1h") Duration ttl,
        @DefaultValue("http://localhost:9081/reset-password") URI resetUrl,
        @DefaultValue("60s") Duration minInterval) {}
