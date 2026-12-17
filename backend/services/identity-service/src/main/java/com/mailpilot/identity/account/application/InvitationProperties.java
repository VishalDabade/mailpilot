package com.mailpilot.identity.account.application;

import java.net.URI;
import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * {@code mailpilot.identity.invitations.*}
 *
 * @param ttl how long an invitation link works (72 hours)
 * @param acceptUrl the set-password page of identity-service; the token is appended as {@code ?token=}
 * @param appUrl the web app: where people continue after setting or changing a password
 */
@ConfigurationProperties("mailpilot.identity.invitations")
public record InvitationProperties(
        @DefaultValue("72h") Duration ttl,
        @DefaultValue("http://localhost:9081/invite") URI acceptUrl,
        @DefaultValue("http://localhost:5173/") URI appUrl) {}
