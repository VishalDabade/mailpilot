package com.mailpilot.common.security;

/** Value of the {@code user_type} claim (plan 9.2). */
public enum UserType {
    /** A user of a subscribing company. */
    TENANT,
    /** MailPilot staff (Super Admin console). */
    PLATFORM,
    /** A tenant's API key / API client. */
    API,
    /** Another MailPilot service. */
    SERVICE
}
