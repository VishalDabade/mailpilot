package com.mailpilot.delivery.provider.domain;

/** How the connection is protected: none, upgraded with STARTTLS (usually port 587), or TLS from the start (465). */
public enum SmtpSecurity {
    NONE,
    STARTTLS,
    SSL
}
