package com.mailpilot.delivery.sender.domain;

/** PENDING: never verified yet. VERIFIED: ownership and DKIM found. NEEDS_ATTENTION: was verified, now fails. */
public enum DomainStatus {
    PENDING,
    VERIFIED,
    NEEDS_ATTENTION
}
