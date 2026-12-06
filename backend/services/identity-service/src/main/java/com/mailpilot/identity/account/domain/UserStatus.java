package com.mailpilot.identity.account.domain;

/** Account lifecycle (plan 11.4). Only ACTIVE accounts can sign in. */
public enum UserStatus {
    PENDING_VERIFICATION,
    INVITED,
    ACTIVE,
    DISABLED
}
