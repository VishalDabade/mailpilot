package com.mailpilot.platform.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

@ConfigurationProperties("mailpilot.platform")
public record PlatformProperties(@DefaultValue DevSeed devSeed) {

    /** Local profile only: the demo company that identity-service's local seed belongs to. */
    public record DevSeed(@DefaultValue("false") boolean enabled) {}
}
