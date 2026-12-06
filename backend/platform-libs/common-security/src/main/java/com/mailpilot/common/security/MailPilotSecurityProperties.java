package com.mailpilot.common.security;

import java.util.List;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * {@code mailpilot.security.*} settings.
 *
 * @param publicPaths Ant-style paths that need no token (tracking, webhooks, health)
 * @param jwtIssuer expected {@code iss} claim; checked without contacting the issuer (use Spring's
 *     {@code issuer-uri} only when the issuer's discovery endpoint is reachable)
 */
@ConfigurationProperties("mailpilot.security")
public record MailPilotSecurityProperties(List<String> publicPaths, String jwtIssuer) {

    public MailPilotSecurityProperties {
        publicPaths = publicPaths == null ? List.of() : List.copyOf(publicPaths);
    }
}
