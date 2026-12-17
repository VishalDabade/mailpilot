package com.mailpilot.identity.account.domain;

public enum UserStatus {
    /** Created and invited, no password yet. Cannot sign in. */
    INVITED,
    ACTIVE,
    /** Deactivated by an admin. Cannot sign in or get new tokens. */
    DISABLED
}
