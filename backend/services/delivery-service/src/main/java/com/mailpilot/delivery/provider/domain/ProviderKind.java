package com.mailpilot.delivery.provider.domain;

/** How campaigns reach the provider: any SMTP server, or Amazon SES through its SMTP interface. */
public enum ProviderKind {
    SMTP,
    AMAZON_SES
}
