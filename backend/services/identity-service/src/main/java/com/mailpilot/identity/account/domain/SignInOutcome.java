package com.mailpilot.identity.account.domain;

/** Result of a sign-in attempt (module 3.2 sign-in history). */
public enum SignInOutcome {
    SUCCESS,
    BAD_CREDENTIALS,
    LOCKED_NOW,
    LOCKED,
    DISABLED,
    UNKNOWN_USER,
    /** Correct password; the sign-in waits for the second-step code. */
    PASSWORD_ACCEPTED,
    /** Second step passed with a code from the app or a recovery code. */
    MFA_SUCCESS,
    MFA_FAILED,
    MFA_LOCKED_NOW
}
