package com.mailpilot.gateway;

import java.util.List;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * {@code mailpilot.gateway.*} settings.
 *
 * @param publicPaths paths that need no token (tracking, webhooks, public pings)
 * @param rateLimit requests allowed per caller per window
 * @param jwtIssuer expected {@code iss} claim, checked locally
 * @param featureGates paths that need a plan feature (module 5.6)
 */
@ConfigurationProperties("mailpilot.gateway")
public record GatewayProperties(
        List<String> publicPaths, RateLimit rateLimit, String jwtIssuer, List<FeatureGate> featureGates) {

    public GatewayProperties {
        publicPaths = publicPaths == null ? List.of() : List.copyOf(publicPaths);
        rateLimit = rateLimit == null ? new RateLimit(300, 60) : rateLimit;
        featureGates = featureGates == null ? List.of() : List.copyOf(featureGates);
    }

    public record RateLimit(int requests, int windowSeconds) {}

    /** Requests matching {@code path} (Spring path pattern) need {@code feature} in the company's plan. */
    public record FeatureGate(String path, String feature) {}
}
