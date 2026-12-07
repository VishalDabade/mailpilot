package com.mailpilot.identity.account.domain;

/** Only ACTIVE accounts can sign in. */
public enum UserStatus {
    ACTIVE,
    DISABLED
}
