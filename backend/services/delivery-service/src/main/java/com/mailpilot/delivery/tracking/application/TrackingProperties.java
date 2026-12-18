package com.mailpilot.delivery.tracking.application;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * {@code mailpilot.delivery.tracking.*} (T-02).
 *
 * @param baseUrl where open and click links start; that address must pass {@code /t/**} to the gateway and
 *     be reachable from the internet for real recipients
 * @param secret signs the links
 * @param geoipFile a MaxMind DB file (GeoLite2 City or DB-IP City Lite, .mmdb) for country and city; empty:
 *     no location
 * @param machineWindow opens and clicks this soon after sending are counted as machines (scanners, image
 *     proxies fetching on delivery)
 * @param maxPerMessage events kept per email (more are not recorded, the link still works)
 */
@ConfigurationProperties("mailpilot.delivery.tracking")
public record TrackingProperties(
        @DefaultValue("http://localhost:5173") String baseUrl,
        @DefaultValue("local-dev-tracking-link-secret") String secret,
        @DefaultValue("") String geoipFile,
        @DefaultValue("3s") Duration machineWindow,
        @DefaultValue("100") int maxPerMessage) {}
