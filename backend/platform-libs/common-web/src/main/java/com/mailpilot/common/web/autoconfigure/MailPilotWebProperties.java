package com.mailpilot.common.web.autoconfigure;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/** {@code mailpilot.web.*} settings. */
@ConfigurationProperties("mailpilot.web")
public record MailPilotWebProperties(@DefaultValue("20") int defaultPageSize, @DefaultValue("200") int maxPageSize) {}
